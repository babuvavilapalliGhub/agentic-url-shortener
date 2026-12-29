package com.babu.agentic.orchestration;

import static com.babu.agentic.orchestration.Model.*;

import com.babu.agentic.common.ApiException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * The execution engine. Each tick it recomputes the ready set from the graph (dependencies
 * satisfied + edge condition true + entry gate open), runs ready nodes in parallel, and enforces
 * exit gates: a node passes only with machine evidence (artifact on disk / check exit code), never
 * on an agent's word alone. Failures retry with bounded backoff, invoke the rollback hook, then
 * halt the run into a safe-stop where no further mutation is attempted until a human resumes it.
 */
@Service
public class OrchestrationEngine {
  private static final Logger log = LoggerFactory.getLogger(OrchestrationEngine.class);
  private final AgentWorkers workers;
  private final PolicyEngine policy;
  private final AuditLog audit;
  private final Path workspace;
  private final int maxRetries;
  private final long backoffMs;
  private final Map<String, Run> runs = new ConcurrentHashMap<>();
  private final ExecutorService pool = Executors.newFixedThreadPool(4);

  public OrchestrationEngine(
      AgentWorkers workers,
      PolicyEngine policy,
      AuditLog audit,
      @Value("${app.orchestration.workspace:./orchestration-runs}") String workspace,
      @Value("${app.orchestration.max-retries:3}") int maxRetries,
      @Value("${app.orchestration.retry-backoff-ms:25}") long backoffMs) {
    this.workers = workers;
    this.policy = policy;
    this.audit = audit;
    this.workspace = Path.of(workspace);
    this.maxRetries = maxRetries;
    this.backoffMs = backoffMs;
    loadSnapshots();
  }

  public Run start(ScenarioType scenario, String requirement) {
    String id =
        scenario.name().toLowerCase(Locale.ROOT)
            + "-"
            + UUID.randomUUID().toString().substring(0, 8);
    java.util.List<NodeDef> defs = GraphFactory.graphFor(scenario, requirement);
    GraphValidator.analyze(defs); // reject cycles/unknown deps before any execution
    Run run = new Run(id, scenario, requirement, defs);
    runs.put(id, run);
    audit.record(id, null, "orchestrator", "RUN_CREATED", scenario + ": " + requirement);
    execute(run);
    persist(run);
    return run;
  }

  public Run get(String id) {
    Run r = runs.get(id);
    if (r == null) throw ApiException.notFound("RUN_NOT_FOUND", "No run: " + id);
    return r;
  }

  public Collection<Run> list() {
    return runs.values();
  }

  /**
   * Internal/test entry: role is derived from the gate. HTTP callers use the authenticated overload
   * below.
   */
  public synchronized Run decideGate(
      String runId,
      Gate gate,
      String approver,
      boolean approved,
      String reason,
      List<String> assumptions) {
    return decideGate(
        runId,
        gate,
        approver,
        requiredRole(gate),
        approved,
        reason,
        assumptions,
        waitingFingerprint(runId));
  }

  public static String requiredRole(Gate gate) {
    return switch (gate) {
      case REQUIREMENTS -> "product-owner";
      case DESIGN -> "architect";
      case RELEASE -> "release-manager";
      case NONE -> "none";
    };
  }

  /** Human gate decision; approval resumes execution, rejection halts safely. */
  public synchronized Run decideGate(
      String runId,
      Gate gate,
      String approver,
      String role,
      boolean approved,
      String reason,
      List<String> assumptions,
      String expectedFingerprint) {
    Run run = get(runId);
    // Gate identity check: an approval only counts for the gate the run
    // is actually waiting on. Approving RELEASE while REQUIREMENTS is
    // pending must not open requirements or pre-approve release.
    NodeState waiting =
        run.nodes.values().stream()
            .filter(n -> n.status == NodeStatus.WAITING_APPROVAL)
            .findFirst()
            .orElseThrow(
                () ->
                    ApiException.conflict(
                        "NO_GATE_WAITING", "Run " + runId + " is not waiting for approval"));
    if (run.status != RunStatus.WAITING_APPROVAL || waiting.def.gate() != gate)
      throw ApiException.conflict(
          "GATE_MISMATCH", "Run is waiting on " + waiting.def.gate() + ", not " + gate);
    // Gate sequence: later gates require earlier sign-offs on record,
    // even after a restart (approvals are persisted with the run).
    if (approved && gate == Gate.DESIGN && !run.gateApproved(Gate.REQUIREMENTS))
      throw ApiException.conflict("GATE_SEQUENCE", "REQUIREMENTS approval missing");
    if (approved
        && gate == Gate.RELEASE
        && (!run.gateApproved(Gate.REQUIREMENTS) || !run.gateApproved(Gate.DESIGN)))
      throw ApiException.conflict(
          "GATE_SEQUENCE", "RELEASE requires REQUIREMENTS and DESIGN approvals on record");
    boolean breakGlass = "admin".equals(role) && !requiredRole(gate).equals(role);
    if (!requiredRole(gate).equals(role) && !"admin".equals(role))
      throw new ApiException(
          org.springframework.http.HttpStatus.FORBIDDEN,
          "ROLE_NOT_AUTHORIZED",
          "Gate " + gate + " requires role " + requiredRole(gate) + ", approver has " + role);
    if (breakGlass && (reason == null || reason.isBlank()))
      throw ApiException.badRequest(
          "BREAK_GLASS_REASON_REQUIRED", "Admin break-glass approval requires an explicit reason");
    if (approved && expectedFingerprint == null)
      throw ApiException.badRequest(
          "FINGERPRINT_REQUIRED",
          "expectedFingerprint is required: approve exactly the evidence you reviewed");
    if (approved && !expectedFingerprint.equals(fingerprint(waiting)))
      throw ApiException.conflict(
          "FINGERPRINT_MISMATCH",
          "Evidence changed since review; re-read the run and approve the current fingerprint");
    // Ambiguity must be resolved, not waved through: every clarifying
    // question needs a recorded answer/assumption before approval.
    if (approved && gate == Gate.REQUIREMENTS && !run.clarifyingQuestions.isEmpty()) {
      java.util.Set<Integer> answered = new java.util.HashSet<>();
      java.util.List<String> all = new java.util.ArrayList<>(run.assumptions);
      if (assumptions != null) all.addAll(assumptions);
      for (String a : all) {
        java.util.regex.Matcher m =
            java.util.regex.Pattern.compile("^Q(\\d+)\\s*:\\s*(.{10,})$")
                .matcher(a == null ? "" : a.trim());
        if (m.matches()) answered.add(Integer.parseInt(m.group(1)));
      }
      int provided = answered.size();
      if (provided < run.clarifyingQuestions.size())
        throw ApiException.conflict(
            "UNRESOLVED_QUESTIONS",
            run.clarifyingQuestions.size()
                + " clarifying question(s) must be answered "
                + "or explicitly assumed before REQUIREMENTS approval; provided "
                + provided
                + " in 'Q<n>: <answer>' form. Questions: "
                + run.clarifyingQuestions);
    }
    PolicyEngine.Decision gov = policy.checkApproval(waiting.def, approver, approved, reason);
    if (!gov.allowed()) throw ApiException.badRequest("GOVERNANCE_DENIED", gov.reason());
    if (assumptions != null) run.assumptions.addAll(assumptions);
    if (run.gateWaitingSince != null) {
      run.gateWaitMillis += Duration.between(run.gateWaitingSince, Instant.now()).toMillis();
      run.gateWaitingSince = null;
    }
    String fingerprint = fingerprint(waiting);
    run.approvals.add(
        new Approval(
            gate,
            approver,
            approved ? "APPROVED" : "REJECTED",
            reason,
            Instant.now(),
            waiting.def.id(),
            fingerprint));
    if (breakGlass)
      audit.record(
          runId,
          waiting.def.id(),
          approver,
          "BREAK_GLASS_OVERRIDE",
          "Admin approved "
              + gate
              + " outside required role "
              + requiredRole(gate)
              + ": "
              + reason);
    audit.record(
        runId,
        null,
        approver,
        "GATE_" + (approved ? "APPROVED" : "REJECTED"),
        gate
            + " - "
            + reason
            + (run.assumptions.isEmpty() ? "" : " assumptions=" + run.assumptions));
    if (!approved) {
      halt(run, null, "Gate " + gate + " rejected by " + approver);
      return run;
    }
    waiting.status = waiting.evidence != null ? NodeStatus.PASSED : NodeStatus.PENDING;
    run.status = RunStatus.RUNNING;
    execute(run);
    persist(run);
    return run;
  }

  public synchronized Run halt(String runId, String actor, String reason) {
    Run run = get(runId);
    halt(run, null, reason + " (by " + actor + ")");
    return run;
  }

  public synchronized Run resume(String runId, String actor) {
    Run run = get(runId);
    if (run.status != RunStatus.HALTED) return run;
    if (run.haltedAt != null)
      run.haltToResumeMillis += Duration.between(run.haltedAt, Instant.now()).toMillis();
    run.haltedAt = null;
    run.status = RunStatus.RUNNING;
    run.nodes.values().stream()
        .filter(
            n ->
                n.status == NodeStatus.HALTED
                    || n.status == NodeStatus.FAILED
                    || n.status == NodeStatus.WAITING_APPROVAL)
        .forEach(
            n -> {
              n.status = NodeStatus.PENDING;
              n.attempts = 0;
              n.error = null;
            });
    audit.record(runId, null, actor, "RUN_RESUMED", "Human resumed after safe-stop");
    execute(run);
    persist(run);
    return run;
  }

  /**
   * Dynamic re-planning: if an upstream output changes (new hash), every downstream node that
   * already passed is marked STALE and re-queued, because its evidence was produced against the old
   * input.
   */
  public synchronized List<String> markUpstreamChanged(
      String runId, String nodeId, String newHash) {
    return markUpstreamChanged(runId, nodeId, newHash, "orchestrator");
  }

  public synchronized List<String> markUpstreamChanged(
      String runId, String nodeId, String newHash, String actor) {
    Run run = get(runId);
    NodeState changed = run.nodes.get(nodeId);
    if (changed == null) throw ApiException.notFound("NODE_NOT_FOUND", "No node: " + nodeId);
    if (Objects.equals(changed.outputHash, newHash)) return List.of();
    changed.outputHash = newHash;
    List<String> staled = new ArrayList<>();
    boolean progressed = true;
    Set<String> affected = new HashSet<>(Set.of(nodeId));
    while (progressed) {
      progressed = false;
      for (NodeState n : run.nodes.values()) {
        // WAITING_APPROVAL and SKIPPED nodes are stale too: a release
        // approval recorded against old upstream results must not
        // survive a re-plan, and a skipped conditional branch must
        // be re-evaluated against the new output.
        if ((n.status == NodeStatus.PASSED
                || n.status == NodeStatus.WAITING_APPROVAL
                || n.status == NodeStatus.SKIPPED)
            && n.def.dependencies().stream().anyMatch(affected::contains)) {
          n.status = NodeStatus.STALE;
          staled.add(n.def.id());
          affected.add(n.def.id());
          progressed = true;
          audit.record(
              runId,
              n.def.id(),
              actor,
              "NODE_STALE",
              "Upstream " + nodeId + " changed; re-queued for re-execution");
        }
      }
    }
    staled.forEach(id -> run.nodes.get(id).status = NodeStatus.PENDING);
    if (!staled.isEmpty()) {
      // Approvals for gates that are now stale no longer count: the
      // human approved evidence produced from the old upstream output.
      Set<Gate> staleGates = new HashSet<>();
      staled.forEach(
          id -> {
            Gate g = run.nodes.get(id).def.gate();
            if (g != Gate.NONE) staleGates.add(g);
          });
      run.approvals.removeIf(a -> staleGates.contains(a.gate()));
      if (run.status == RunStatus.COMPLETED || run.status == RunStatus.WAITING_APPROVAL) {
        run.status = RunStatus.RUNNING;
        run.finishedAt = null;
        execute(run);
      }
    }
    return staled;
  }

  public Metrics metrics(String runId) {
    Run run = get(runId);
    int total = run.nodes.size();
    long passed = run.nodes.values().stream().filter(n -> n.status == NodeStatus.PASSED).count();
    long skipped = run.nodes.values().stream().filter(n -> n.status == NodeStatus.SKIPPED).count();
    double success = total - skipped == 0 ? 1.0 : (double) passed / (total - skipped);
    long latency =
        Duration.between(run.createdAt, run.finishedAt != null ? run.finishedAt : Instant.now())
            .toMillis();
    return new Metrics(
        runId,
        success,
        total,
        (int) passed,
        run.retryCount,
        total == 0 ? 0 : (double) run.retryCount / total,
        run.rollbackCount,
        run.haltToResumeMillis,
        latency,
        run.status);
  }

  /**
   * Amended requirement mid-run: downstream evidence was produced against the old requirement, so
   * everything from requirements onward stales, approvals void, questions regenerate, and the run
   * re-plans.
   */
  public synchronized Run amendRequirement(String runId, String newRequirement, String actor) {
    Run run = get(runId);
    audit.record(
        runId,
        null,
        actor,
        "REQUIREMENT_AMENDED",
        "Old: " + run.requirement + " | New: " + newRequirement);
    run.requirement = newRequirement;
    String hash;
    try {
      hash = AgentWorkers.sha256(newRequirement);
    } catch (Exception e) {
      hash = "amended";
    }
    run.approvals.clear();
    run.assumptions.clear();
    run.nodes
        .values()
        .forEach(
            n -> {
              if (!n.def.id().equals("impact")) {
                n.status = NodeStatus.PENDING;
                n.attempts = 0;
                n.evidence = null;
                n.error = null;
              }
            });
    run.nodes.get("requirements").outputHash = hash;
    run.status = RunStatus.RUNNING;
    run.finishedAt = null;
    execute(run);
    persist(run);
    return run;
  }

  /** Fingerprint of the evidence currently awaiting approval, or null. */
  public String waitingFingerprint(String runId) {
    Run run = runs.get(runId);
    if (run == null) return null;
    return run.nodes.values().stream()
        .filter(n -> n.status == NodeStatus.WAITING_APPROVAL)
        .findFirst()
        .map(this::fingerprint)
        .orElse(null);
  }

  /** Static graph analysis (levels, critical path, parallelism) for a run. */
  public GraphValidator.Analysis graphAnalysis(String runId) {
    Run run = get(runId);
    return GraphValidator.analyze(run.nodes.values().stream().map(n -> n.def).toList());
  }

  /** Aggregate reliability across every run this instance has executed. */
  public java.util.Map<String, Object> aggregateMetrics() {
    java.util.List<Run> all = new java.util.ArrayList<>(runs.values());
    long completed = all.stream().filter(r -> r.status == RunStatus.COMPLETED).count();
    long halted = all.stream().filter(r -> r.status == RunStatus.HALTED).count();
    int retries = all.stream().mapToInt(r -> r.retryCount).sum();
    int rollbacks = all.stream().mapToInt(r -> r.rollbackCount).sum();
    long gateWait = all.stream().mapToLong(r -> r.gateWaitMillis).sum();
    return java.util.Map.of(
        "totalRuns",
        all.size(),
        "completedRuns",
        completed,
        "haltedRuns",
        halted,
        "completionRate",
        all.isEmpty() ? 1.0 : (double) completed / all.size(),
        "totalRetries",
        retries,
        "totalRollbacks",
        rollbacks,
        "totalGateWaitMillis",
        gateWait);
  }

  private String fingerprint(NodeState n) {
    try {
      return AgentWorkers.sha256(n.def.id() + "|" + n.evidence + "|" + n.outputHash);
    } catch (Exception e) {
      return "unknown";
    }
  }

  // ---- durable run state (survives restart) ----
  /** Snapshot run state to workspace/<runId>/state.properties. */
  synchronized void persist(Run run) {
    try {
      Path dir = workspace.resolve(run.id);
      Files.createDirectories(dir);
      java.util.Properties props = new java.util.Properties();
      props.setProperty("scenario", run.scenario.name());
      props.setProperty("requirement", run.requirement);
      props.setProperty("status", run.status.name());
      props.setProperty("retryCount", String.valueOf(run.retryCount));
      props.setProperty("rollbackCount", String.valueOf(run.rollbackCount));
      props.setProperty("assumptions", String.join("\u0001", run.assumptions));
      props.setProperty("questions", String.join("\u0001", run.clarifyingQuestions));
      props.setProperty(
          "approvals",
          run.approvals.stream()
              .map(
                  a ->
                      String.join(
                          "|",
                          a.gate().name(),
                          a.approver(),
                          a.decision(),
                          a.reason() == null ? "" : a.reason().replace("|", "/"),
                          a.at().toString(),
                          a.nodeId() == null ? "" : a.nodeId(),
                          a.fingerprint() == null ? "" : a.fingerprint()))
              .collect(java.util.stream.Collectors.joining("\u0002")));
      run.nodes
          .values()
          .forEach(
              n -> {
                props.setProperty("node." + n.def.id() + ".status", n.status.name());
                if (n.evidence != null)
                  props.setProperty("node." + n.def.id() + ".evidence", n.evidence);
                if (n.outputHash != null)
                  props.setProperty("node." + n.def.id() + ".outputHash", n.outputHash);
                if (n.artifactPath != null)
                  props.setProperty("node." + n.def.id() + ".artifactPath", n.artifactPath);
              });
      try (var out = Files.newOutputStream(dir.resolve("state.properties"))) {
        props.store(out, "orchestration run state");
      }
    } catch (Exception e) {
      log.warn("non-fatal failure in OrchestrationEngine: {}", e.toString());
      /* snapshot is best-effort; audit remains authoritative */
    }
  }

  private void loadSnapshots() {
    if (!Files.isDirectory(workspace)) return;
    try (var stream = Files.list(workspace)) {
      for (Path dir : stream.filter(Files::isDirectory).toList()) {
        Path f = dir.resolve("state.properties");
        if (!Files.exists(f)) continue;
        java.util.Properties props = new java.util.Properties();
        try (var in = Files.newInputStream(f)) {
          props.load(in);
        }
        ScenarioType scenario = ScenarioType.valueOf(props.getProperty("scenario", "GREENFIELD"));
        Run run =
            new Run(
                dir.getFileName().toString(),
                scenario,
                props.getProperty("requirement", ""),
                GraphFactory.graphFor(scenario, props.getProperty("requirement", "")));
        run.status = RunStatus.valueOf(props.getProperty("status", "HALTED"));
        if (run.status == RunStatus.RUNNING)
          run.status = RunStatus.HALTED; // interrupted by restart
        run.retryCount = Integer.parseInt(props.getProperty("retryCount", "0"));
        run.rollbackCount = Integer.parseInt(props.getProperty("rollbackCount", "0"));
        String a = props.getProperty("assumptions", "");
        if (!a.isBlank()) run.assumptions.addAll(java.util.List.of(a.split("\u0001")));
        String ap = props.getProperty("approvals", "");
        if (!ap.isBlank())
          for (String entry : ap.split("\u0002")) {
            String[] parts = entry.split("\\|", -1);
            if (parts.length == 7)
              run.approvals.add(
                  new Approval(
                      Gate.valueOf(parts[0]),
                      parts[1],
                      parts[2],
                      parts[3],
                      java.time.Instant.parse(parts[4]),
                      parts[5].isEmpty() ? null : parts[5],
                      parts[6].isEmpty() ? null : parts[6]));
          }
        String q = props.getProperty("questions", "");
        if (!q.isBlank()) run.clarifyingQuestions.addAll(java.util.List.of(q.split("\u0001")));
        run.nodes
            .values()
            .forEach(
                n -> {
                  String s = props.getProperty("node." + n.def.id() + ".status");
                  if (s != null) n.status = NodeStatus.valueOf(s);
                  n.evidence = props.getProperty("node." + n.def.id() + ".evidence");
                  n.outputHash = props.getProperty("node." + n.def.id() + ".outputHash");
                  n.artifactPath = props.getProperty("node." + n.def.id() + ".artifactPath");
                });
        runs.put(run.id, run);
      }
    } catch (Exception e) {
      log.warn("non-fatal failure in OrchestrationEngine: {}", e.toString());
    }
  }

  // ---- engine internals ----
  private synchronized void execute(Run run) {
    while (run.status == RunStatus.RUNNING) {
      List<NodeState> ready = new ArrayList<>();
      for (NodeState n : run.nodes.values()) {
        if (n.status != NodeStatus.PENDING) continue;
        if (!dependenciesSatisfied(run, n)) continue;
        if (!conditionMet(run, n)) {
          n.status = NodeStatus.SKIPPED;
          audit.record(
              run.id,
              n.def.id(),
              "orchestrator",
              "NODE_SKIPPED",
              "Edge condition false: " + n.def.condition());
          continue;
        }
        ready.add(n);
      }
      if (ready.isEmpty()) {
        if (run.nodes.values().stream()
            .allMatch(n -> n.status == NodeStatus.PASSED || n.status == NodeStatus.SKIPPED)) {
          run.status = RunStatus.COMPLETED;
          run.finishedAt = Instant.now();
          audit.record(
              run.id,
              null,
              "orchestrator",
              "RUN_COMPLETED",
              "All nodes passed or legitimately skipped");
        }
        return;
      }
      runBatch(run, ready); // parallel fan-out of independent nodes
      // Human gate: the gated stage produces its artifact first, then
      // the run pauses for approval before anything downstream unlocks.
      for (NodeState n : ready) {
        if (n.status == NodeStatus.PASSED
            && n.def.gate() != Gate.NONE
            && !run.gateApproved(n.def.gate())) {
          n.status = NodeStatus.WAITING_APPROVAL;
          run.status = RunStatus.WAITING_APPROVAL;
          run.gateWaitingSince = Instant.now();
          audit.record(
              run.id,
              n.def.id(),
              "orchestrator",
              "WAITING_APPROVAL",
              "Human gate "
                  + n.def.gate()
                  + " required after "
                  + n.def.id()
                  + " (evidence="
                  + n.evidence
                  + ")");
          return;
        }
      }
    }
  }

  private boolean dependenciesSatisfied(Run run, NodeState n) {
    if (n.def.dependencies().isEmpty()) return true;
    var states = n.def.dependencies().stream().map(d -> run.nodes.get(d).status).toList();
    return n.def.joinPolicy() == JoinPolicy.ALL
        ? states.stream().allMatch(s -> s == NodeStatus.PASSED || s == NodeStatus.SKIPPED)
        : states.stream().anyMatch(s -> s == NodeStatus.PASSED);
  }

  /** Edge conditions like "security.errorCount>0" keep remediation dormant on a clean scan. */
  private boolean conditionMet(Run run, NodeState n) {
    String c = n.def.condition();
    if (c == null) return true;
    String[] parts = c.split("\\.");
    String nodeId = parts[0];
    String[] kv = parts[1].split(">");
    String key = kv[0];
    double threshold = Double.parseDouble(kv[1]);
    Object v = run.nodes.get(nodeId).results.get(key);
    return v instanceof Number num && num.doubleValue() > threshold;
  }

  private void runBatch(Run run, List<NodeState> batch) {
    List<Future<?>> futures = new ArrayList<>();
    for (NodeState n : batch)
      futures.add(
          pool.submit(
              () -> {
                executeNode(run, n);
                return null;
              }));
    for (Future<?> f : futures) {
      try {
        f.get();
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
    }
  }

  private void executeNode(Run run, NodeState n) {
    // Correlation: every log line during node execution carries run/node IDs.
    org.slf4j.MDC.put("runId", run.id);
    org.slf4j.MDC.put("nodeId", n.def.id());
    try {
      executeNodeInternal(run, n);
    } finally {
      org.slf4j.MDC.remove("runId");
      org.slf4j.MDC.remove("nodeId");
    }
  }

  private void executeNodeInternal(Run run, NodeState n) {
    n.upstream = n.def.dependencies();
    n.inputsHash = hashOf(run, n);
    Path runDir = workspace.resolve(run.id);
    String writePath =
        n.def.writeScope().isEmpty() ? null : n.def.writeScope().get(0) + "/" + n.def.id() + ".md";
    PolicyEngine.Decision decision = policy.check(run, n.def, n.def.plannedAction(), writePath);
    if (!decision.allowed()) {
      n.status = NodeStatus.FAILED;
      n.error = decision.reason();
      audit.record(run.id, n.def.id(), "policy-engine", "POLICY_DENIED", decision.reason());
      halt(run, n, "Policy denial at " + n.def.id());
      return;
    }
    while (true) {
      n.attempts++;
      n.status = NodeStatus.RUNNING;
      n.startedAt = Instant.now();
      audit.record(run.id, n.def.id(), n.def.agentRole(), "NODE_STARTED", "attempt " + n.attempts);
      try {
        AgentWorkers.Result r = workers.execute(run, n, runDir);
        // Exit gate: evidence must exist and the artifact must be on disk.
        if (r.evidence() == null
            || r.evidence().isBlank()
            || !Files.exists(Path.of(r.artifactPath())))
          throw new IllegalStateException(
              "Exit gate failed: no machine evidence for " + n.def.id());
        // Output policy: every worker result (deterministic or LLM) is checked
        // before it becomes evidence or is shown for approval.
        PolicyEngine.Decision out = policy.checkOutput(Files.readString(Path.of(r.artifactPath())));
        if (!out.allowed()) {
          audit.record(run.id, n.def.id(), "policy-engine", "POLICY_DENIED", out.reason());
          throw new IllegalStateException(out.reason());
        }
        n.evidence = r.evidence();
        n.artifactPath = r.artifactPath();
        n.outputHash = r.outputHash();
        n.results = new LinkedHashMap<>(r.results());
        n.finishedAt = Instant.now();
        n.status = NodeStatus.PASSED;
        audit.record(
            run.id,
            n.def.id(),
            n.def.agentRole(),
            "NODE_PASSED",
            "evidence="
                + r.evidence()
                + " outputHash="
                + r.outputHash()
                + " inputsHash="
                + n.inputsHash);
        return;
      } catch (Exception e) {
        n.error = e.getMessage();
        audit.record(
            run.id,
            n.def.id(),
            n.def.agentRole(),
            "NODE_FAILED",
            "attempt " + n.attempts + ": " + e.getMessage());
        rollback(run, n);
        if (n.attempts > maxRetries) {
          if (n.def.fallbackNodeId() != null) {
            // Real degraded fallback: produce a minimal artifact so
            // downstream work continues explicitly degraded, not
            // silently as if the primary path had succeeded.
            try {
              Path dir = workspace.resolve(run.id);
              Files.createDirectories(dir);
              Path f = dir.resolve(n.def.id() + ".md");
              Files.writeString(
                  f,
                  "# Degraded fallback for "
                      + n.def.id()
                      + "\nPrimary path failed: "
                      + n.error
                      + "\nFallback: "
                      + n.def.fallbackNodeId()
                      + " (manual follow-up required)\n");
              n.artifactPath = f.toString();
              n.evidence = "degraded-fallback:" + n.def.fallbackNodeId();
              n.outputHash = AgentWorkers.sha256(Files.readString(f));
              n.status = NodeStatus.PASSED;
              audit.record(
                  run.id,
                  n.def.id(),
                  "orchestrator",
                  "FALLBACK_ENGAGED",
                  "Degraded fallback " + n.def.fallbackNodeId() + " produced " + f.getFileName());
              return;
            } catch (Exception fb) {
              /* fall through to halt */
            }
          }
          n.status = NodeStatus.HALTED;
          halt(run, n, "Retries exhausted at " + n.def.id() + " after " + n.attempts + " attempts");
          return;
        }
        run.retryCount++;
        audit.record(
            run.id,
            n.def.id(),
            "orchestrator",
            "NODE_RETRY",
            "bounded retry " + n.attempts + "/" + maxRetries + " with backoff");
        sleep(backoffMs * n.attempts);
      }
    }
  }

  private void rollback(Run run, NodeState n) {
    run.rollbackCount++;
    boolean removed = false;
    try {
      removed = Files.deleteIfExists(workspace.resolve(run.id).resolve(n.def.id() + ".md"));
    } catch (Exception e) {
      log.warn("non-fatal failure in OrchestrationEngine: {}", e.toString());
      /* best-effort cleanup; audit records outcome */
    }
    audit.record(
        run.id,
        n.def.id(),
        "orchestrator",
        "ROLLBACK",
        "Rolled back "
            + n.def.id()
            + ": partial artifact "
            + (removed ? "deleted" : "absent")
            + " (scope "
            + n.def.writeScope()
            + ")");
  }

  private void halt(Run run, NodeState node, String reason) {
    run.status = RunStatus.HALTED;
    run.haltedAt = Instant.now();
    audit.record(
        run.id,
        node == null ? null : node.def.id(),
        "orchestrator",
        "RUN_HALTED",
        reason + " - safe-stop: no further mutations until human resume");
  }

  private String hashOf(Run run, NodeState n) {
    String joined =
        n.def.dependencies().stream()
            .map(d -> d + "=" + run.nodes.get(d).outputHash)
            .reduce("", (a, b) -> a + b + ";");
    try {
      return AgentWorkers.sha256(joined + run.requirement);
    } catch (Exception e) {
      return "unknown";
    }
  }

  private void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}

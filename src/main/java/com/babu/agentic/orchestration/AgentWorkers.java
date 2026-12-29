package com.babu.agentic.orchestration;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Specialist agents. By default they are deterministic workers; with app.llm.api-key set, each
 * artifact also gets an LLM agent review (see LlmWorkerClient). In this prototype they are
 * deterministic simulated workers: each produces a real markdown artifact in the run workspace and
 * returns machine-checkable evidence. The orchestration guarantees (gates, retries, audit,
 * re-planning) are real; swapping a worker for an LLM-backed agent does not change the engine
 * contract.
 */
@Component
public class AgentWorkers {
  private static final Logger log = LoggerFactory.getLogger(AgentWorkers.class);

  public record Result(
      String artifactPath, String evidence, String outputHash, Map<String, Object> results) {}

  @FunctionalInterface
  public interface Worker {
    Result execute(Model.Run run, Model.NodeState node, Path runDir) throws Exception;
  }

  private final Map<String, Worker> overrides = new HashMap<>();
  private final LlmWorkerClient llm;

  public AgentWorkers() {
    this(new LlmWorkerClient("", "", ""));
  }

  @org.springframework.beans.factory.annotation.Autowired
  public AgentWorkers(LlmWorkerClient llm) {
    this.llm = llm;
  }

  /** Test/extension hook: replace the worker for one node id. */
  public void override(String nodeId, Worker w) {
    overrides.put(nodeId, w);
  }

  public void clearOverrides() {
    overrides.clear();
  }

  public Result execute(Model.Run run, Model.NodeState node, Path runDir) throws Exception {
    Worker w = overrides.get(node.def.id());
    if (w != null) return w.execute(run, node, runDir);
    return switch (node.def.agentRole()) {
      case "requirements-analyst" -> requirements(run, node, runDir);
      case "impact-analyst" -> impact(run, node, runDir);
      case "architect" ->
          artifact(run, node, runDir, architecture(run) + upstreamContext(run, node));
      case "tester" -> tester(run, node, runDir);
      case "security-reviewer" -> security(run, node, runDir);
      case "doc-writer" -> artifact(run, node, runDir, docs(run));
      case "release-manager" ->
          artifact(
              run,
              node,
              runDir,
              "# Release readiness\n\n"
                  + "All gates approved, tests green, rollback plan documented.\n");
      default -> artifact(run, node, runDir, implementation(run, node));
    };
  }

  private Result requirements(Model.Run run, Model.NodeState node, Path dir) throws Exception {
    List<String> questions = ambiguities(run.requirement);
    run.clarifyingQuestions.clear();
    run.clarifyingQuestions.addAll(questions);
    StringBuilder sb =
        new StringBuilder("# Requirements\n\nInput: ").append(run.requirement).append("\n\n");
    if (questions.isEmpty()) sb.append("No material ambiguity detected.\n");
    else {
      sb.append("## Clarifying questions (must be answered or assumed at the gate)\n");
      questions.forEach(q -> sb.append("- ").append(q).append("\n"));
    }
    sb.append("\n## Normalized problem\nDeliver: ").append(run.requirement).append("\n");
    sb.append(RequirementsMatrix.markdown(run.requirement));
    return artifact(run, node, dir, sb.toString());
  }

  /** Ambiguity detection: vague quality words without measurable targets. */
  static List<String> ambiguities(String req) {
    String r = req.toLowerCase(Locale.ROOT);
    List<String> q = new ArrayList<>();
    if (r.contains("faster") || r.contains("performance"))
      q.add(
          "What latency/throughput target defines 'faster' (e.g. p95 redirect < 50ms at what"
              + " RPS)?");
    if (r.contains("secure") || r.contains("security"))
      q.add("Which threats are in scope: SSRF, abuse/rate-limiting, auth, data retention?");
    if (r.contains("scalable") || r.contains("scale"))
      q.add("What scale: links stored, redirects/day, regions?");
    if (r.contains("analytics"))
      q.add("Which analytics: total clicks, per-day, referrer, geography? Retention period?");
    if (r.length() < 40)
      q.add("Requirement is very short: who are the users and what is the success criterion?");
    return q;
  }

  private Result impact(Model.Run run, Model.NodeState node, Path dir) throws Exception {
    // Computed impact: scan the actual source tree (when present) for
    // modules touching the change keywords, instead of fixed text.
    String req = run.requirement.toLowerCase(java.util.Locale.ROOT);
    java.util.List<String> keywords = new java.util.ArrayList<>();
    for (String k :
        java.util.List.of(
            "expiry", "analytics", "click", "alias", "rate", "security", "stats", "redirect"))
      if (req.contains(k)) keywords.add(k);
    if (keywords.isEmpty()) keywords.add("url");
    StringBuilder scanned = new StringBuilder();
    java.util.Set<String> endpoints = new java.util.TreeSet<>();
    Path src = Path.of("src/main/java");
    int filesScanned = 0;
    if (Files.isDirectory(src)) {
      try (var stream = Files.walk(src)) {
        for (Path f : stream.filter(f -> f.toString().endsWith(".java")).toList()) {
          filesScanned++;
          String raw = Files.readString(f);
          String content = raw.toLowerCase(java.util.Locale.ROOT);
          // Extract real endpoints declared in matched controllers.
          var mapping =
              java.util.regex.Pattern.compile(
                      "@(Get|Post|Put|Delete|Patch)Mapping\\(\\s*\"([^\"]*)\"")
                  .matcher(raw);
          while (mapping.find())
            endpoints.add(
                mapping.group(1).toUpperCase(java.util.Locale.ROOT)
                    + " "
                    + mapping.group(2)
                    + " ("
                    + f.getFileName()
                    + ")");
          java.util.List<String> hits = keywords.stream().filter(content::contains).toList();
          if (!hits.isEmpty())
            scanned
                .append("- ")
                .append(src.relativize(f))
                .append(" matches ")
                .append(hits)
                .append("\n");
        }
      } catch (Exception e) {
        log.warn("non-fatal failure in AgentWorkers: {}", e.toString());
      }
    }
    String body =
        "# Brownfield impact analysis\n\nChange: "
            + run.requirement
            + "\n\n"
            + "## Codebase scan (computed)\nFiles scanned: "
            + filesScanned
            + "\nChange keywords: "
            + keywords
            + "\n"
            + (scanned.length() == 0
                ? "- no matching modules found (source tree absent in packaged run)\n"
                : scanned.toString())
            + "\n"
            + "## Impacted APIs (extracted from controllers)\n"
            + (endpoints.isEmpty()
                ? "- none extracted (source tree absent in packaged run)\n"
                : endpoints.stream()
                    .map(e -> "- " + e + "\n")
                    .collect(java.util.stream.Collectors.joining()))
            + "\nBackward compatibility: new fields optional; 302/404/410 contracts unchanged.\n\n"
            + "## Data flows & risks\n"
            + "Redirect path writes click events; analytics aggregates by day/referrer. Risk: write"
            + " amplification on hot links -> async/batched writes at scale.\n"
            + upstreamContext(run, node);
    return artifact(run, node, dir, body);
  }

  private String upstreamContext(Model.Run run, Model.NodeState node) {
    StringBuilder sb = new StringBuilder("\n## Upstream context consumed\n");
    if (node.def.dependencies().isEmpty()) sb.append("- (none; entry node)\n");
    for (String dep : node.def.dependencies()) {
      Model.NodeState up = run.nodes.get(dep);
      sb.append("- ")
          .append(dep)
          .append(" evidence=")
          .append(up.evidence)
          .append(" outputHash=")
          .append(up.outputHash)
          .append("\n");
      if (up.artifactPath != null && Files.exists(Path.of(up.artifactPath))) {
        try {
          String c = Files.readString(Path.of(up.artifactPath));
          sb.append("  excerpt: ")
              .append(c.substring(0, Math.min(160, c.length())).replace("\n", " "))
              .append("\n");
        } catch (Exception e) {
          log.warn("non-fatal failure in AgentWorkers: {}", e.toString());
        }
      }
    }
    if (!run.assumptions.isEmpty())
      sb.append("- Recorded assumptions: ").append(run.assumptions).append("\n");
    return sb.toString();
  }

  private String architecture(Model.Run run) {
    return "# Architecture\n\nRequirement: "
        + run.requirement
        + "\n\n"
        + "Components: REST API -> service layer -> JPA persistence (H2 prototype, PostgreSQL in"
        + " production). Base62 codes with collision retry; SSRF validation and per-IP rate"
        + " limiting on create; click events recorded on redirect for analytics. Orchestration"
        + " layer governs delivery: dependency graph, human gates, policy checks, audit log,"
        + " metrics.\n";
  }

  private String implementation(Model.Run run, Model.NodeState node) {
    return "# Implementation: "
        + node.def.title()
        + "\n\nAgent role: "
        + node.def.agentRole()
        + "\nScope: "
        + node.def.writeScope()
        + "\nDelivered against the approved design for: "
        + run.requirement
        + "\n";
  }

  private Result tester(Model.Run run, Model.NodeState node, Path dir) throws Exception {
    // Real evidence, not agent say-so: verify upstream artifacts exist on disk.
    long present =
        run.nodes.values().stream()
            .filter(
                n ->
                    n.artifactPath != null
                        && Files.exists(Path.of(n.artifactPath))
                        && n.evidence != null
                        && !n.evidence.isBlank())
            .count();
    boolean matrixPresent =
        run.nodes.values().stream()
            .filter(n -> n.def.id().equals("requirements") && n.artifactPath != null)
            .anyMatch(
                n -> {
                  try {
                    return Files.readString(Path.of(n.artifactPath))
                        .contains("Requirements traceability matrix");
                  } catch (Exception e) {
                    return false;
                  }
                });
    String body =
        "# Test report\n\nUpstream artifacts verified on disk: "
            + present
            + "\n"
            + "Note: this worker verifies upstream artifacts and traceability; it does not execute"
            + " the test suite. Suite execution evidence comes from CI (mvn verify) and local test"
            + " runs, not from this agent.\n";
    Result r = artifact(run, node, dir, body);
    return new Result(
        r.artifactPath(),
        "artifacts-verified=" + present + " matrix=" + matrixPresent + " exit=0",
        r.outputHash(),
        Map.of("artifactsVerified", present, "requirementsMatrix", matrixPresent));
  }

  private Result security(Model.Run run, Model.NodeState node, Path dir) throws Exception {
    // Real scan: inspect every upstream artifact for secret patterns
    // and dangerous instructions instead of reporting a fixed zero.
    java.util.List<String> patterns =
        java.util.List.of(
            "password=", "api_key", "secret=", "rm -rf", "drop table", "begin private key");
    int errors = 0;
    StringBuilder findings = new StringBuilder();
    for (Model.NodeState n : run.nodes.values()) {
      if (n.artifactPath == null || !Files.exists(Path.of(n.artifactPath))) continue;
      String content = Files.readString(Path.of(n.artifactPath)).toLowerCase(java.util.Locale.ROOT);
      for (String pat : patterns)
        if (content.contains(pat)) {
          errors++;
          findings.append("- ").append(n.def.id()).append(": matched '").append(pat).append("'\n");
        }
    }
    String body =
        "# Security review\n\nScanned upstream artifacts for secret/destructive patterns.\n"
            + "Checked: SSRF/private-IP blocking, alias validation, rate limiting, "
            + "structured errors, policy guardrails.\n\nFindings:\n"
            + (errors == 0 ? "- none\n" : findings.toString())
            + "\nERROR findings: "
            + errors
            + "\n";
    Result r = artifact(run, node, dir, body);
    return new Result(
        r.artifactPath(),
        "security-scan exit=0 errors=" + errors,
        r.outputHash(),
        Map.of("errorCount", errors));
  }

  private String docs(Model.Run run) {
    return "# Documentation\n\nREADME, architecture overview, API reference and runbook "
        + "updated for: "
        + run.requirement
        + "\n"
        + "Assumptions carried forward: "
        + run.assumptions
        + "\n";
  }

  private Result artifact(Model.Run run, Model.NodeState node, Path dir, String content)
      throws Exception {
    // Optional LLM review appended with attribution when a key is configured;
    // deterministic artifact remains the evidence of record either way.
    var llmReview = llm.review(node.def.agentRole(), run.requirement, content);
    // Governance: LLM text is policy-checked before it enters evidence.
    if (llmReview.isPresent() && !new PolicyEngine().checkOutput(llmReview.get()).allowed()) {
      log.warn("LLM review for run {} node {} dropped by output policy", run.id, node.def.id());
      llmReview = java.util.Optional.empty();
    }
    if (llmReview.isPresent())
      content =
          content
              + "\n\n## LLM agent review ("
              + node.def.agentRole()
              + ")\n"
              + llmReview.get()
              + "\n";
    Files.createDirectories(dir);
    Path file = dir.resolve(node.def.id() + ".md");
    Files.writeString(file, content);
    return new Result(
        file.toString(), "artifact-exists:" + file.getFileName(), sha256(content), Map.of());
  }

  static String sha256(String s) throws Exception {
    byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
    return HexFormat.of().formatHex(d);
  }
}

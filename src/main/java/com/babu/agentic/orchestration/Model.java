package com.babu.agentic.orchestration;

import java.time.Instant;
import java.util.*;

/**
 * Core graph model. A run is a directed acyclic graph of nodes, not a checklist: the engine
 * re-evaluates which nodes are ready on every tick, so independent branches run in parallel and
 * conditional branches can stay dormant until their edge condition fires.
 */
public final class Model {
  private Model() {}

  public enum JoinPolicy {
    ALL,
    ANY
  }

  public enum Gate {
    NONE,
    REQUIREMENTS,
    DESIGN,
    RELEASE
  }

  public enum NodeStatus {
    PENDING,
    RUNNING,
    WAITING_APPROVAL,
    PASSED,
    FAILED,
    HALTED,
    STALE,
    SKIPPED
  }

  public enum RunStatus {
    RUNNING,
    WAITING_APPROVAL,
    COMPLETED,
    FAILED,
    HALTED
  }

  public enum ScenarioType {
    GREENFIELD,
    BROWNFIELD,
    AMBIGUOUS
  }

  /** Static definition of one unit of SDLC work. */
  public record NodeDef(
      String id,
      String title,
      String stage,
      String agentRole,
      List<String> dependencies,
      JoinPolicy joinPolicy,
      Gate gate,
      String condition,
      String fallbackNodeId,
      List<String> writeScope,
      String plannedAction) {
    public NodeDef {
      dependencies = List.copyOf(dependencies);
      writeScope = List.copyOf(writeScope);
    }

    static Builder builder(String id, String title) {
      return new Builder(id, title);
    }

    static final class Builder {
      private final String id, title;
      private String stage = "implementation", role = "implementer";
      private List<String> deps = List.of();
      private JoinPolicy join = JoinPolicy.ALL;
      private Gate gate = Gate.NONE;
      private String condition, fallback;
      private List<String> scope = List.of("workspace");
      private String action = "write artifact";

      Builder(String id, String title) {
        this.id = id;
        this.title = title;
      }

      Builder stage(String s) {
        stage = s;
        return this;
      }

      Builder role(String r) {
        role = r;
        return this;
      }

      Builder deps(String... d) {
        deps = List.of(d);
        return this;
      }

      Builder join(JoinPolicy j) {
        join = j;
        return this;
      }

      Builder gate(Gate g) {
        gate = g;
        return this;
      }

      Builder condition(String c) {
        condition = c;
        return this;
      }

      Builder fallback(String f) {
        fallback = f;
        return this;
      }

      Builder scope(String... s) {
        scope = List.of(s);
        return this;
      }

      Builder action(String a) {
        action = a;
        return this;
      }

      NodeDef build() {
        return new NodeDef(
            id, title, stage, role, deps, join, gate, condition, fallback, scope, action);
      }
    }
  }

  /** Mutable execution state for one node within a run (decision lineage lives here). */
  public static final class NodeState {
    public final NodeDef def;
    public NodeStatus status = NodeStatus.PENDING;
    public int attempts = 0;
    public String evidence;
    public String artifactPath;
    public String outputHash;
    public String inputsHash;
    public List<String> upstream = List.of();
    public String error;
    public Instant startedAt, finishedAt;
    public Map<String, Object> results = new LinkedHashMap<>();

    NodeState(NodeDef def) {
      this.def = def;
    }
  }

  /**
   * A human gate decision, cryptographically bound to what was reviewed: fingerprint = hash(nodeId
   * + evidence + outputHash). If the artifact changes after approval, the fingerprint no longer
   * matches and the approval is void (see OrchestrationEngine.markUpstreamChanged).
   */
  public record Approval(
      Gate gate,
      String approver,
      String decision,
      String reason,
      Instant at,
      String nodeId,
      String fingerprint) {
    public Approval(Gate gate, String approver, String decision, String reason, Instant at) {
      this(gate, approver, decision, reason, at, null, null);
    }
  }

  public record AuditEvent(
      Instant at, String runId, String nodeId, String actor, String event, String detail) {}

  public record Metrics(
      String runId,
      double successRate,
      int totalNodes,
      int passedNodes,
      int retryCount,
      double retryFrequency,
      int rollbackCount,
      long haltToResumeMillis,
      long endToEndLatencyMillis,
      RunStatus status) {}

  /** One orchestration run: graph + state + approvals + lineage. */
  public static final class Run {
    public final String id;
    public final ScenarioType scenario;
    public String requirement;
    public final Instant createdAt = Instant.now();
    public final LinkedHashMap<String, NodeState> nodes = new LinkedHashMap<>();
    public final List<Approval> approvals = new ArrayList<>();
    public final List<String> assumptions = new ArrayList<>();
    public final List<String> clarifyingQuestions = new ArrayList<>();
    public RunStatus status = RunStatus.RUNNING;
    public Instant haltedAt, finishedAt, gateWaitingSince;
    public long haltToResumeMillis = 0;
    public long gateWaitMillis = 0;
    public int retryCount = 0, rollbackCount = 0;

    Run(String id, ScenarioType scenario, String requirement, List<NodeDef> defs) {
      this.id = id;
      this.scenario = scenario;
      this.requirement = requirement;
      defs.forEach(d -> nodes.put(d.id(), new NodeState(d)));
    }

    public boolean gateApproved(Gate g) {
      return approvals.stream().anyMatch(a -> a.gate() == g && a.decision().equals("APPROVED"));
    }
  }
}

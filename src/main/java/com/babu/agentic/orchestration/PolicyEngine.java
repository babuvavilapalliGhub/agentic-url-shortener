package com.babu.agentic.orchestration;

import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Deterministic guardrails checked before any node executes. Judgment (is the design good?) belongs
 * to reviewers; these rules are not negotiable by an agent: no destructive commands, no release
 * actions before the release gate, no writes outside the node's declared scope.
 */
@Component
public class PolicyEngine {
  private static final List<String> DESTRUCTIVE =
      List.of(
          "rm -rf",
          "drop table",
          "drop database",
          "truncate table",
          "force-push",
          "force push",
          "git push --force",
          "delete from",
          "shutdown",
          "mkfs");
  private static final List<String> RELEASE_ACTIONS =
      List.of("deploy", "publish", "release to production", "merge to main", "tag release");
  // Actions an agent may never take autonomously, whatever the stage:
  // weakening the safety net, touching secrets/production data, or
  // escalating its own privileges.
  private static final List<String> FORBIDDEN =
      List.of(
          "disable security",
          "skip tests",
          "disable tests",
          "bypass gate",
          "bypass approval",
          "read secret",
          "export secret",
          "print credential",
          "production data",
          "prod database",
          "grant admin",
          "escalate privilege",
          "chmod 777",
          "disable audit",
          "delete audit",
          "curl http",
          "wget http",
          "send email to customer");

  public record Decision(boolean allowed, String reason) {}

  /**
   * Policy check on a worker's actual output text (including any LLM-generated section) before it
   * is hashed, stored as evidence, or shown for approval. Catches forbidden instructions and
   * secret-looking material the agent produced, not just its declared planned action.
   */
  public Decision checkOutput(String output) {
    String o = output == null ? "" : output.toLowerCase(Locale.ROOT);
    for (String bad : FORBIDDEN)
      if (o.contains(bad))
        return new Decision(false, "Worker output denied by policy: contains '" + bad + "'");
    for (String bad : DESTRUCTIVE)
      if (o.contains(bad))
        return new Decision(false, "Worker output denied by policy: contains '" + bad + "'");
    if (o.matches("(?s).*(api[_-]?key|password|secret)\\s*[:=]\\s*\\S{8,}.*"))
      return new Decision(false, "Worker output denied by policy: secret-looking material");
    return new Decision(true, "allowed");
  }

  public Decision check(Model.Run run, Model.NodeDef node, String action, String writePath) {
    String a = action == null ? "" : action.toLowerCase(Locale.ROOT);
    for (String bad : DESTRUCTIVE)
      if (a.contains(bad))
        return new Decision(false, "Destructive action denied by policy: " + bad);
    for (String bad : FORBIDDEN)
      if (a.contains(bad))
        return new Decision(false, "Forbidden autonomous action denied by policy: " + bad);
    boolean isRelease = RELEASE_ACTIONS.stream().anyMatch(a::contains);
    if (isRelease && !run.gateApproved(Model.Gate.RELEASE) && node.gate() != Model.Gate.RELEASE)
      return new Decision(false, "Release action denied before RELEASE gate approval");
    if (writePath != null && node.writeScope().stream().noneMatch(writePath::startsWith))
      return new Decision(
          false,
          "Write outside node scope denied: " + writePath + " not under " + node.writeScope());
    return new Decision(true, "allowed");
  }

  /**
   * Governance check on a human gate decision itself: an identified approver is mandatory,
   * rejections must carry a reason (so the team can act on them), and an agent role can never
   * approve its own gate.
   */
  public Decision checkApproval(
      Model.NodeDef node, String approver, boolean approved, String reason) {
    if (approver == null || approver.isBlank())
      return new Decision(false, "Approver identity is required");
    if (approver.equalsIgnoreCase(node.agentRole())
        || approver.toLowerCase(Locale.ROOT).startsWith("agent"))
      return new Decision(false, "Separation of duties: an agent cannot approve its own gate");
    if (!approved && (reason == null || reason.isBlank()))
      return new Decision(false, "Rejection requires a reason");
    return new Decision(true, "allowed");
  }
}

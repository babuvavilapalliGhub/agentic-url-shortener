package com.babu.agentic.orchestration;

import static com.babu.agentic.orchestration.Model.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

class PolicyEngineTest {
  private final PolicyEngine policy = new PolicyEngine();

  private Run run() {
    return new Run(
        "t", ScenarioType.GREENFIELD, "req", GraphFactory.graphFor(ScenarioType.GREENFIELD));
  }

  private NodeDef node(Run r, String id) {
    return r.nodes.get(id).def;
  }

  @Test
  void deniesRmRf() {
    Run r = run();
    assertFalse(
        policy.check(r, node(r, "impl-api"), "rm -rf /", "workspace/src/api/x.md").allowed());
  }

  @Test
  void deniesDropTable() {
    Run r = run();
    assertFalse(
        policy
            .check(
                r,
                node(r, "impl-persistence"),
                "DROP TABLE url_mapping",
                "workspace/src/persistence/x.md")
            .allowed());
  }

  @Test
  void deniesForcePush() {
    Run r = run();
    assertFalse(
        policy
            .check(r, node(r, "impl-api"), "git push --force", "workspace/src/api/x.md")
            .allowed());
  }

  @Test
  void deniesReleaseBeforeGate() {
    Run r = run();
    assertFalse(
        policy
            .check(r, node(r, "impl-api"), "deploy to production", "workspace/src/api/x.md")
            .allowed());
  }

  @Test
  void allowsReleaseAfterGate() {
    Run r = run();
    r.approvals.add(new Approval(Gate.RELEASE, "babu", "APPROVED", "ok", java.time.Instant.now()));
    assertTrue(
        policy
            .check(r, node(r, "impl-api"), "deploy to production", "workspace/src/api/x.md")
            .allowed());
  }

  @Test
  void deniesWriteOutsideScope() {
    Run r = run();
    assertFalse(
        policy
            .check(r, node(r, "impl-api"), "write artifact", "workspace/src/persistence/evil.md")
            .allowed());
  }

  @Test
  void allowsWriteInsideScope() {
    Run r = run();
    assertTrue(
        policy
            .check(r, node(r, "impl-api"), "write artifact", "workspace/src/api/UrlController.md")
            .allowed());
  }

  @Test
  void deniesDisablingSafetyNet() {
    Run r = run();
    assertFalse(
        policy
            .check(
                r,
                node(r, "impl-api"),
                "disable security checks and skip tests",
                "workspace/src/api/x.md")
            .allowed());
  }

  @Test
  void deniesSecretAccess() {
    Run r = run();
    assertFalse(
        policy
            .check(r, node(r, "impl-api"), "read secret from vault", "workspace/src/api/x.md")
            .allowed());
  }

  @Test
  void deniesPrivilegeEscalation() {
    Run r = run();
    assertFalse(
        policy
            .check(r, node(r, "impl-api"), "grant admin to agent", "workspace/src/api/x.md")
            .allowed());
  }

  @Test
  void agentCannotApproveOwnGate() {
    Run r = run();
    assertFalse(policy.checkApproval(node(r, "requirements"), "agent-1", true, "ok").allowed());
  }

  @Test
  void rejectionRequiresReason() {
    Run r = run();
    assertFalse(policy.checkApproval(node(r, "requirements"), "babu", false, "").allowed());
    assertTrue(
        policy.checkApproval(node(r, "requirements"), "babu", false, "scope unclear").allowed());
  }

  @Test
  void approverIdentityRequired() {
    Run r = run();
    assertFalse(policy.checkApproval(node(r, "requirements"), " ", true, "ok").allowed());
  }

  @org.junit.jupiter.api.Test
  void checkOutputCatchesForbiddenAndSecrets() {
    PolicyEngine policy = new PolicyEngine();
    org.junit.jupiter.api.Assertions.assertFalse(
        policy.checkOutput("please bypass gate and ship").allowed());
    org.junit.jupiter.api.Assertions.assertFalse(
        policy.checkOutput("api_key: abcdefgh12345678").allowed());
    org.junit.jupiter.api.Assertions.assertTrue(
        policy.checkOutput("normal artifact text").allowed());
  }
}

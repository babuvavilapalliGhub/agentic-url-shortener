package com.babu.agentic.orchestration;

import static com.babu.agentic.orchestration.Model.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;

class OrchestrationEngineTest {
  private AgentWorkers workers;
  private AuditLog audit;
  private OrchestrationEngine engine;

  @BeforeEach
  void setUp() throws Exception {
    Path ws = Files.createTempDirectory("orch-test");
    workers = new AgentWorkers();
    audit = new AuditLog(ws.toString());
    engine = new OrchestrationEngine(workers, new PolicyEngine(), audit, ws.toString(), 2, 1);
  }

  private Run approveAll(Run r) {
    while (r.status == RunStatus.WAITING_APPROVAL) {
      Gate waiting =
          r.nodes.values().stream()
              .filter(n -> n.status == NodeStatus.WAITING_APPROVAL)
              .findFirst()
              .orElseThrow()
              .def
              .gate();
      r =
          engine.decideGate(
              r.id,
              waiting,
              "babu",
              true,
              "approved",
              java.util.stream.IntStream.range(0, r.clarifyingQuestions.size())
                  .mapToObj(i -> "Q" + (i + 1) + ": assumed per requirements matrix targets")
                  .toList());
    }
    return r;
  }

  @Test
  void greenfieldPausesAtRequirementsGate() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics");
    assertEquals(RunStatus.WAITING_APPROVAL, r.status);
    assertEquals(NodeStatus.WAITING_APPROVAL, r.nodes.get("requirements").status);
  }

  @Test
  void fullGreenfieldRunCompletesAfterGates() {
    Run r =
        approveAll(engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics"));
    assertEquals(RunStatus.COMPLETED, r.status);
    assertEquals(NodeStatus.PASSED, r.nodes.get("release").status);
  }

  @Test
  void remediationSkippedWhenSecurityClean() {
    Run r = approveAll(engine.start(ScenarioType.GREENFIELD, "Build a URL shortener"));
    assertEquals(NodeStatus.SKIPPED, r.nodes.get("remediation").status);
  }

  @Test
  void parallelBranchesAllPassBeforeJoin() {
    Run r = approveAll(engine.start(ScenarioType.GREENFIELD, "Build a URL shortener"));
    for (String id : List.of("impl-api", "impl-persistence", "impl-analytics", "tests"))
      assertEquals(NodeStatus.PASSED, r.nodes.get(id).status, id);
  }

  @Test
  void rejectedGateHaltsRun() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener");
    r = engine.decideGate(r.id, Gate.REQUIREMENTS, "babu", false, "scope unclear", List.of());
    assertEquals(RunStatus.HALTED, r.status);
  }

  @Test
  void brownfieldImpactRunsBeforeGate() {
    Run r = engine.start(ScenarioType.BROWNFIELD, "Add analytics and expiry");
    assertEquals(NodeStatus.PASSED, r.nodes.get("impact").status);
    assertEquals(RunStatus.WAITING_APPROVAL, r.status);
  }

  @Test
  void ambiguousGeneratesQuestionsAndRecordsAssumptions() {
    Run r = engine.start(ScenarioType.AMBIGUOUS, "make it faster and more secure");
    assertFalse(r.clarifyingQuestions.isEmpty());
    r =
        engine.decideGate(
            r.id,
            Gate.REQUIREMENTS,
            "babu",
            true,
            "assumptions recorded",
            List.of(
                "Q1: p95 redirect < 50ms at 1000 rps",
                "Q2: SSRF + rate limiting in scope",
                "Q3: internal users; success = SLOs met"));
    assertEquals(3, r.assumptions.size());
  }

  @Test
  void failingNodeRetriesThenHaltsWithRollback() {
    AtomicInteger calls = new AtomicInteger();
    workers.override(
        "impl-api",
        (run, node, dir) -> {
          calls.incrementAndGet();
          throw new IllegalStateException("boom");
        });
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener");
    r =
        engine.decideGate(
            r.id,
            Gate.REQUIREMENTS,
            "babu",
            true,
            "ok",
            List.of("Q1: internal users; SLOs per requirements matrix"));
    r = engine.decideGate(r.id, Gate.DESIGN, "babu", true, "ok", List.of());
    assertEquals(RunStatus.HALTED, r.status);
    assertTrue(calls.get() > 1, "bounded retries happened: " + calls.get());
    assertTrue(r.rollbackCount > 0);
    assertTrue(r.retryCount > 0);
  }

  @Test
  void resumeAfterFixCompletesAndRecordsMttr() {
    AtomicInteger calls = new AtomicInteger();
    workers.override(
        "impl-api",
        (run, node, dir) -> {
          if (calls.incrementAndGet() <= 3) throw new IllegalStateException("boom");
          Path f = dir.resolve("impl-api.md");
          Files.createDirectories(dir);
          Files.writeString(f, "ok");
          return new AgentWorkers.Result(
              f.toString(), "artifact-exists:impl-api.md", "hash", java.util.Map.of());
        });
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener");
    r =
        engine.decideGate(
            r.id,
            Gate.REQUIREMENTS,
            "babu",
            true,
            "ok",
            List.of("Q1: internal users; SLOs per requirements matrix"));
    r = engine.decideGate(r.id, Gate.DESIGN, "babu", true, "ok", List.of());
    assertEquals(RunStatus.HALTED, r.status);
    r = approveAll(engine.resume(r.id, "babu"));
    assertEquals(RunStatus.COMPLETED, r.status);
  }

  @Test
  void exitGateRejectsMissingEvidence() {
    workers.override(
        "impl-api",
        (run, node, dir) ->
            new AgentWorkers.Result(
                dir.resolve("nope.md").toString(), "", "hash", java.util.Map.of()));
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener");
    r =
        engine.decideGate(
            r.id,
            Gate.REQUIREMENTS,
            "babu",
            true,
            "ok",
            List.of("Q1: internal users; SLOs per requirements matrix"));
    r = engine.decideGate(r.id, Gate.DESIGN, "babu", true, "ok", List.of());
    assertEquals(RunStatus.HALTED, r.status);
    assertTrue(r.nodes.get("impl-api").error.contains("Exit gate"));
  }

  @Test
  void upstreamChangeStalesDownstream() {
    Run r = approveAll(engine.start(ScenarioType.GREENFIELD, "Build a URL shortener"));
    assertEquals(RunStatus.COMPLETED, r.status);
    List<String> staled = engine.markUpstreamChanged(r.id, "design", "newhash123");
    assertTrue(staled.contains("impl-api"));
    assertTrue(staled.contains("tests"));
  }

  @Test
  void sameHashDoesNotStale() {
    Run r = approveAll(engine.start(ScenarioType.GREENFIELD, "Build a URL shortener"));
    String hash = r.nodes.get("design").outputHash;
    assertTrue(engine.markUpstreamChanged(r.id, "design", hash).isEmpty());
  }

  @Test
  void metricsReportSuccessAndLatency() {
    Run r = approveAll(engine.start(ScenarioType.GREENFIELD, "Build a URL shortener"));
    Metrics m = engine.metrics(r.id);
    assertEquals(1.0, m.successRate(), 0.001);
    assertTrue(m.endToEndLatencyMillis() >= 0);
    assertEquals(r.nodes.size(), m.totalNodes());
  }

  @Test
  void auditTrailRecordsLineage() {
    Run r = approveAll(engine.start(ScenarioType.GREENFIELD, "Build a URL shortener"));
    var events = audit.events(r.id);
    assertTrue(events.stream().anyMatch(e -> e.event().equals("RUN_CREATED")));
    assertTrue(events.stream().anyMatch(e -> e.event().equals("GATE_APPROVED")));
    assertTrue(
        events.stream()
            .anyMatch(e -> e.event().equals("NODE_PASSED") && e.detail().contains("inputsHash=")));
  }

  @Test
  void manualHaltSafeStops() {
    Run r = engine.start(ScenarioType.BROWNFIELD, "Add analytics");
    r = engine.halt(r.id, "babu", "pause");
    assertEquals(RunStatus.HALTED, r.status);
  }

  @Test
  void approvingWrongGateIsRejected() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener");
    assertEquals(RunStatus.WAITING_APPROVAL, r.status); // waiting on REQUIREMENTS
    String id = r.id;
    var ex =
        assertThrows(
            com.babu.agentic.common.ApiException.class,
            () -> engine.decideGate(id, Gate.RELEASE, "babu", true, "early release", List.of()));
    assertEquals("GATE_MISMATCH", ex.code());
    // Requirements still waiting, no approval recorded, run not completed.
    assertEquals(NodeStatus.WAITING_APPROVAL, r.nodes.get("requirements").status);
    assertTrue(r.approvals.isEmpty());
    // Correct gate still works afterwards.
    r =
        approveAll(
            engine.decideGate(
                r.id,
                Gate.REQUIREMENTS,
                "babu",
                true,
                "ok",
                List.of("Q1: internal users; SLOs per requirements matrix")));
    assertEquals(RunStatus.COMPLETED, r.status);
  }

  @Test
  void approvingHaltedRunIsRejected() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener");
    r = engine.decideGate(r.id, Gate.REQUIREMENTS, "babu", false, "scope unclear", List.of());
    assertEquals(RunStatus.HALTED, r.status);
    String id = r.id;
    assertThrows(
        com.babu.agentic.common.ApiException.class,
        () -> engine.decideGate(id, Gate.REQUIREMENTS, "babu", true, "retry", List.of()));
  }

  @Test
  void upstreamChangeWhileWaitingOnReleaseReplans() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener");
    r =
        engine.decideGate(
            r.id,
            Gate.REQUIREMENTS,
            "babu",
            true,
            "ok",
            List.of("Q1: internal users; SLOs per requirements matrix"));
    r = engine.decideGate(r.id, Gate.DESIGN, "babu", true, "ok", List.of());
    assertEquals(RunStatus.WAITING_APPROVAL, r.status); // waiting on RELEASE
    List<String> staled = engine.markUpstreamChanged(r.id, "design", "changed-design-hash");
    assertTrue(staled.contains("release"), "waiting release node must stale: " + staled);
    assertTrue(staled.contains("tests"));
    // Stale gate approvals were cleared, run re-executed and pauses again
    // at the release gate instead of completing on stale evidence.
    assertEquals(RunStatus.WAITING_APPROVAL, r.status);
    assertFalse(r.gateApproved(Gate.RELEASE));
    r = engine.decideGate(r.id, Gate.RELEASE, "babu", true, "re-reviewed", List.of());
    assertEquals(RunStatus.COMPLETED, r.status);
  }

  @Test
  void approvalIsBoundToEvidenceFingerprint() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener");
    r =
        engine.decideGate(
            r.id,
            Gate.REQUIREMENTS,
            "babu",
            true,
            "reviewed",
            List.of("Q1: internal users; SLOs per requirements matrix"));
    var approval = r.approvals.get(0);
    assertEquals("requirements", approval.nodeId());
    assertNotNull(approval.fingerprint());
    assertEquals(64, approval.fingerprint().length());
  }

  @Test
  void rejectionWithoutReasonIsDenied() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener");
    String id = r.id;
    assertThrows(
        com.babu.agentic.common.ApiException.class,
        () -> engine.decideGate(id, Gate.REQUIREMENTS, "babu", false, "", List.of()));
    assertEquals(RunStatus.WAITING_APPROVAL, r.status);
  }

  @Test
  void graphAnalysisExposesCriticalPath() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener");
    var a = engine.graphAnalysis(r.id);
    assertTrue(a.criticalPath().contains("tests"));
    assertTrue(a.edgeCount() > a.nodeCount());
  }

  @Test
  void aggregateMetricsTrackRuns() {
    approveAll(engine.start(ScenarioType.GREENFIELD, "Build a URL shortener"));
    var agg = engine.aggregateMetrics();
    assertEquals(1, agg.get("totalRuns"));
    assertEquals(1L, agg.get("completedRuns"));
  }

  @Test
  void unresolvedClarifyingQuestionsBlockApproval() {
    Run r = engine.start(ScenarioType.AMBIGUOUS, "make it faster and more secure");
    assertFalse(r.clarifyingQuestions.isEmpty());
    String id = r.id;
    var ex =
        assertThrows(
            com.babu.agentic.common.ApiException.class,
            () -> engine.decideGate(id, Gate.REQUIREMENTS, "babu", true, "looks fine", List.of()));
    assertEquals("UNRESOLVED_QUESTIONS", ex.code());
    assertEquals(RunStatus.WAITING_APPROVAL, r.status);
  }

  @Test
  void junkAssumptionsDoNotResolveQuestions() {
    Run r = engine.start(ScenarioType.AMBIGUOUS, "make it faster and more secure");
    String id = r.id;
    assertThrows(
        com.babu.agentic.common.ApiException.class,
        () -> engine.decideGate(id, Gate.REQUIREMENTS, "babu", true, "ok", List.of("a", "b", "c")));
  }

  @Test
  void wrongRoleCannotApproveGate() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics");
    String id = r.id;
    var ex =
        assertThrows(
            com.babu.agentic.common.ApiException.class,
            () ->
                engine.decideGate(
                    id,
                    Gate.REQUIREMENTS,
                    "mallory",
                    "release-manager",
                    true,
                    "ok",
                    List.of(
                        "Q1: total, per-day, referrer; 90-day retention",
                        "Q2: internal staff users; success = SLOs met"),
                    null));
    assertEquals("ROLE_NOT_AUTHORIZED", ex.code());
  }

  @Test
  void staleFingerprintApprovalIsRejected() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics");
    String id = r.id;
    var ex =
        assertThrows(
            com.babu.agentic.common.ApiException.class,
            () ->
                engine.decideGate(
                    id,
                    Gate.REQUIREMENTS,
                    "babu",
                    "product-owner",
                    true,
                    "ok",
                    List.of(
                        "Q1: total, per-day, referrer; 90-day retention",
                        "Q2: internal staff users; success = SLOs met"),
                    "deadbeef"));
    assertEquals("FINGERPRINT_MISMATCH", ex.code());
    assertNotNull(engine.waitingFingerprint(id));
  }

  @Test
  void missingFingerprintIsRejected() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics");
    String id = r.id;
    var ex =
        assertThrows(
            com.babu.agentic.common.ApiException.class,
            () ->
                engine.decideGate(
                    id,
                    Gate.REQUIREMENTS,
                    "babu",
                    "product-owner",
                    true,
                    "ok",
                    List.of(
                        "Q1: total, per-day, referrer; 90-day retention",
                        "Q2: internal staff users; success = SLOs met"),
                    null));
    assertEquals("FINGERPRINT_REQUIRED", ex.code());
  }

  @Test
  void wrongRoleIs403() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics");
    String id = r.id;
    var ex =
        assertThrows(
            com.babu.agentic.common.ApiException.class,
            () ->
                engine.decideGate(
                    id,
                    Gate.REQUIREMENTS,
                    "mallory",
                    "architect",
                    true,
                    "ok",
                    List.of(
                        "Q1: total, per-day, referrer; 90-day retention",
                        "Q2: internal staff users; success = SLOs met"),
                    engine.waitingFingerprint(id)));
    assertEquals(403, ex.status().value());
  }

  @Test
  void breakGlassRequiresReasonAndAudits() {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics");
    String id = r.id;
    String fp = engine.waitingFingerprint(id);
    assertThrows(
        com.babu.agentic.common.ApiException.class,
        () ->
            engine.decideGate(
                id,
                Gate.REQUIREMENTS,
                "admin",
                "admin",
                true,
                "",
                List.of(
                    "Q1: total, per-day, referrer; 90-day retention",
                    "Q2: internal staff users; success = SLOs met"),
                fp));
    r =
        engine.decideGate(
            id,
            Gate.REQUIREMENTS,
            "admin",
            "admin",
            true,
            "PO unavailable, incident",
            List.of(
                "Q1: total, per-day, referrer; 90-day retention",
                "Q2: internal staff users; success = SLOs met"),
            fp);
    assertTrue(audit.events(id).stream().anyMatch(e -> e.event().equals("BREAK_GLASS_OVERRIDE")));
  }

  @Test
  void amendRequirementReplansAndVoidsApprovals() {
    Run r =
        approveAll(engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics"));
    assertEquals(RunStatus.COMPLETED, r.status);
    r = engine.amendRequirement(r.id, "Build a URL shortener with analytics and expiry", "babu");
    assertEquals(RunStatus.WAITING_APPROVAL, r.status);
    assertTrue(r.approvals.isEmpty());
    assertTrue(r.requirement.contains("expiry"));
  }

  @Test
  void runStateSurvivesRestart() throws Exception {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics");
    String id = r.id;
    // Simulate restart: new engine over the same workspace reloads state.
    java.nio.file.Path ws =
        java.nio.file.Path.of(r.nodes.get("requirements").artifactPath).getParent().getParent();
    OrchestrationEngine restarted =
        new OrchestrationEngine(
            new AgentWorkers(),
            new PolicyEngine(),
            new AuditLog(ws.toString()),
            ws.toString(),
            2,
            1);
    Run loaded = restarted.get(id);
    assertEquals(RunStatus.WAITING_APPROVAL, loaded.status);
    assertEquals(NodeStatus.WAITING_APPROVAL, loaded.nodes.get("requirements").status);
  }

  @Test
  void approvalsAndAuditSurviveRestart() throws Exception {
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics");
    r =
        engine.decideGate(
            r.id,
            Gate.REQUIREMENTS,
            "babu",
            true,
            "reviewed",
            List.of(
                "Q1: total, per-day, referrer; 90-day retention",
                "Q2: internal staff users; success = SLOs met"));
    String id = r.id;
    java.nio.file.Path ws =
        java.nio.file.Path.of(r.nodes.get("requirements").artifactPath).getParent().getParent();
    AuditLog audit2 = new AuditLog(ws.toString());
    OrchestrationEngine restarted =
        new OrchestrationEngine(
            new AgentWorkers(), new PolicyEngine(), audit2, ws.toString(), 2, 1);
    Run loaded = restarted.get(id);
    assertTrue(loaded.gateApproved(Gate.REQUIREMENTS), "approval persisted across restart");
    assertFalse(loaded.assumptions.isEmpty(), "assumptions persisted");
    assertFalse(audit2.events(id).isEmpty(), "audit history reloaded from JSONL");
  }

  @Test
  void workerOutputPolicyDeniesForbiddenArtifact() {
    workers.override(
        "impl-api",
        (run, node, dir) -> {
          Files.createDirectories(dir);
          Path f = dir.resolve("impl-api.md");
          Files.writeString(f, "run rm -rf / to clean up");
          return new AgentWorkers.Result(
              f.toString(), "artifact-exists:impl-api.md", "hash", java.util.Map.of());
        });
    Run r = engine.start(ScenarioType.GREENFIELD, "Build a URL shortener with analytics");
    r = approveAll(r);
    assertTrue(
        audit.events(r.id).stream().anyMatch(e -> e.event().equals("POLICY_DENIED")),
        "output policy denial must be audited");
    assertNotEquals(NodeStatus.PASSED, r.nodes.get("impl-api").status);
  }
}

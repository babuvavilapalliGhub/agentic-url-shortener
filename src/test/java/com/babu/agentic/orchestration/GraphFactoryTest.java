package com.babu.agentic.orchestration;

import static com.babu.agentic.orchestration.Model.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GraphFactoryTest {
  @Test
  void greenfieldHasThreeHumanGates() {
    var gates =
        GraphFactory.graphFor(ScenarioType.GREENFIELD).stream()
            .map(NodeDef::gate)
            .filter(g -> g != Gate.NONE)
            .toList();
    assertEquals(java.util.List.of(Gate.REQUIREMENTS, Gate.DESIGN, Gate.RELEASE), gates);
  }

  @Test
  void testNodeIsJoinBarrier() {
    NodeDef tests =
        GraphFactory.graphFor(ScenarioType.GREENFIELD).stream()
            .filter(n -> n.id().equals("tests"))
            .findFirst()
            .orElseThrow();
    assertEquals(3, tests.dependencies().size());
    assertEquals(JoinPolicy.ALL, tests.joinPolicy());
  }

  @Test
  void remediationIsConditional() {
    NodeDef rem =
        GraphFactory.graphFor(ScenarioType.GREENFIELD).stream()
            .filter(n -> n.id().equals("remediation"))
            .findFirst()
            .orElseThrow();
    assertEquals("security.errorCount>0", rem.condition());
  }

  @Test
  void brownfieldStartsWithImpactAnalysis() {
    assertEquals("impact", GraphFactory.graphFor(ScenarioType.BROWNFIELD).get(0).id());
  }

  @Test
  void ambiguousStartsWithClarify() {
    assertEquals("clarify", GraphFactory.graphFor(ScenarioType.AMBIGUOUS).get(0).id());
  }

  @Test
  void ambiguityDetectionFindsVagueWords() {
    var q = AgentWorkers.ambiguities("make it faster and more secure");
    assertTrue(q.size() >= 2);
  }

  @Test
  void clearRequirementHasNoQuestions() {
    assertTrue(
        AgentWorkers.ambiguities(
                "Build a URL shortener with create, redirect, stats and expiry APIs")
            .isEmpty());
  }

  @Test
  void decompositionDependsOnRequirement() {
    var plain = GraphFactory.graphFor(ScenarioType.GREENFIELD, "Build a URL shortener");
    var rich =
        GraphFactory.graphFor(
            ScenarioType.GREENFIELD,
            "Build a URL shortener with link expiry, api key auth and metrics");
    assertTrue(rich.size() > plain.size(), "named capabilities add branches");
    assertTrue(rich.stream().anyMatch(d -> d.id().equals("impl-expiry")));
    assertTrue(rich.stream().anyMatch(d -> d.id().equals("impl-auth")));
    assertTrue(rich.stream().anyMatch(d -> d.id().equals("impl-observability")));
    var tests = rich.stream().filter(d -> d.id().equals("tests")).findFirst().orElseThrow();
    assertTrue(
        tests
            .dependencies()
            .containsAll(java.util.List.of("impl-expiry", "impl-auth", "impl-observability")));
  }

  @Test
  void matrixRowsDeriveFromRequirement() {
    var plain = RequirementsMatrix.rowsFor("Build a URL shortener");
    var rich =
        RequirementsMatrix.rowsFor("Build a shortener with expiry, api key auth and metrics");
    assertTrue(rich.size() > plain.size());
    assertTrue(rich.stream().anyMatch(r -> r.deliveredBy().equals("impl-expiry")));
    assertTrue(rich.stream().anyMatch(r -> r.deliveredBy().equals("impl-auth")));
    assertTrue(
        RequirementsMatrix.markdown("with expiry").contains("Requirement-named link expiry"));
  }
}

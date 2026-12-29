package com.babu.agentic.orchestration;

import static com.babu.agentic.orchestration.Model.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.*;

class GraphValidatorTest {
  @Test
  void greenfieldLevelsShowParallelism() {
    var a = GraphValidator.analyze(GraphFactory.graphFor(ScenarioType.GREENFIELD));
    assertTrue(a.maxParallelism() >= 3, "implementation branches fan out: " + a.executionLevels());
    assertEquals("requirements", a.criticalPath().get(0));
    assertEquals("release", a.criticalPath().get(a.criticalPath().size() - 1));
  }

  @Test
  void cycleIsRejected() {
    var defs =
        List.of(
            NodeDef.builder("a", "A").deps("b").build(),
            NodeDef.builder("b", "B").deps("a").build());
    assertThrows(IllegalArgumentException.class, () -> GraphValidator.analyze(defs));
  }

  @Test
  void unknownDependencyIsRejected() {
    var defs = List.of(NodeDef.builder("a", "A").deps("ghost").build());
    assertThrows(IllegalArgumentException.class, () -> GraphValidator.analyze(defs));
  }

  @Test
  void duplicateIdIsRejected() {
    var defs = List.of(NodeDef.builder("a", "A").build(), NodeDef.builder("a", "A2").build());
    assertThrows(IllegalArgumentException.class, () -> GraphValidator.analyze(defs));
  }

  @Test
  void selfDependencyIsRejected() {
    var defs = List.of(NodeDef.builder("a", "A").deps("a").build());
    assertThrows(IllegalArgumentException.class, () -> GraphValidator.analyze(defs));
  }

  @Test
  void brownfieldAndAmbiguousGraphsAreValid() {
    assertDoesNotThrow(
        () -> GraphValidator.analyze(GraphFactory.graphFor(ScenarioType.BROWNFIELD)));
    assertDoesNotThrow(() -> GraphValidator.analyze(GraphFactory.graphFor(ScenarioType.AMBIGUOUS)));
  }
}

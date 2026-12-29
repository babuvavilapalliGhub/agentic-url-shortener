package com.babu.agentic.orchestration;

import static com.babu.agentic.orchestration.Model.*;

import java.util.List;

/**
 * Scenario graphs. Note the shape: implementation branches fan out in parallel after the design
 * gate, the test node is a join barrier, the remediation branch is conditional on security
 * findings, and three human gates (requirements, design, release) bound agent autonomy.
 */
public final class GraphFactory {
  private GraphFactory() {}

  public static List<NodeDef> graphFor(ScenarioType scenario) {
    return switch (scenario) {
      case GREENFIELD -> greenfield();
      case BROWNFIELD -> brownfield();
      case AMBIGUOUS -> ambiguous();
    };
  }

  private static List<NodeDef> greenfield() {
    return List.of(
        NodeDef.builder("requirements", "Understand requirement")
            .stage("requirements")
            .role("requirements-analyst")
            .gate(Gate.REQUIREMENTS)
            .scope("workspace/requirements")
            .build(),
        NodeDef.builder("design", "Architecture and contracts")
            .stage("design")
            .role("architect")
            .deps("requirements")
            .gate(Gate.DESIGN)
            .scope("workspace/design")
            .build(),
        NodeDef.builder("impl-api", "Implement REST API")
            .deps("design")
            .scope("workspace/src/api")
            .build(),
        NodeDef.builder("impl-persistence", "Implement persistence")
            .deps("design")
            .scope("workspace/src/persistence")
            .build(),
        NodeDef.builder("impl-analytics", "Implement analytics")
            .deps("design")
            .scope("workspace/src/analytics")
            .fallback("manual-analytics-report")
            .build(),
        NodeDef.builder("tests", "Test suite (join barrier)")
            .stage("testing")
            .role("tester")
            .deps("impl-api", "impl-persistence", "impl-analytics")
            .scope("workspace/tests")
            .build(),
        NodeDef.builder("security", "Security review")
            .stage("security")
            .role("security-reviewer")
            .deps("tests")
            .scope("workspace/security")
            .build(),
        NodeDef.builder("remediation", "Remediate security findings")
            .deps("security")
            .condition("security.errorCount>0")
            .scope("workspace/src")
            .build(),
        NodeDef.builder("docs", "Documentation")
            .stage("documentation")
            .role("doc-writer")
            .deps("tests")
            .scope("workspace/docs")
            .build(),
        NodeDef.builder("release", "Release readiness")
            .stage("release")
            .role("release-manager")
            .deps("security", "docs")
            .gate(Gate.RELEASE)
            .scope("workspace/release")
            .action("prepare release readiness report")
            .build());
  }

  private static List<NodeDef> brownfield() {
    return List.of(
        NodeDef.builder("impact", "Impact analysis")
            .stage("analysis")
            .role("impact-analyst")
            .scope("workspace/analysis")
            .build(),
        NodeDef.builder("requirements", "Understand change")
            .stage("requirements")
            .role("requirements-analyst")
            .deps("impact")
            .gate(Gate.REQUIREMENTS)
            .scope("workspace/requirements")
            .build(),
        NodeDef.builder("design", "Design the change")
            .stage("design")
            .role("architect")
            .deps("requirements")
            .gate(Gate.DESIGN)
            .scope("workspace/design")
            .build(),
        NodeDef.builder("impl-expiry", "Implement link expiry")
            .deps("design")
            .scope("workspace/src/expiry")
            .build(),
        NodeDef.builder("impl-analytics", "Implement click analytics")
            .deps("design")
            .scope("workspace/src/analytics")
            .build(),
        NodeDef.builder("tests", "Regression + new tests (join barrier)")
            .stage("testing")
            .role("tester")
            .deps("impl-expiry", "impl-analytics")
            .scope("workspace/tests")
            .build(),
        NodeDef.builder("security", "Security review")
            .stage("security")
            .role("security-reviewer")
            .deps("tests")
            .scope("workspace/security")
            .build(),
        NodeDef.builder("remediation", "Remediate security findings")
            .deps("security")
            .condition("security.errorCount>0")
            .scope("workspace/src")
            .build(),
        NodeDef.builder("docs", "Update documentation")
            .stage("documentation")
            .role("doc-writer")
            .deps("tests")
            .scope("workspace/docs")
            .build(),
        NodeDef.builder("release", "Release readiness")
            .stage("release")
            .role("release-manager")
            .deps("security", "docs")
            .gate(Gate.RELEASE)
            .scope("workspace/release")
            .action("prepare release readiness report")
            .build());
  }

  private static List<NodeDef> ambiguous() {
    // Same delivery graph, but clarification is an explicit first node and
    // the requirements gate cannot pass until questions are answered or
    // assumptions are recorded by a human.
    List<NodeDef> base = new java.util.ArrayList<>();
    base.add(
        NodeDef.builder("clarify", "Clarify ambiguous requirement")
            .stage("requirements")
            .role("requirements-analyst")
            .scope("workspace/requirements")
            .build());
    base.add(
        NodeDef.builder("requirements", "Record assumptions and normalize")
            .stage("requirements")
            .role("requirements-analyst")
            .deps("clarify")
            .gate(Gate.REQUIREMENTS)
            .scope("workspace/requirements")
            .build());
    greenfield().stream().skip(1).forEach(base::add);
    return List.copyOf(base);
  }
}

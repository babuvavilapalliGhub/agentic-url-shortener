package com.babu.agentic.orchestration;

import static com.babu.agentic.orchestration.Model.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Scenario graphs. Note the shape: implementation branches fan out in parallel after the design
 * gate, the test node is a join barrier, the remediation branch is conditional on security
 * findings, and three human gates (requirements, design, release) bound agent autonomy.
 */
public final class GraphFactory {
  private GraphFactory() {}

  /**
   * Requirement-derived decomposition: the base scenario graph plus extra implementation branches
   * for capabilities the requirement actually names (expiry/TTL, authentication, observability).
   * The test join barrier gains those branches as dependencies, so the breakdown depends on the
   * ask.
   */
  public static List<NodeDef> graphFor(ScenarioType scenario, String requirement) {
    List<NodeDef> base = new ArrayList<>(graphFor(scenario));
    String req = requirement == null ? "" : requirement.toLowerCase();
    List<NodeDef> extra = new ArrayList<>();
    if (req.contains("expir") || req.contains("ttl"))
      extra.add(
          NodeDef.builder("impl-expiry", "Implement link expiry")
              .deps("design")
              .scope("workspace/src/expiry")
              .build());
    if (req.contains("auth") || req.contains("login") || req.contains("api key"))
      extra.add(
          NodeDef.builder("impl-auth", "Implement authentication")
              .deps("design")
              .scope("workspace/src/auth")
              .build());
    if (req.contains("metric") || req.contains("monitor") || req.contains("observab"))
      extra.add(
          NodeDef.builder("impl-observability", "Implement metrics and tracing")
              .deps("design")
              .scope("workspace/src/observability")
              .build());
    java.util.Set<String> existing =
        base.stream().map(NodeDef::id).collect(java.util.stream.Collectors.toSet());
    extra.removeIf(d -> existing.contains(d.id()));
    if (extra.isEmpty()) return base;
    List<String> extraIds = extra.stream().map(NodeDef::id).toList();
    List<NodeDef> result = new ArrayList<>();
    for (NodeDef d : base) {
      if (d.id().equals("tests")) {
        List<String> deps = new ArrayList<>(d.dependencies());
        deps.addAll(extraIds);
        result.add(
            new NodeDef(
                d.id(),
                d.title(),
                d.stage(),
                d.agentRole(),
                deps,
                d.joinPolicy(),
                d.gate(),
                d.condition(),
                d.fallbackNodeId(),
                d.writeScope(),
                d.plannedAction()));
        result.addAll(extra);
      } else {
        result.add(d);
      }
    }
    return result;
  }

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

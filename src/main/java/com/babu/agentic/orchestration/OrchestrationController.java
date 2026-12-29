package com.babu.agentic.orchestration;

import static com.babu.agentic.orchestration.Model.*;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/**
 * REST surface for the orchestration layer: start runs, inspect the graph and lineage, decide human
 * gates, halt/resume, read metrics.
 */
@RestController
@RequestMapping("/api/orchestration")
public class OrchestrationController {
  private final OrchestrationEngine engine;
  private final AuditLog audit;
  private final ApproverDirectory approvers;

  public OrchestrationController(
      OrchestrationEngine engine, AuditLog audit, ApproverDirectory approvers) {
    this.engine = engine;
    this.audit = audit;
    this.approvers = approvers;
  }

  public record StartRunRequest(@NotNull ScenarioType scenario, @NotBlank String requirement) {}

  public record GateDecisionRequest(
      String approver,
      boolean approved,
      String reason,
      List<String> assumptions,
      String expectedFingerprint) {}

  public record NodeView(
      String id,
      String title,
      String stage,
      String agentRole,
      List<String> dependencies,
      String joinPolicy,
      String gate,
      String condition,
      String status,
      int attempts,
      String evidence,
      String artifactPath,
      String outputHash,
      String inputsHash,
      String error) {}

  public record RunView(
      String id,
      String scenario,
      String requirement,
      String status,
      Instant createdAt,
      List<NodeView> nodes,
      List<Approval> approvals,
      List<String> assumptions,
      List<String> clarifyingQuestions,
      String waitingFingerprint) {}

  @PostMapping("/runs")
  RunView start(@RequestBody @jakarta.validation.Valid StartRunRequest req) {
    return view(engine.start(req.scenario(), req.requirement()));
  }

  @GetMapping("/runs")
  List<RunView> list() {
    return engine.list().stream().map(this::view).toList();
  }

  @GetMapping("/runs/{id}")
  RunView get(@PathVariable String id) {
    return view(engine.get(id));
  }

  @PostMapping("/runs/{id}/gates/{gate}")
  RunView decide(
      @PathVariable String id,
      @PathVariable Gate gate,
      @RequestHeader(value = "X-Approver-Token", required = false) String token,
      @RequestBody @jakarta.validation.Valid GateDecisionRequest req) {
    ApproverDirectory.Identity who = approvers.authenticate(token);
    return view(
        engine.decideGate(
            id,
            gate,
            who.name(),
            who.role(),
            req.approved(),
            req.reason() == null ? "" : req.reason(),
            req.assumptions(),
            req.expectedFingerprint()));
  }

  @PostMapping("/runs/{id}/halt")
  RunView halt(
      @PathVariable String id,
      @RequestHeader(value = "X-Approver-Token", required = false) String token) {
    return view(engine.halt(id, approvers.authenticate(token).name(), "Manual halt"));
  }

  @PostMapping("/runs/{id}/resume")
  RunView resume(
      @PathVariable String id,
      @RequestHeader(value = "X-Approver-Token", required = false) String token) {
    return view(engine.resume(id, approvers.authenticate(token).name()));
  }

  @PostMapping("/runs/{id}/nodes/{nodeId}/changed")
  Map<String, Object> changed(
      @PathVariable String id,
      @PathVariable String nodeId,
      @RequestParam String newHash,
      @RequestHeader(value = "X-Approver-Token", required = false) String token) {
    String actor = approvers.authenticate(token).name();
    return Map.of(
        "runId",
        id,
        "nodeId",
        nodeId,
        "staledNodes",
        engine.markUpstreamChanged(id, nodeId, newHash, actor));
  }

  @PostMapping("/runs/{id}/amend")
  RunView amend(
      @PathVariable String id,
      @RequestParam String newRequirement,
      @RequestHeader(value = "X-Approver-Token", required = false) String token) {
    ApproverDirectory.Identity who = approvers.authenticate(token);
    if (!who.role().equals("product-owner") && !who.role().equals("admin"))
      throw new com.babu.agentic.common.ApiException(
          org.springframework.http.HttpStatus.FORBIDDEN,
          "ROLE_NOT_AUTHORIZED",
          "Requirement amendment requires product-owner role");
    return view(engine.amendRequirement(id, newRequirement, who.name()));
  }

  @GetMapping("/runs/{id}/metrics")
  Metrics metrics(@PathVariable String id) {
    return engine.metrics(id);
  }

  @GetMapping("/runs/{id}/graph")
  GraphValidator.Analysis graph(@PathVariable String id) {
    return engine.graphAnalysis(id);
  }

  @GetMapping("/runs/{id}/timeline")
  List<AuditEvent> timeline(@PathVariable String id) {
    engine.get(id);
    return audit.events(id);
  }

  /** One-screen executive summary: status, gates, metrics, critical path. */
  @GetMapping("/runs/{id}/summary")
  Map<String, Object> summary(@PathVariable String id) {
    Run r = engine.get(id);
    Metrics m = engine.metrics(id);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("runId", r.id);
    out.put("scenario", r.scenario.name());
    out.put("status", r.status.name());
    out.put("requirement", r.requirement);
    out.put("successRate", m.successRate());
    out.put("passedNodes", m.passedNodes() + "/" + m.totalNodes());
    out.put("retries", m.retryCount());
    out.put("rollbacks", m.rollbackCount());
    out.put("haltToResumeMillis", m.haltToResumeMillis());
    out.put(
        "mttrMillis", m.haltToResumeMillis()); // deprecated alias: halt-to-resume, incl. human wait
    out.put("gateWaitMillis", r.gateWaitMillis);
    out.put("approvals", r.approvals);
    out.put("criticalPath", engine.graphAnalysis(id).criticalPath());
    out.put("waitingFingerprint", engine.waitingFingerprint(id));
    return out;
  }

  @GetMapping("/metrics")
  Map<String, Object> aggregate() {
    return engine.aggregateMetrics();
  }

  @GetMapping("/runs/{id}/audit")
  List<AuditEvent> audit(@PathVariable String id) {
    engine.get(id);
    return audit.events(id);
  }

  private RunView view(Run r) {
    List<NodeView> nodes =
        r.nodes.values().stream()
            .map(
                n ->
                    new NodeView(
                        n.def.id(),
                        n.def.title(),
                        n.def.stage(),
                        n.def.agentRole(),
                        n.def.dependencies(),
                        n.def.joinPolicy().name(),
                        n.def.gate().name(),
                        n.def.condition(),
                        n.status.name(),
                        n.attempts,
                        n.evidence,
                        n.artifactPath,
                        n.outputHash,
                        n.inputsHash,
                        n.error))
            .toList();
    return new RunView(
        r.id,
        r.scenario.name(),
        r.requirement,
        r.status.name(),
        r.createdAt,
        nodes,
        List.copyOf(r.approvals),
        List.copyOf(r.assumptions),
        List.copyOf(r.clarifyingQuestions),
        engine.waitingFingerprint(r.id));
  }
}

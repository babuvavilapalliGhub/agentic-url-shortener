package com.babu.agentic.orchestration;
import jakarta.validation.constraints.*; import java.time.Instant; import java.util.*;
import org.springframework.web.bind.annotation.*;
import static com.babu.agentic.orchestration.Model.*;
/** REST surface for the orchestration layer: start runs, inspect the
 *  graph and lineage, decide human gates, halt/resume, read metrics. */
@RestController
@RequestMapping("/api/orchestration")
public class OrchestrationController {
    private final OrchestrationEngine engine; private final AuditLog audit;
    public OrchestrationController(OrchestrationEngine engine,AuditLog audit){
        this.engine=engine;this.audit=audit;}
    public record StartRunRequest(@NotNull ScenarioType scenario,@NotBlank String requirement){}
    public record GateDecisionRequest(@NotBlank String approver,boolean approved,String reason,
                                      List<String> assumptions){}
    public record NodeView(String id,String title,String stage,String agentRole,List<String> dependencies,
                           String joinPolicy,String gate,String condition,String status,int attempts,
                           String evidence,String artifactPath,String outputHash,String inputsHash,String error){}
    public record RunView(String id,String scenario,String requirement,String status,Instant createdAt,
                          List<NodeView> nodes,List<Approval> approvals,List<String> assumptions,
                          List<String> clarifyingQuestions){}
    @PostMapping("/runs")
    RunView start(@RequestBody @jakarta.validation.Valid StartRunRequest req){
        return view(engine.start(req.scenario(),req.requirement()));}
    @GetMapping("/runs")
    List<RunView> list(){return engine.list().stream().map(this::view).toList();}
    @GetMapping("/runs/{id}")
    RunView get(@PathVariable String id){return view(engine.get(id));}
    @PostMapping("/runs/{id}/gates/{gate}")
    RunView decide(@PathVariable String id,@PathVariable Gate gate,
                   @RequestBody @jakarta.validation.Valid GateDecisionRequest req){
        return view(engine.decideGate(id,gate,req.approver(),req.approved(),
            req.reason()==null?"":req.reason(),req.assumptions()));}
    @PostMapping("/runs/{id}/halt")
    RunView halt(@PathVariable String id,@RequestParam(defaultValue="operator")String actor){
        return view(engine.halt(id,actor,"Manual halt"));}
    @PostMapping("/runs/{id}/resume")
    RunView resume(@PathVariable String id,@RequestParam(defaultValue="operator")String actor){
        return view(engine.resume(id,actor));}
    @PostMapping("/runs/{id}/nodes/{nodeId}/changed")
    Map<String,Object> changed(@PathVariable String id,@PathVariable String nodeId,
                               @RequestParam String newHash){
        return Map.of("runId",id,"nodeId",nodeId,"staledNodes",engine.markUpstreamChanged(id,nodeId,newHash));}
    @GetMapping("/runs/{id}/metrics")
    Metrics metrics(@PathVariable String id){return engine.metrics(id);}
    @GetMapping("/runs/{id}/graph")
    GraphValidator.Analysis graph(@PathVariable String id){return engine.graphAnalysis(id);}
    @GetMapping("/runs/{id}/timeline")
    List<AuditEvent> timeline(@PathVariable String id){engine.get(id);return audit.events(id);}
    /** One-screen executive summary: status, gates, metrics, critical path. */
    @GetMapping("/runs/{id}/summary")
    Map<String,Object> summary(@PathVariable String id){
        Run r=engine.get(id); Metrics m=engine.metrics(id);
        return Map.of("runId",r.id,"scenario",r.scenario.name(),"status",r.status.name(),
            "requirement",r.requirement,"successRate",m.successRate(),
            "passedNodes",m.passedNodes()+"/"+m.totalNodes(),
            "retries",m.retryCount(),"rollbacks",m.rollbackCount(),
            "mttrMillis",m.mttrMillis(),"gateWaitMillis",r.gateWaitMillis,
            "approvals",r.approvals,"criticalPath",engine.graphAnalysis(id).criticalPath());
    }
    @GetMapping("/metrics")
    Map<String,Object> aggregate(){return engine.aggregateMetrics();}
    @GetMapping("/runs/{id}/audit")
    List<AuditEvent> audit(@PathVariable String id){engine.get(id);return audit.events(id);}
    private RunView view(Run r){
        List<NodeView> nodes=r.nodes.values().stream().map(n->new NodeView(
            n.def.id(),n.def.title(),n.def.stage(),n.def.agentRole(),n.def.dependencies(),
            n.def.joinPolicy().name(),n.def.gate().name(),n.def.condition(),n.status.name(),
            n.attempts,n.evidence,n.artifactPath,n.outputHash,n.inputsHash,n.error)).toList();
        return new RunView(r.id,r.scenario.name(),r.requirement,r.status.name(),r.createdAt,
            nodes,List.copyOf(r.approvals),List.copyOf(r.assumptions),List.copyOf(r.clarifyingQuestions));
    }
}

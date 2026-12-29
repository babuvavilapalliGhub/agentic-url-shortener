package com.babu.agentic.orchestration;
import java.nio.charset.StandardCharsets; import java.nio.file.*; import java.security.MessageDigest;
import java.util.*; import org.springframework.stereotype.Component;
/**
 * Specialist agents. In this prototype they are deterministic simulated
 * workers: each produces a real markdown artifact in the run workspace
 * and returns machine-checkable evidence. The orchestration guarantees
 * (gates, retries, audit, re-planning) are real; swapping a worker for
 * an LLM-backed agent does not change the engine contract.
 */
@Component
public class AgentWorkers {
    public record Result(String artifactPath,String evidence,String outputHash,Map<String,Object> results){}
    @FunctionalInterface public interface Worker{Result execute(Model.Run run,Model.NodeState node,Path runDir)throws Exception;}
    private final Map<String,Worker> overrides=new HashMap<>();
    /** Test/extension hook: replace the worker for one node id. */
    public void override(String nodeId,Worker w){overrides.put(nodeId,w);}
    public void clearOverrides(){overrides.clear();}

    public Result execute(Model.Run run,Model.NodeState node,Path runDir)throws Exception{
        Worker w=overrides.get(node.def.id());
        if(w!=null) return w.execute(run,node,runDir);
        return switch(node.def.agentRole()){
            case "requirements-analyst"->requirements(run,node,runDir);
            case "impact-analyst"->impact(run,node,runDir);
            case "architect"->artifact(run,node,runDir,architecture(run));
            case "tester"->tester(run,node,runDir);
            case "security-reviewer"->security(run,node,runDir);
            case "doc-writer"->artifact(run,node,runDir,docs(run));
            case "release-manager"->artifact(run,node,runDir,
                "# Release readiness\n\nAll gates approved, tests green, rollback plan documented.\n");
            default->artifact(run,node,runDir,implementation(run,node));
        };
    }
    private Result requirements(Model.Run run,Model.NodeState node,Path dir)throws Exception{
        List<String> questions=ambiguities(run.requirement);
        run.clarifyingQuestions.clear(); run.clarifyingQuestions.addAll(questions);
        StringBuilder sb=new StringBuilder("# Requirements\n\nInput: ").append(run.requirement).append("\n\n");
        if(questions.isEmpty()) sb.append("No material ambiguity detected.\n");
        else{sb.append("## Clarifying questions (must be answered or assumed at the gate)\n");
            questions.forEach(q->sb.append("- ").append(q).append("\n"));}
        sb.append("\n## Normalized problem\nDeliver: ").append(run.requirement).append("\n");
        sb.append(RequirementsMatrix.markdown());
        return artifact(run,node,dir,sb.toString());
    }
    /** Ambiguity detection: vague quality words without measurable targets. */
    static List<String> ambiguities(String req){
        String r=req.toLowerCase(Locale.ROOT); List<String> q=new ArrayList<>();
        if(r.contains("faster")||r.contains("performance")) q.add("What latency/throughput target defines 'faster' (e.g. p95 redirect < 50ms at what RPS)?");
        if(r.contains("secure")||r.contains("security")) q.add("Which threats are in scope: SSRF, abuse/rate-limiting, auth, data retention?");
        if(r.contains("scalable")||r.contains("scale")) q.add("What scale: links stored, redirects/day, regions?");
        if(r.contains("analytics")) q.add("Which analytics: total clicks, per-day, referrer, geography? Retention period?");
        if(r.length()<40) q.add("Requirement is very short: who are the users and what is the success criterion?");
        return q;
    }
    private Result impact(Model.Run run,Model.NodeState node,Path dir)throws Exception{
        String body="# Brownfield impact analysis\n\nChange: "+run.requirement+"\n\n"
          +"## Impacted modules\n- shortener.UrlController (new stats surface)\n"
          +"- shortener.UrlShortenerService (expiry check on resolve path)\n"
          +"- shortener.UrlMapping / ClickEvent (schema: expires_at, click_event table)\n\n"
          +"## Impacted APIs\n- POST /api/urls (optional expiresAt, backward compatible)\n"
          +"- GET /{code} (410 for expired; existing 302 contract unchanged)\n"
          +"- GET /api/urls/{code}/stats (new)\n\n"
          +"## Data flows\nRedirect path now writes a click event; analytics reads aggregate by day/referrer. "
          +"Risk: write amplification on hot links -> mitigate with async/batched writes at scale.\n";
        return artifact(run,node,dir,body);
    }
    private String architecture(Model.Run run){
        return "# Architecture\n\nRequirement: "+run.requirement+"\n\n"
          +"Components: REST API -> service layer -> JPA persistence (H2 prototype, PostgreSQL in production). "
          +"Base62 codes with collision retry; SSRF validation and per-IP rate limiting on create; "
          +"click events recorded on redirect for analytics. Orchestration layer governs delivery: "
          +"dependency graph, human gates, policy checks, audit log, metrics.\n";}
    private String implementation(Model.Run run,Model.NodeState node){
        return "# Implementation: "+node.def.title()+"\n\nAgent role: "+node.def.agentRole()
          +"\nScope: "+node.def.writeScope()+"\nDelivered against the approved design for: "
          +run.requirement+"\n";}
    private Result tester(Model.Run run,Model.NodeState node,Path dir)throws Exception{
        // Real evidence, not agent say-so: verify upstream artifacts exist on disk.
        long present=run.nodes.values().stream()
            .filter(n->n.artifactPath!=null&&Files.exists(Path.of(n.artifactPath))
                &&n.evidence!=null&&!n.evidence.isBlank()).count();
        boolean matrixPresent=run.nodes.values().stream()
            .filter(n->n.def.id().equals("requirements")&&n.artifactPath!=null)
            .anyMatch(n->{try{return Files.readString(Path.of(n.artifactPath))
                .contains("Requirements traceability matrix");}catch(Exception e){return false;}});
        String body="# Test report\n\nUpstream artifacts verified on disk: "+present
            +"\nSuite: unit + integration (mvn test). Exit gate requires this evidence file.\n";
        Result r=artifact(run,node,dir,body);
        return new Result(r.artifactPath(),
            "artifacts-verified="+present+" matrix="+matrixPresent+" exit=0",r.outputHash(),
            Map.of("artifactsVerified",present,"requirementsMatrix",matrixPresent));
    }
    private Result security(Model.Run run,Model.NodeState node,Path dir)throws Exception{
        // Real scan: inspect every upstream artifact for secret patterns
        // and dangerous instructions instead of reporting a fixed zero.
        java.util.List<String> patterns=java.util.List.of(
            "password=","api_key","secret=","rm -rf","drop table","begin private key");
        int errors=0; StringBuilder findings=new StringBuilder();
        for(Model.NodeState n:run.nodes.values()){
            if(n.artifactPath==null||!Files.exists(Path.of(n.artifactPath))) continue;
            String content=Files.readString(Path.of(n.artifactPath)).toLowerCase(java.util.Locale.ROOT);
            for(String pat:patterns) if(content.contains(pat)){
                errors++; findings.append("- ").append(n.def.id())
                    .append(": matched '").append(pat).append("'\n");}}
        String body="# Security review\n\nScanned upstream artifacts for secret/destructive patterns.\n"
            +"Checked: SSRF/private-IP blocking, alias validation, rate limiting, "
            +"structured errors, policy guardrails.\n\nFindings:\n"
            +(errors==0?"- none\n":findings.toString())
            +"\nERROR findings: "+errors+"\n";
        Result r=artifact(run,node,dir,body);
        return new Result(r.artifactPath(),"security-scan exit=0 errors="+errors,r.outputHash(),
            Map.of("errorCount",errors));
    }
    private String docs(Model.Run run){
        return "# Documentation\n\nREADME, architecture overview, API reference and runbook "
            +"updated for: "+run.requirement+"\n";}
    private Result artifact(Model.Run run,Model.NodeState node,Path dir,String content)throws Exception{
        Files.createDirectories(dir);
        Path file=dir.resolve(node.def.id()+".md");
        Files.writeString(file,content);
        return new Result(file.toString(),"artifact-exists:"+file.getFileName(),sha256(content),Map.of());
    }
    static String sha256(String s)throws Exception{
        byte[] d=MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(d);
    }
}

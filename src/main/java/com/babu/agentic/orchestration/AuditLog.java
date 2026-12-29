package com.babu.agentic.orchestration;
import java.io.IOException; import java.nio.file.*; import java.time.Instant;
import java.util.*; import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value; import org.springframework.stereotype.Component;
/**
 * Append-only audit trail: every transition, approval, retry and policy
 * decision is recorded with actor and reason, in memory for querying and
 * as JSONL on disk so the record survives the process.
 */
@Component
public class AuditLog {
    private final Path workspace;
    private final Map<String,List<Model.AuditEvent>> byRun=new ConcurrentHashMap<>();
    public AuditLog(@Value("${app.orchestration.workspace:./orchestration-runs}")String workspace){
        this.workspace=Path.of(workspace);}
    public synchronized void record(String runId,String nodeId,String actor,String event,String detail){
        Model.AuditEvent e=new Model.AuditEvent(Instant.now(),runId,nodeId,actor,event,detail);
        byRun.computeIfAbsent(runId,k->Collections.synchronizedList(new ArrayList<>())).add(e);
        try{Path dir=workspace.resolve(runId); Files.createDirectories(dir);
            String line="{\"at\":\""+e.at()+"\",\"runId\":\""+runId+"\",\"nodeId\":\""
                +(nodeId==null?"":nodeId)+"\",\"actor\":\""+escape(actor)+"\",\"event\":\""
                +escape(event)+"\",\"detail\":\""+escape(detail)+"\"}\n";
            Files.writeString(dir.resolve("audit.jsonl"),line,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
        }catch(IOException ex){throw new IllegalStateException("Audit write failed",ex);}
    }
    public List<Model.AuditEvent> events(String runId){return List.copyOf(byRun.getOrDefault(runId,List.of()));}
    private String escape(String s){return s==null?"":s.replace("\\","\\\\").replace("\"","\\\"").replace("\n"," ");}
}

package com.babu.agentic.orchestration;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Append-only audit trail: every transition, approval, retry and policy decision is recorded with
 * actor and reason, in memory for querying and as JSONL on disk so the record survives the process.
 */
@Component
public class AuditLog {
  private static final Logger log = LoggerFactory.getLogger(AuditLog.class);
  private final Path workspace;
  private final Map<String, List<Model.AuditEvent>> byRun = new ConcurrentHashMap<>();

  public AuditLog(@Value("${app.orchestration.workspace:./orchestration-runs}") String workspace) {
    this.workspace = Path.of(workspace);
    loadExisting();
  }

  /** Reload audit JSONL written by a previous process so history survives restart. */
  private void loadExisting() {
    if (!Files.isDirectory(workspace)) return;
    java.util.regex.Pattern field =
        java.util.regex.Pattern.compile(
            "\"(at|runId|nodeId|actor|event|detail)\":\"((?:\\\\.|[^\"\\\\])*)\"");
    try (var stream = Files.list(workspace)) {
      for (Path dir : stream.filter(Files::isDirectory).toList()) {
        Path f = dir.resolve("audit.jsonl");
        if (!Files.exists(f)) continue;
        for (String line : Files.readAllLines(f)) {
          java.util.Map<String, String> m = new java.util.HashMap<>();
          var matcher = field.matcher(line);
          while (matcher.find())
            m.put(matcher.group(1), matcher.group(2).replace("\\\\", "\\").replace("\\\"", "\""));
          if (m.containsKey("runId") && m.containsKey("event")) {
            Model.AuditEvent e =
                new Model.AuditEvent(
                    Instant.parse(m.getOrDefault("at", Instant.now().toString())),
                    m.get("runId"),
                    m.getOrDefault("nodeId", "").isEmpty() ? null : m.get("nodeId"),
                    m.getOrDefault("actor", ""),
                    m.get("event"),
                    m.getOrDefault("detail", ""));
            byRun
                .computeIfAbsent(e.runId(), k -> Collections.synchronizedList(new ArrayList<>()))
                .add(e);
          }
        }
      }
    } catch (Exception e) {
      log.warn("non-fatal failure in AuditLog: {}", e.toString());
    }
  }

  public synchronized void record(
      String runId, String nodeId, String actor, String event, String detail) {
    Model.AuditEvent e = new Model.AuditEvent(Instant.now(), runId, nodeId, actor, event, detail);
    byRun.computeIfAbsent(runId, k -> Collections.synchronizedList(new ArrayList<>())).add(e);
    try {
      Path dir = workspace.resolve(runId);
      Files.createDirectories(dir);
      String line =
          "{\"at\":\""
              + e.at()
              + "\",\"runId\":\""
              + runId
              + "\",\"nodeId\":\""
              + (nodeId == null ? "" : nodeId)
              + "\",\"actor\":\""
              + escape(actor)
              + "\",\"event\":\""
              + escape(event)
              + "\",\"detail\":\""
              + escape(detail)
              + "\"}\n";
      Files.writeString(
          dir.resolve("audit.jsonl"), line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (IOException ex) {
      throw new IllegalStateException("Audit write failed", ex);
    }
  }

  public List<Model.AuditEvent> events(String runId) {
    return List.copyOf(byRun.getOrDefault(runId, List.of()));
  }

  private String escape(String s) {
    return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
  }
}

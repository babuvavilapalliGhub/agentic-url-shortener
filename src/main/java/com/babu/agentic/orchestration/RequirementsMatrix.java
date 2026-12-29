package com.babu.agentic.orchestration;

import java.util.List;

/**
 * Requirements traceability matrix + acceptance criteria + measurable non-functional targets. Every
 * requirement maps to the node that delivers it and the test that proves it, so reviewers can trace
 * requirement -> design -> code -> evidence without guessing.
 */
public final class RequirementsMatrix {
  private RequirementsMatrix() {}

  public record Row(
      String id,
      String requirement,
      String acceptanceCriteria,
      String deliveredBy,
      String verifiedBy) {}

  public static final List<Row> ROWS =
      List.of(
          new Row(
              "FR-1",
              "Create short link from long URL",
              "201 with code+shortUrl; invalid URL 400; code is Base62, collision-retried",
              "impl-api",
              "UrlShortenerApiTest, UrlValidatorTest"),
          new Row(
              "FR-2",
              "Custom alias",
              "Alias honored; duplicate alias 409; reserved/invalid alias 400",
              "impl-api",
              "UrlShortenerApiTest"),
          new Row(
              "FR-3",
              "Redirect resolves to original URL",
              "302 with Location; unknown code 404; click recorded exactly once",
              "impl-api",
              "UrlShortenerApiTest"),
          new Row(
              "FR-4",
              "Link expiry",
              "Expired link 410; unexpired link unaffected",
              "impl-persistence",
              "UrlShortenerApiTest"),
          new Row(
              "FR-5",
              "Click analytics",
              "Stats return total, per-day counts, top referrers; counts match recorded clicks",
              "impl-analytics",
              "UrlShortenerApiTest"),
          new Row(
              "FR-6",
              "Abuse protection",
              "Per-IP token bucket; excess creates 429; other IPs unaffected",
              "impl-api",
              "RateLimiterTest, RateLimitApiTest"),
          new Row(
              "FR-7",
              "SSRF safety",
              "http/https only; private/loopback/link-local/metadata IPs blocked 400",
              "security",
              "UrlValidatorTest (12-case matrix)"),
          new Row(
              "OR-1",
              "Dependency-graph orchestration",
              "Parallel fan-out, join barrier, conditional remediation; cycles rejected pre-run",
              "orchestrator",
              "GraphValidatorTest, OrchestrationEngineTest"),
          new Row(
              "OR-2",
              "Human gates with controlled autonomy",
              "Run pauses at REQUIREMENTS/DESIGN/RELEASE; wrong-gate approval 409; "
                  + "unresolved clarifying questions block approval; approvals fingerprint-bound",
              "orchestrator",
              "OrchestrationEngineTest, PolicyEngineTest"),
          new Row(
              "OR-3",
              "Failure handling",
              "Bounded retries+backoff, rollback, fallback, safe-stop halt, human resume, MTTR",
              "orchestrator",
              "OrchestrationEngineTest"),
          new Row(
              "OR-4",
              "Audit & metrics",
              "Append-only audit with lineage hashes; success/retry/rollback/MTTR/latency metrics",
              "orchestrator",
              "OrchestrationEngineTest, OrchestrationApiTest"));

  /** Measurable targets the design is held to (prototype vs production). */
  public static final List<String> NFR_TARGETS =
      List.of(
          "Redirect latency: p95 < 50ms, p99 < 150ms (single instance, warm)",
          "Create latency: p95 < 100ms including validation + persistence",
          "Throughput target: 1,000 redirects/sec per instance; 100 creates/sec "
              + "(rate limit 30/min/IP is an abuse control, not a capacity limit)",
          "Capacity: 7-char Base62 = 62^7 ~= 3.5 trillion codes; at 1M links/day "
              + "the code space lasts >9,000 years; collision probability at 100M links "
              + "is negligible with retry-on-conflict",
          "Storage: ~200 bytes/link + ~100 bytes/click; 100M links ~= 20GB + indexes",
          "Availability target: 99.9% for redirect path (stateless service, "
              + "PostgreSQL + read replicas in production)",
          "Orchestration: gate decision to next-node start < 1s; audit write is "
              + "append-only and never blocks node completion evidence",
          "Recovery: halted run resumes without re-executing passed nodes; "
              + "MTTR measured from halt to resume");

  public static String markdown() {
    StringBuilder sb =
        new StringBuilder("\n## Requirements traceability matrix\n\n")
            .append("| ID | Requirement | Acceptance criteria | Delivered by | Verified by |\n")
            .append("|---|---|---|---|---|\n");
    ROWS.forEach(
        r ->
            sb.append("| ")
                .append(r.id())
                .append(" | ")
                .append(r.requirement())
                .append(" | ")
                .append(r.acceptanceCriteria())
                .append(" | ")
                .append(r.deliveredBy())
                .append(" | ")
                .append(r.verifiedBy())
                .append(" |\n"));
    sb.append("\n## Capacity & latency targets\n\n");
    NFR_TARGETS.forEach(t -> sb.append("- ").append(t).append("\n"));
    return sb.toString();
  }
}

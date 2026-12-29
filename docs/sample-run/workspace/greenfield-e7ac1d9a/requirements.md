# Requirements

Input: Build a URL shortener with click analytics and link expiry

## Clarifying questions (must be answered or assumed at the gate)
- Which analytics: total clicks, per-day, referrer, geography? Retention period?

## Normalized problem
Deliver: Build a URL shortener with click analytics and link expiry

## Requirements traceability matrix

| ID | Requirement | Acceptance criteria | Delivered by | Verified by |
|---|---|---|---|---|
| FR-1 | Create short link from long URL | 201 with code+shortUrl; invalid URL 400; code is Base62, collision-retried | impl-api | UrlShortenerApiTest, UrlValidatorTest |
| FR-2 | Custom alias | Alias honored; duplicate alias 409; reserved/invalid alias 400 | impl-api | UrlShortenerApiTest |
| FR-3 | Redirect resolves to original URL | 302 with Location; unknown code 404; click recorded exactly once | impl-api | UrlShortenerApiTest |
| FR-4 | Link expiry | Expired link 410; unexpired link unaffected | impl-persistence | UrlShortenerApiTest |
| FR-5 | Click analytics | Stats return total, per-day counts, top referrers; counts match recorded clicks | impl-analytics | UrlShortenerApiTest |
| FR-6 | Abuse protection | Per-IP token bucket; excess creates 429; other IPs unaffected | impl-api | RateLimiterTest, RateLimitApiTest |
| FR-7 | SSRF safety | http/https only; private/loopback/link-local/metadata IPs blocked 400 | security | UrlValidatorTest (12-case matrix) |
| OR-1 | Dependency-graph orchestration | Parallel fan-out, join barrier, conditional remediation; cycles rejected pre-run | orchestrator | GraphValidatorTest, OrchestrationEngineTest |
| OR-2 | Human gates with controlled autonomy | Run pauses at REQUIREMENTS/DESIGN/RELEASE; wrong-gate approval 409; unresolved clarifying questions block approval; approvals fingerprint-bound | orchestrator | OrchestrationEngineTest, PolicyEngineTest |
| OR-3 | Failure handling | Bounded retries+backoff, rollback, fallback, safe-stop halt, human resume, MTTR | orchestrator | OrchestrationEngineTest |
| OR-4 | Audit & metrics | Append-only audit with lineage hashes; success/retry/rollback/MTTR/latency metrics | orchestrator | OrchestrationEngineTest, OrchestrationApiTest |
| FR-8 | Requirement-named link expiry policy | Expiry enforced at redirect (410); policy recorded as assumption | impl-expiry | GraphFactoryTest, UrlShortenerApiTest |
| FR-9 | Requirement-named click analytics detail | Total, per-day and referrer breakdown match recorded clicks | impl-analytics | UrlShortenerApiTest |

## Capacity & latency targets

- Redirect latency: p95 < 50ms, p99 < 150ms (single instance, warm)
- Create latency: p95 < 100ms including validation + persistence
- Throughput target: 1,000 redirects/sec per instance; 100 creates/sec (rate limit 30/min/IP is an abuse control, not a capacity limit)
- Capacity: 7-char Base62 = 62^7 ~= 3.5 trillion codes; at 1M links/day the code space lasts >9,000 years; collision probability at 100M links is negligible with retry-on-conflict
- Storage: ~200 bytes/link + ~100 bytes/click; 100M links ~= 20GB + indexes
- Availability target: 99.9% for redirect path (stateless service, PostgreSQL + read replicas in production)
- Orchestration: gate decision to next-node start < 1s; audit write is append-only and never blocks node completion evidence
- Recovery: halted run resumes without re-executing passed nodes; MTTR measured from halt to resume

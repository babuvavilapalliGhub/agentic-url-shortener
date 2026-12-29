# Requirements, Acceptance Criteria & Targets

The machine-readable source of truth is
`RequirementsMatrix.java`; the requirements agent embeds this matrix in
every run's requirements artifact, and the REQUIREMENTS gate cannot be
approved while clarifying questions are unresolved.

## Functional requirements (summary)
| ID | Requirement | Acceptance criteria |
|---|---|---|
| FR-1 | Create short link | 201 code+shortUrl; invalid 400; Base62 collision-retry |
| FR-2 | Custom alias | Honored; duplicate 409; invalid/reserved 400 |
| FR-3 | Redirect | 302 + Location; unknown 404; click recorded once |
| FR-4 | Expiry | Expired 410 |
| FR-5 | Analytics | Total, per-day, top referrers; counts exact |
| FR-6 | Abuse protection | Per-IP token bucket; excess 429 |
| FR-7 | SSRF safety | http/https only; private/metadata IPs blocked |
| OR-1..4 | Orchestration, gates, failure handling, audit/metrics | See RequirementsMatrix |

## Capacity & latency targets
- Redirect p95 < 50ms, p99 < 150ms; create p95 < 100ms
- 1,000 redirects/sec and 100 creates/sec per instance (target)
- Code space 62^7 ≈ 3.5 trillion; >9,000 years at 1M links/day
- ~200 bytes/link, ~100 bytes/click; 100M links ≈ 20GB + indexes
- 99.9% redirect availability target (production topology in ARCHITECTURE.md)
- Gate decision → next node < 1s; resume never re-executes passed nodes

## Ambiguity policy
Vague quality words (faster, secure, scalable, analytics, very short
requirements) generate clarifying questions. The REQUIREMENTS gate
rejects approval (`409 UNRESOLVED_QUESTIONS`) until each question has a
recorded answer or explicit assumption. Assumptions are stored on the
run and written to the audit trail.

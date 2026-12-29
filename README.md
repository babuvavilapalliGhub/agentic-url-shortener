# Agentic Software Engineering System — URL Shortener

A working prototype that transforms a requirement into a reviewable engineering
outcome using an agentic execution model. It contains two cooperating parts in
one Spring Boot deployable:

1. **The product** — a URL shortener service with core APIs, click analytics,
   expiry, and reliability features (SSRF guard, rate limiting, structured errors).
2. **The agentic orchestration layer** — a governed SDLC workflow engine that
   decomposes a requirement into an explicit dependency graph, executes
   specialist agents in parallel where safe, pauses at human approval gates,
   enforces policy guardrails, and records an audit-grade trail with
   reliability metrics.

The guiding principle: **agents execute under defined autonomy boundaries;
humans own oversight, approvals, and final quality.**

> AI assistance was used during development, as the assignment permits; every
> design decision, gate, and line of the final submission was reviewed and is
> owned by me.

## Quick start

Requirements: JDK 21 (Maven wrapper included; or Maven 3.9+).

```bash
./mvnw test              # full unit + integration suite (96 tests)
./mvnw spring-boot:run   # starts on http://localhost:8080
```

On Windows use `mvnw.cmd` instead of `./mvnw`.

No database setup is needed: the prototype uses embedded H2. The production
path (PostgreSQL, Redis-backed rate limiting) is described in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Try the shortener

```bash
# Create a short link
curl -X POST localhost:8080/api/urls -H 'Content-Type: application/json' \
  -d '{"longUrl":"https://example.com"}'
# -> 201 {"code":"aB3x9Kq","shortUrl":"http://localhost:8080/aB3x9Kq",...}

# Custom alias + expiry
curl -X POST localhost:8080/api/urls -H 'Content-Type: application/json' \
  -d '{"longUrl":"https://example.com/report","customAlias":"q4-report","expiresAt":"2027-01-31T00:00:00Z"}'

# Redirect (302) and record a click
curl -i localhost:8080/q4-report

# Analytics
curl localhost:8080/api/urls/q4-report/stats
```

## Try the orchestration layer

```bash
# Start a greenfield run — it pauses at the requirements gate
curl -X POST localhost:8080/api/orchestration/runs -H 'Content-Type: application/json' \
  -d '{"scenario":"GREENFIELD","requirement":"Build a URL shortener with analytics"}'

# Approve each human gate (REQUIREMENTS, then DESIGN, then RELEASE)
curl -X POST localhost:8080/api/orchestration/runs/<runId>/gates/REQUIREMENTS \
  -H 'Content-Type: application/json' \
  -d '{"approver":"babu","approved":true,"reason":"Scope confirmed"}'

# Inspect graph state, audit trail, and reliability metrics
curl localhost:8080/api/orchestration/runs/<runId>
curl localhost:8080/api/orchestration/runs/<runId>/audit
curl localhost:8080/api/orchestration/runs/<runId>/metrics
```

Scenarios: `GREENFIELD`, `BROWNFIELD` (impact analysis first), `AMBIGUOUS`
(clarification questions + recorded assumptions before design). See
[docs/SCENARIOS.md](docs/SCENARIOS.md) for the walkthrough of each.

## Architecture at a glance

```mermaid
flowchart TD
    REQ[Requirement] --> RA[requirements-analyst]
    RA --> G1{{Human gate: requirements}}
    G1 --> ARCH[architect]
    ARCH --> G2{{Human gate: design}}
    G2 --> API[impl-api]
    G2 --> DB[impl-persistence]
    G2 --> AN[impl-analytics]
    API --> TEST[test suite - join barrier]
    DB --> TEST
    AN --> TEST
    TEST --> SEC[security review]
    SEC -->|errorCount > 0| REM[remediation]
    TEST --> DOC[documentation]
    SEC --> G3{{Human gate: release}}
    DOC --> G3
    G3 --> REL[release readiness]
```

Execution is **not** linear chaining. The engine recomputes the ready set
from the graph on every tick: independent branches run in parallel, the test
node is a join barrier, the remediation branch stays dormant unless the
security review reports errors, and a node can only pass its exit gate with
machine evidence (an artifact on disk / a check result) — never on an
agent's word alone.

## API reference

### Shortener

| Method | Path | Description |
|---|---|---|
| POST | `/api/urls` | Create short URL. Body: `longUrl`, optional `customAlias`, optional `expiresAt`. 201 / 400 / 409 / 429 |
| GET | `/{code}` | 302 redirect, records click. 404 unknown, 410 expired |
| GET | `/api/urls/{code}/stats` | Total clicks, clicks by day, top referrers |
| GET | `/api/health` | Liveness |

Errors use one structured shape: `{"timestamp","status","code","message"}`.

### Orchestration

| Method | Path | Description |
|---|---|---|
| POST | `/api/orchestration/runs` | Start a run (`scenario`, `requirement`) |
| GET | `/api/orchestration/runs/{id}` | Graph state, approvals, assumptions, questions |
| POST | `/api/orchestration/runs/{id}/gates/{gate}` | Approve/reject a human gate |
| POST | `/api/orchestration/runs/{id}/halt` / `/resume` | Safe-stop and human resume |
| POST | `/api/orchestration/runs/{id}/nodes/{nodeId}/changed?newHash=` | Simulate upstream change → stale re-plan |
| GET | `/api/orchestration/runs/{id}/metrics` | Success rate, retries, rollbacks, MTTR, latency |
| GET | `/api/orchestration/runs/{id}/audit` | Append-only audit trail (also JSONL on disk) |
| GET | `/api/orchestration/runs/{id}/graph` | Execution levels, critical path, parallelism |
| GET | `/api/orchestration/runs/{id}/summary` | Executive summary: status, gates, metrics |
| GET | `/api/orchestration/runs/{id}/timeline` | Ordered run timeline (audit replay) |
| GET | `/api/orchestration/metrics` | Aggregate reliability across runs |
| GET | `/actuator/health` | Health/info/metrics (Actuator) |

## Testing approach

`mvn test` runs the full suite — **96 tests, all passing** (JUnit 5, Spring Boot Test, MockMvc):

- **Shortener:** URL/SSRF validation matrix, rate-limiter unit tests, and
  end-to-end API tests (create, redirect + click recording, stats, alias
  conflict 409, expiry 410, private-IP blocking, rate limit 429).
- **Orchestration:** gate blocking and rejection, parallel branches feeding
  the join barrier, conditional remediation skip, bounded retries → rollback
  → halt → resume (MTTR), exit-gate evidence enforcement, stale re-planning,
  policy denials (destructive commands, release-before-gate, out-of-scope
  writes), metrics and audit lineage.

## Documents

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — components, orchestration
  model, control flow, key decisions and alternatives
- [docs/SCENARIOS.md](docs/SCENARIOS.md) — greenfield, brownfield, ambiguous
- [docs/FINAL-SUMMARY.md, docs/RUNBOOK.md](docs/FINAL-SUMMARY.md, docs/RUNBOOK.md) — plan, rationale,
  risks/trade-offs, assumptions, limitations
- [docs/sample-run-log.txt](docs/sample-run-log.txt) — a real captured run
- [docs/REQUIREMENTS.md](docs/REQUIREMENTS.md) — traceability matrix,
  acceptance criteria, capacity/latency targets, ambiguity policy
- [docs/GOVERNANCE.md](docs/GOVERNANCE.md) — gates, policy, evidence, audit
- [docs/WORK-BREAKDOWN.md](docs/WORK-BREAKDOWN.md) — decomposition & commit strategy
- [docs/DEMO.md](docs/DEMO.md) — 5-minute demo script
- [docs/adr/](docs/adr/) — architecture decision records

## Prototype boundary (what is real vs simulated)

Real and enforced in code: dependency graph with parallel fan-out and
join barriers, conditional remediation, gate identity/role/fingerprint
checks, unresolved-question blocking, policy denials, evidence exit
gates, bounded retries, rollback deleting partial artifacts, degraded
fallback artifacts, safe-stop halt/resume, append-only audit, metrics,
graph validation/critical path, SSRF/rate-limit/alias/expiry/analytics.

Simulated, with the production path documented: specialist workers are
deterministic (LLM-ready contract, ADR-003); brownfield impact analysis
is a structured template over the known modules rather than a live
codebase scan; run state is in-memory (audit JSONL persists; production
would persist run state in PostgreSQL); approver tokens are demo config
(production: SSO/OIDC); tester/security workers verify artifacts and
report structured results rather than shelling out to CI scanners.

Gate approvals require an `X-Approver-Token` header (demo tokens in
`application.properties`: product-owner/architect/release-manager) and
the `expectedFingerprint` from `GET /runs/{id}` (`waitingFingerprint`).

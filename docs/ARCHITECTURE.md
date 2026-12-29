# Architecture Overview

## Components

```
┌──────────────────────────────────────────────────────────────┐
│ Spring Boot application (Java 21)                            │
│                                                              │
│  shortener/                orchestration/                    │
│  ├─ UrlController          ├─ GraphFactory (scenario graphs)│
│  ├─ UrlShortenerService    ├─ OrchestrationEngine            │
│  ├─ UrlValidator (SSRF)    ├─ PolicyEngine (guardrails)      │
│  ├─ RateLimiter            ├─ AgentWorkers (specialists)     │
│  └─ JPA entities/repos     ├─ AuditLog (JSONL + query API)   │
│         │                  └─ OrchestrationController        │
│         ▼                                                    │
│  H2 (prototype) ──► PostgreSQL (production path)             │
└──────────────────────────────────────────────────────────────┘
```

The two packages are deliberately independent: the shortener is the product
being delivered; the orchestration layer is the system that governs how such
a product gets built. Either could be extracted into its own service without
touching the other.

## Orchestration model

### Why a graph, not a checklist

A linear pipeline cannot express "these three implementation branches are
independent," "tests wait for all of them," or "remediation only happens if
security finds errors." The run is therefore an explicit dependency graph
(`Model.NodeDef`), and the engine re-evaluates readiness on every tick:

- **Entry gate:** dependencies satisfied (join policy `ALL` or `ANY`), edge
  condition true (e.g. `security.errorCount>0`), and — for gated nodes —
  human approval recorded.
- **Parallel execution:** all ready nodes in a tick run concurrently on a
  bounded executor. Parallelism is safe because each node declares a write
  scope, and the policy engine denies writes outside it.
- **Join barrier:** the test node depends on all implementation branches.
- **Exit gate:** a node passes only with machine evidence — an artifact that
  exists on disk plus a check result (for example the tester verifies
  upstream artifacts; the security node reports an error count). An agent
  claiming success is not sufficient.
- **Conditional branches:** if an edge condition is false, the node is
  `SKIPPED` with the reason in the audit log, not silently dropped.

### Controlled autonomy

Three human gates bound what agents may do unattended:

| Gate | Human approves | Unlocks |
|---|---|---|
| REQUIREMENTS | Normalized problem, clarifying answers/assumptions | Design |
| DESIGN | Architecture, API/schema contracts | Implementation |
| RELEASE | Test evidence, security findings, rollback plan | Release readiness |

Routine work between gates runs autonomously; high-impact transitions do
not. A rejected gate halts the run into a safe-stop.

### Failure handling

- **Bounded retries** (configurable, default 3) with linear backoff.
- **Rollback hook** runs after each failed attempt (partial writes in the
  node's scope are reverted; recorded in the audit log).
- **Fallback node** support: a node may declare a fallback that engages
  instead of halting.
- **Safe-stop:** when retries are exhausted the run halts and no further
  mutation is attempted until a human resumes it. Halt-to-resume duration
  feeds the MTTR metric.

### Policy guardrails (deterministic, not judgment)

`PolicyEngine` is checked before every node execution and denies:

- destructive actions (`rm -rf`, `DROP TABLE`, force-push, …),
- release actions (deploy/publish/merge) before the RELEASE gate,
- writes outside the node's declared scope.

Whether a design is *good* is a reviewer judgment; whether an agent may run
`rm -rf` is not. Keeping those separate is what makes the guardrails
auditable.

### Observability and lineage

Every transition, approval, retry, rollback, and policy decision is appended
to an audit log (in-memory query API + JSONL file per run) with timestamp,
actor, and reason. Each node records its upstream node ids, an inputs hash
(hash of upstream output hashes + requirement), its own output hash, and its
evidence — so any outcome can be traced back to the exact inputs and
approvals that produced it.

**Reliability metrics** per run: success rate, retry count/frequency,
rollback count, halt-to-resume time (includes human wait; exposed as haltToResumeMillis, mttrMillis is a deprecated alias), and end-to-end latency, exposed at
`GET /api/orchestration/runs/{id}/metrics`.

### Dynamic re-planning

If an upstream node's output changes (hash differs), downstream nodes that
already passed are marked `STALE` and re-queued, because their evidence was
produced against the old input. Unchanged hashes are a no-op. This is the
difference between a workflow that merely records history and one that keeps
its guarantees when inputs move.

## Shortener design decisions

- **Base62 codes (7 chars, ~3.5 trillion combinations)** with bounded
  collision retry, instead of sequential ids (guessable, leaks volume) or
  hashing the URL (same URL → same code breaks per-campaign analytics).
- **SSRF guard at creation:** only http/https, and private/loopback/
  link-local hosts (including cloud metadata `169.254.169.254`) are
  rejected. A shortener must not become a laundering hop into internal
  infrastructure.
- **Rate limiting** on create (per-IP token bucket, configurable). In-memory
  for the prototype; Redis or the API gateway in a clustered deployment.
- **Click events as rows**, aggregated by day/referrer for stats. Simple and
  correct at prototype scale; at high redirect volume this becomes async
  batched writes or a stream (Kafka) into an analytics store, because the
  redirect path should never block on analytics.
- **H2 via JPA** so the prototype runs anywhere with zero setup. The schema
  is plain relational (two tables, unique index on code, index on click
  code); moving to PostgreSQL is a datasource change, not a redesign.
- **Structured errors** with stable machine codes (`ALIAS_TAKEN`, `EXPIRED`,
  `BLOCKED_URL`, `RATE_LIMITED`, …) so clients can react programmatically.

## Alternatives considered

- **Linear task chaining** — rejected: cannot express parallelism, joins, or
  conditional branches; it is exactly what the assignment warns against.
- **External workflow engine (Temporal/Camunda)** — powerful, but it would
  hide the orchestration reasoning this prototype exists to demonstrate, and
  adds operational weight. The engine here is ~300 lines and fully testable.
- **Microservices for the shortener** — rejected for a prototype: one
  deployable with clean package boundaries keeps review simple; the seams
  (API / service / persistence, product vs orchestration) are where services
  would split later.
- **LLM-backed agents** — the worker contract (`execute → artifact +
  evidence`) is designed for it, but deterministic simulated workers keep
  the prototype reproducible and the tests meaningful. This is stated
  honestly rather than disguised.

# Final Engineering Summary

## Plan and rationale

I treated this as two deliverables with one story: a real product (URL
shortener) and the governed agentic system that delivers it. The assignment's
critical differentiator is workflow orchestration, so that is where I put
the engineering depth: an explicit dependency graph with entry/exit gates,
parallel branches with a join barrier, a conditional remediation branch,
human approval checkpoints, bounded retries with rollback and safe-stop,
deterministic policy guardrails, audit-grade lineage, reliability metrics,
and dynamic re-planning when upstream outputs change.

The product itself is intentionally production-shaped rather than minimal:
SSRF protection, rate limiting, custom aliases with conflict handling,
expiry with correct HTTP semantics (410), click analytics, structured
errors, and a full test suite. A shortener that only shortens would not
demonstrate engineering judgment; the reliability and security features are
where judgment shows.

## Artifacts

- Runnable Spring Boot 3 / Java 21 application (`mvn spring-boot:run`)
- Shortener APIs: create, redirect, stats, health
- Orchestration APIs: start run, inspect graph, decide gates, halt/resume,
  upstream-change re-plan, metrics, audit
- Three scenario graphs: greenfield, brownfield, ambiguous
- Per-run artifacts and `audit.jsonl` written to the run workspace
- Test suite: unit + integration (JUnit 5, MockMvc) — see README
- Docs: architecture, scenarios, this summary, captured sample run log

## Risks, trade-offs, validation

| Decision | Trade-off | Mitigation / validation |
|---|---|---|
| Simulated deterministic agents | Not real LLM reasoning | Honest labeling; worker contract is LLM-ready; orchestration guarantees are real and tested |
| H2 embedded DB | Not production-grade | Plain JPA schema; PostgreSQL is a config change |
| In-memory rate limiter + run store | Single-instance only | Documented Redis/DB path; interfaces isolate the change |
| Click row per redirect | Write amplification on hot links | Identified in brownfield impact analysis; async/stream path documented |
| Synchronous gate pauses | Run waits for humans | That is the point: high-impact actions need approval; metrics track latency |
| Base62 random codes | Collision possible in theory | Unique constraint + bounded retry; 62^7 space |

Validation: the test suite covers the shortener contract end-to-end and the
orchestration guarantees individually (gate blocking, join barrier,
conditional skip, retry→rollback→halt→resume, exit-gate evidence, stale
re-planning, policy denials, metrics, audit lineage). A captured sample run
(`sample-run-log.txt`) shows a real end-to-end execution.

## Assumptions

- Single-instance prototype; no authentication/authorization in scope
  (creation is rate-limited and SSRF-guarded instead).
- Analytics = total clicks, clicks by day (UTC), top referrers; no
  geolocation or user tracking, deliberately, for privacy.
- "Faster/secure" style requirements must be clarified or assumed explicitly
  at the requirements gate — the system will not invent targets.
- Human approvers are trusted actors identified by name in the audit log;
  integrating real IAM is future work.

## Limitations

- Agents are simulated workers producing real artifacts and evidence; they
  do not call an LLM. Swapping in LLM-backed agents changes the worker
  implementation, not the engine contract.
- Run state is in-memory (audit log is persisted as JSONL); a restart loses
  in-flight runs. A production version would persist run state.
- No distributed execution: parallelism is a bounded thread pool in one JVM.
- Shortener has no user accounts, link management UI, or custom domains.

## What I would do next with more time

1. Persist run state and support resuming runs across restarts.
2. Plug an LLM-backed worker behind the existing contract, with the same
   exit-gate evidence requirement.
3. PostgreSQL + Redis rate limiting; async click pipeline (Kafka) so the
   redirect path never blocks on analytics.
4. Authentication for link creation and per-user analytics; abuse detection
   beyond rate limiting (domain reputation, malware scanning).
5. A small dashboard for run graphs, gate approvals, and metrics — the APIs
   already expose everything it would need.

# Three Scenarios

Each scenario is a runnable graph (`POST /api/orchestration/runs` with the
scenario name). Below is the decomposition, orchestration, and validation
for each.

## 1. Greenfield — "Build a URL shortener with analytics"

**Decomposition**

```
requirements → [GATE] → design → [GATE] → ┬ impl-api ───────┐
                                           ├ impl-persistence ┼→ tests → security ─(errors>0)→ remediation
                                           └ impl-analytics ─┘    │          │
                                                                  ├→ docs ───┴→ [GATE] → release
```

**Orchestration.** The requirements analyst normalizes the ask and checks
for ambiguity; a human approves scope at the requirements gate. The
architect produces the design and contracts; a human approves at the design
gate. Only then do the three implementation branches fan out in parallel —
each confined to its write scope by the policy engine. The test node is a
join barrier over all three. Security review runs after tests; remediation
is a conditional branch that stays dormant on a clean scan (and is recorded
as `SKIPPED`, not silently absent). Documentation proceeds in parallel with
security. Release readiness requires the release gate.

**Validation.** Exit gates demand evidence: artifacts on disk, the tester
verifying upstream artifacts exist, the security node reporting an error
count. The delivered product is validated by the JUnit/MockMvc suite
(create/redirect/stats/expiry/alias/SSRF/rate-limit) and by the captured
sample run in `sample-run-log.txt`.

## 2. Brownfield — "Add click analytics and link expiry to the existing shortener"

**Decomposition.** Same delivery graph, but it starts with an
**impact-analysis** node before requirements:

- *Impacted modules:* `UrlController` (stats surface), `UrlShortenerService`
  (expiry check on the resolve path), `UrlMapping`/`ClickEvent` schema
  (`expires_at`, click table).
- *Impacted APIs:* `POST /api/urls` gains optional `expiresAt`
  (backward compatible), `GET /{code}` gains `410 Gone` for expired links
  (existing `302` contract unchanged), `GET /api/urls/{code}/stats` is new.
- *Data flows:* the redirect path now writes a click event; analytics reads
  aggregate by day/referrer. Identified risk: write amplification on hot
  links → mitigation is async/batched writes at scale.

**Orchestration.** Impact analysis runs first and feeds the requirements
gate, so the human approves the change with blast radius visible — not after
code is written. Implementation splits into expiry and analytics branches
running in parallel, joining at regression + new tests.

**Validation.** Regression tests prove the existing contract is unchanged
(302 redirects, 404s), new tests prove 410 expiry and stats aggregation.
Backward compatibility is a test, not a hope.

## 3. Ambiguous — "Make it faster and more secure"

**Decomposition.** A clarification node runs first. The requirements analyst
detects vague quality words without measurable targets and generates
clarifying questions, for example:

- What latency/throughput target defines "faster" (e.g. p95 redirect
  < 50 ms at what request rate)?
- Which threats are in scope: SSRF, abuse/rate-limiting, authentication,
  data retention?

**Orchestration.** The requirements gate blocks design until a human either
answers the questions or records explicit assumptions (the API accepts
assumptions with the gate decision, and they become part of the run's
decision lineage). The system refuses to silently invent targets — that is
the controlled-autonomy boundary working as intended. Once assumptions are
recorded, the standard delivery graph proceeds.

**Validation.** The assumptions are testable statements (a latency target, a
threat list), so the test and security nodes validate against them, and the
audit log shows exactly which assumptions the outcome rests on. If an
assumption later changes, upstream-change re-planning marks affected nodes
stale instead of leaving stale evidence in place.

# Work Breakdown & Delivery Record

How the work was decomposed (mirrors the orchestration graph itself):

| # | Work package | Depends on | Gate / evidence |
|---|---|---|---|
| 1 | Requirement analysis, ambiguity questions, requirements matrix + NFR targets | — | REQUIREMENTS gate; questions resolved or assumed |
| 2 | Brownfield impact analysis (modules/APIs/data flows) | 1 | Impact artifact |
| 3 | Architecture & ADRs (graph model, evidence gates, worker contract) | 1,2 | DESIGN gate |
| 4 | Shortener API (create/redirect/stats, errors, rate limiting) | 3 | Parallel branch A |
| 5 | Persistence (JPA model, expiry, click events) | 3 | Parallel branch B |
| 6 | Analytics aggregation | 3 | Parallel branch C |
| 7 | Test suite (unit + integration + API) | 4,5,6 | Join barrier; suite green |
| 8 | Security review (SSRF, alias, policy guardrails) | 7 | errorCount drives conditional remediation |
| 9 | Remediation (only if security errors > 0) | 8 | Conditional branch |
| 10 | Documentation (README, architecture, scenarios, demo) | 7 | Docs artifact |
| 11 | Release readiness | 8,10 | RELEASE gate; fingerprint-bound approval |

## Commit strategy
Work is committed in reviewable increments, one work package per
commit (Conventional Commits): `feat(shortener): ...`,
`feat(orchestration): ...`, `fix(governance): gate identity check`,
`test: regression coverage`, `docs: requirements matrix`.
Commits are grouped by work package so reviewers can follow the
decomposition; gate fixes include
their regression tests in the same commit so the defect and its proof
travel together.

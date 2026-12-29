# Operations runbook
## Start
`mvn spring-boot:run` (Java 21). Health: `GET /actuator/health`. Metrics: `GET /actuator/metrics`, `GET /api/orchestration/metrics`.
## Demo flow
See `docs/DEMO.md` (5 minutes). Gate approvals need `X-Approver-Token` (demo tokens in `application.properties`) and `expectedFingerprint` from the run view.
## Common failures
- 401 on gate/halt/resume/amend: missing/invalid token. 403: wrong role for that gate. 409 GATE_MISMATCH: approving a gate the run is not waiting on. 409 fingerprint: evidence changed since review — re-read the run, re-review, approve with the new fingerprint. 409 UNRESOLVED_QUESTIONS: answer each `Q<n>:` assumption first.
- Run stuck WAITING_APPROVAL: that is by design; approve/reject the waiting gate or halt.
- Run HALTED after restart: it was RUNNING when the process stopped; review audit, then resume.
## State & recovery
Run snapshots and audit JSONL live under `orchestration-runs/<runId>/`. Back up that directory to preserve history. Deleting it resets orchestration state (shortener data is in the database).
## Production checklist
Replace demo tokens with SSO/OIDC; move state/audit to a database + append-only store; PostgreSQL instead of H2; set `LLM_API_KEY` for LLM agent review; put rate limiting at the edge as well as in-app.

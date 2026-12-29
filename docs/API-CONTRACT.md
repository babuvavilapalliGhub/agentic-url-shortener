# API contract
Base: http://localhost:8080. Errors: `{code, message}` with 400 validation, 401 missing token, 403 wrong role, 404 unknown code/run, 409 conflict/gate/fingerprint, 410 expired link, 429 rate limited.
## Shortener
- `POST /api/urls` {longUrl, customAlias?, expiresAt?} -> 201 {code, shortUrl, longUrl, createdAt, expiresAt}
- `GET /{code}` -> 302 redirect (click recorded); 404 unknown; 410 expired
- `GET /api/urls/{code}/stats` -> {code, totalClicks, clicksByDay, topReferrers}
- `GET /api/health` -> {status}
## Orchestration
- `POST /api/orchestration/runs` {scenario: GREENFIELD|BROWNFIELD|AMBIGUOUS, requirement} -> run view (status, nodes, waitingGate, waitingFingerprint, clarifyingQuestions)
- `GET /api/orchestration/runs/{id}` run view; `/graph` levels+critical path; `/summary`; `/timeline` audit events; `/metrics`
- `POST /runs/{id}/gates/{REQUIREMENTS|DESIGN|RELEASE}` header X-Approver-Token, body {approved, reason, assumptions:["Q1: ..."], expectedFingerprint}
- `POST /runs/{id}/halt|resume|amend` token required; amend is product-owner/admin only
- `GET /api/orchestration/metrics` aggregate success/retry/rollback/halt-to-resume

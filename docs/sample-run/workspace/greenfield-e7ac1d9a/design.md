# Architecture

Requirement: Build a URL shortener with click analytics and link expiry

Components: REST API -> service layer -> JPA persistence (H2 prototype, PostgreSQL in production). Base62 codes with collision retry; SSRF validation and per-IP rate limiting on create; click events recorded on redirect for analytics. Orchestration layer governs delivery: dependency graph, human gates, policy checks, audit log, metrics.

## Upstream context consumed
- requirements evidence=artifact-exists:requirements.md outputHash=1e4a75c9bd54de13669e8157677b67382e1eb031b08ea298da0460ac00a21bcc
  excerpt: # Requirements  Input: Build a URL shortener with click analytics and link expiry  ## Clarifying questions (must be answered or assumed at the gate) - Which ana
- Recorded assumptions: [Q1: documented assumption for sample run]

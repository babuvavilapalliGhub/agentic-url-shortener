# Architecture

Requirement: Build a URL shortener with analytics

Components: REST API -> service layer -> JPA persistence (H2 prototype, PostgreSQL in production). Base62 codes with collision retry; SSRF validation and per-IP rate limiting on create; click events recorded on redirect for analytics. Orchestration layer governs delivery: dependency graph, human gates, policy checks, audit log, metrics.

## Upstream context consumed
- requirements evidence=artifact-exists:requirements.md outputHash=97ecfa71c3943645f6ed36803c104ef29b17dc9b60efed860815bb884f089475
  excerpt: # Requirements  Input: Build a URL shortener with analytics  ## Clarifying questions (must be answered or assumed at the gate) - Which analytics: total clicks, 
- Recorded assumptions: [Q1: documented assumption for sample run, Q2: documented assumption for sample run]

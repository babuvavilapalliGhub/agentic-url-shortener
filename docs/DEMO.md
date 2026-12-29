# 5-Minute Demo Script
1. `./mvnw spring-boot:run` — zero setup, H2 in-memory.
2. Shortener: create `example-home` alias, open it (302), show stats.
3. Start GREENFIELD run; show it pause at REQUIREMENTS gate.
4. Try approving RELEASE early → 409 GATE_MISMATCH (governance works).
5. Approve REQUIREMENTS, DESIGN; point out parallel implementation
   branches and remediation SKIPPED on clean security scan.
6. `GET /runs/{id}/graph` — execution levels + critical path.
7. Approve RELEASE → COMPLETED; show `/summary` and `/timeline` audit.
8. Change an upstream hash → downstream nodes stale, approvals voided,
   run re-plans and re-pauses at the gate.
9. AMBIGUOUS run: clarifying questions block the gate until assumptions
   are recorded. BROWNFIELD run: impact analysis before design.

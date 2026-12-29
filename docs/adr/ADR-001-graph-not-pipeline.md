# ADR-001: Dependency graph, not a linear pipeline
Status: Accepted
Context: SDLC stages have real dependencies but also real parallelism
(API/persistence/analytics implementation) and conditional work
(remediation only on security findings).
Decision: Model work as a DAG; recompute the ready set each tick;
join policies (ALL/ANY) and edge conditions are first-class.
Consequences: Parallel fan-out, dormant conditional branches, dynamic
re-planning on upstream change. Cost: engine complexity, mitigated by
static graph validation (cycles/unknown deps rejected before execution).

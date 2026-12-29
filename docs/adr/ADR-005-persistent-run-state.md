# ADR-005: Persistent run state via snapshots
Status: accepted
Context: In-memory run state lost approvals, assumptions and audit history on restart, and a RELEASE gate could then be approved with no earlier sign-offs.
Decision: Snapshot run state (node status/evidence/hashes, assumptions, questions, approvals, retry/rollback counts) to `workspace/<runId>/state.properties` after start, gate decisions, resume and amend; reload on startup (interrupted RUNNING becomes HALTED); audit JSONL is reloaded too.
Consequences: Restart-safe for a single instance. Multi-instance needs a database with optimistic locking and leader election (documented limitation).

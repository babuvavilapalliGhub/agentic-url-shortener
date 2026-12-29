# ADR-002: Evidence-based exit gates
Status: Accepted
Context: LLM agents can claim success without producing correct work.
Decision: A node passes only when machine evidence exists (artifact on
disk / check exit result) and is recorded with input/output hashes.
Human approvals are fingerprint-bound to that evidence.
Consequences: False-success is made harder (evidence must exist and match the fingerprint approved); it is not proof of correctness; approvals void
automatically when artifacts change. Cost: every worker must produce a
verifiable artifact, which is the point.

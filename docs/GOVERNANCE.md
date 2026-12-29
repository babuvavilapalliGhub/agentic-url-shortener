# Governance, Safety & Human Oversight

Controlled autonomy means agents may execute, but they may never
authorize. Four independent layers enforce that:

## 1. Human gates (authorization)
- Three gates: REQUIREMENTS, DESIGN, RELEASE. A gated stage produces its
  artifact, then the run pauses in WAITING_APPROVAL. Nothing downstream
  unlocks until a human decides.
- **Gate identity check:** an approval only counts for the gate the run
  is actually waiting on. Approving RELEASE early returns
  `409 GATE_MISMATCH` (regression-tested).
- **Separation of duties:** an agent role cannot approve its own gate;
  approver identity is mandatory; rejections must carry a reason.
- **Fingerprint-bound approvals:** every approval records
  `sha256(nodeId | evidence | outputHash)`. If the artifact changes
  after approval, re-planning voids the approval and the gate must be
  re-reviewed. Approving with a stale expectedFingerprint returns 409; approvals are
voided when artifacts change.

## 2. Policy engine (non-negotiable guardrails)
Checked before any node executes; denial halts the run safely:
- Destructive commands (`rm -rf`, `DROP TABLE`, force-push, ...)
- Release actions before the RELEASE gate
- Writes outside the node's declared scope
- Weakening the safety net (disable security/tests/audit, bypass gates)
- Secret/credential access, production-data access, privilege escalation
- Uncontrolled egress (arbitrary curl/wget, customer email)

## 3. Evidence-based exit gates (verification)
A node passes only with machine evidence (artifact on disk / check
result), not on the agent's say-so alone: the deterministic workers produce the artifact and the exit gate verifies it exists with its evidence string (the tester/security workers additionally scan upstream artifacts). This is evidence-of-artifact, not independent proof the work is correct — real CI/scanner reports are the production upgrade. Missing evidence fails the node,
triggers rollback, bounded retries, then safe-stop.

## 4. Audit & accountability (traceability)
Append-only JSONL audit: every start, pass, failure, retry, rollback,
policy denial, gate decision, halt and resume, with actor, timestamp,
input/output hashes. `GET /runs/{id}/timeline` replays a run end to end.

## Failure posture
Failures never mutate further: bounded retries with backoff → rollback
hook → fallback node if defined → HALTED safe-stop. Only a human
`/resume` restarts execution. Halt-to-resume time (including human wait) and gate-wait time are measured.

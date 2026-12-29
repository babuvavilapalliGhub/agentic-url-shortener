# ADR-004: Fingerprint-bound approvals
Status: accepted
Context: A human approving a gate must approve the exact evidence reviewed, not whatever the run contains later. Free-text approver names also allowed impersonation.
Decision: Approvals require a role token (identity from token, never request body), the gate's mapped role, and `expectedFingerprint` equal to the SHA-256 of current upstream evidence. Mismatch returns 409. Approvals persist across restarts; gate sequence is enforced (RELEASE needs REQUIREMENTS + DESIGN on record).
Consequences: Stale-evidence approval is rejected with 409 when the fingerprint no longer matches current evidence. Demo tokens in properties must be replaced by SSO/OIDC in production.

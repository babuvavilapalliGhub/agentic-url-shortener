# Security
- SSRF guard: http/https only; private/loopback/link-local and cloud
  metadata addresses blocked.
- Per-IP token-bucket rate limiting on link creation.
- Policy engine denies destructive/secret/production-data actions.
- Approvals require identified human approvers; agents cannot self-approve.
- Actuator exposes health/info/metrics only.
Report issues to the repository owner.

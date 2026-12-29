# ADR-003: Deterministic workers behind an LLM-ready contract
Status: Accepted
Context: The assignment evaluates orchestration and governance, and the
prototype must run anywhere with zero setup and no API keys.
Decision: Specialist agents are deterministic workers implementing the
same contract an LLM worker would (inputs, artifact, evidence, results).
The control plane (graph, gates, policy, audit, metrics) is fully real.
Consequences: Reproducible demos/tests; swapping in LLM calls changes
the worker, not the governance. Limitation stated openly in README.

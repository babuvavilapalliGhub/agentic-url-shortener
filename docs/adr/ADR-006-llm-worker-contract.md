# ADR-006: LLM workers behind the deterministic contract
Status: accepted
Context: Specialist agents were deterministic simulations, the main fidelity gap vs a real agentic system. Hard-wiring an LLM would make tests/CI non-reproducible and key-dependent.
Decision: `LlmWorkerClient` optionally calls an OpenAI-compatible endpoint when `app.llm.api-key` is set; the model's review is appended to the artifact with attribution. Evidence and exit gates still decide pass/fail. Without a key, behavior is deterministic and offline.
Consequences: Real LLM participation in production, reproducible prototype in CI. Model output is advisory, never evidence.

# Contributing
JDK 21 required. `./mvnw test` runs the full suite (91 tests) and
JaCoCo coverage. Keep workers deterministic in tests via
`AgentWorkers.override`. New policy rules need a PolicyEngineTest case;
new graph shapes need GraphValidator coverage.

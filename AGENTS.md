# AGENTS.md — a pointer for AI agents

The full InfCanvas project rules, module map, and test instructions live in `.ai/`:

1. `.ai/AGENTS.md` — rules, invariants (layer graph, board binary format), pitfalls.
2. `.ai/docs/PROJECT_MAP.md` — modules, dependencies, "where to put what".
3. `.ai/docs/TESTING.md` — test stack and commands.
4. `.ai/skills/android-module/SKILL.md` — procedures "new brush / tool / object type / format".
5. `.ai/skills/android-profiler/SKILL.md` — procedures "leak / ANR / jank / CPU / FPS profiling".

Before making code changes, read items 1–3; for brushes/tools/format — item 4; for
performance or memory investigations — item 5. Both skills are also in the agent catalog
(`android-module`, `android-profiler`), so they can be loaded by name.

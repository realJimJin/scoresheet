# Roadmap — first useful experiments

This is a research project, not a finished model product. The initial benchmark demonstrates a known, verifiable failure of snapshot-only memory.

## Good first contributions

1. **Add a third history-dependent pair.** Implemented: identical final and six-ply boundary FENs, identical tail, opposite claim outcomes. Verify with the independent python-chess generator and Scala tests. Next, extend the beyond-window property across several window sizes.
2. **Strengthen the differential oracle.** Add targeted legal-move corpus cases covering castling through attack, pinned en passant, promotions, and repetition after lost castling rights. Report the independent reference version and seed.
3. **Replay a serialized checkpoint.** Define and validate a versioned checkpoint format. Re-load it before replaying the tail, with malformed-data and round-trip tests. Current checkpoint representation is descriptive; the implementation retains immutable state in memory.
4. **Extend bounded-memory strategies.** The six-ply rolling-window baseline discards prefix repetition counts. Compare other window sizes, task-specific summaries and explicit abstentions.
5. **Build the first model adapter.** Explicitly configured and optional, with token counting and independent scoring. Compare identical question/model/budget and seeded cases against deterministic baselines. Avoid raw prompt tracing by default.
6. **Generalize the environment.** Model a small inventory workflow with reservations, revocations and retries. Establish an independent state validator, then compare memory strategies across chess and inventory.

## Design principles

- Truth before throughput: deterministic rules are the oracle, not an LLM's explanation.
- A real baseline before a grand roadmap.
- Pure state transitions, explicit errors, small data, no hidden networking.
- OpenTelemetry describes operations and outcomes; it does not replace durable application state.
- Contributors should be able to run and reproduce the work on an ordinary machine.

# Roadmap — first useful experiments

This is a research project, not a finished model product. The initial benchmark demonstrates a known, verifiable failure of snapshot-only memory.

## Good first contributions

1. **Add a third history-dependent pair.** Implemented: identical final and six-ply boundary FENs, identical tail, opposite claim outcomes. Verify with the independent python-chess generator and Scala tests. Next, extend the beyond-window property across several window sizes.
2. **Strengthen the differential oracle.** Add targeted legal-move corpus cases covering castling through attack, pinned en passant, promotions, and repetition after lost castling rights. Report the independent reference version and seed.
3. **Replay a serialized checkpoint.** Implemented: versioned deterministic encoding, structural validation, reload and replay. Next: separately test durable storage, integrity/authentication and recovery from interrupted writes.
4. **Extend bounded-memory strategies.** The six-ply rolling-window baseline discards prefix repetition counts. Compare other window sizes, task-specific summaries and explicit abstentions. The benchmark now distinguishes abstentions, incorrect answers and query failures.
5. **Build the first model adapter.** Explicitly configured and optional, with token counting and independent scoring. Compare identical question/model/budget and seeded cases against deterministic baselines. Avoid raw prompt tracing by default.
6. **Generalize the environment.** First fictional approval workflow implemented: revoked vs dismissed removal, identical stale cache and recent suffix. Implemented explicit abstention scoring with visible/hidden authority cases. Implemented a controlled 128-case padding/cache sweep across five window sizes. Next: varied expiry and retry cases, independently generated real-task corpora, and model adapters.

## Design principles

- Truth before throughput: deterministic rules are the oracle, not an LLM's explanation.
- A real baseline before a grand roadmap.
- Pure state transitions, explicit errors, small data, no hidden networking.
- OpenTelemetry describes operations and outcomes; it does not replace durable application state.
- Contributors should be able to run and reproduce the work on an ordinary machine.

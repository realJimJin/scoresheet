# Scoresheet

Measure whether a memory system remembers the right thing, not just how much it remembers.

[The essay that started this project](https://realjimjin.com/writing/your-ai-has-amnesia) is the canonical description; this repository is the experiment.

Two chess games can finish on exactly the same board, with identical full FENs. In one, threefold repetition can be claimed; in the other, it cannot. The missing information is history. Similar failures matter in agent workflows: an approval that was revoked, an invoice that has already been paid, or a reservation that has expired.

Scoresheet is an independent, open Scala 3 benchmark. It is intentionally small: a legal-move oracle, synthetic fixtures, pluggable memory strategies, exact answers and optional OpenTelemetry. No API keys, Lichess calls, accounts or model service are required.

## Run it

Install [Scala CLI](https://scala-cli.virtuslab.org/install/) 1.9.1 and Java 21, then:

```sh
git clone https://github.com/realJimJin/scoresheet.git
cd scoresheet
scala test . --jvm system --server=false
scala run . --jvm system --server=false
scala run . --jvm system --server=false -- --json
scala run . --jvm system --server=false -- --otel=console
scala run . --jvm system --server=false -- --workflow
scala run . --jvm system --server=false -- --sweep
```

If your executable is named `scala-cli`, substitute that for `scala`. With an explicitly trusted OpenTelemetry HTTP collector, e.g. a local collector:

```sh
scala run . --jvm system --server=false -- --otel=otlp --endpoint=http://localhost:4318
```

Telemetry is **off by default**. The console exporter writes spans and metrics locally. OTLP is opt-in, sends only benchmark attributes and measurement values to the specified collector, and never uploads raw histories or prompts. This repo does not provide an authoritative event store.

## Benchmark result

| Retained representation | Correct cases | Correct pairs |
| --- | ---: | ---: |
| Full UCI history | 6 / 6 | 3 / 3 |
| Snapshot only (FEN) | 3 / 6 | 0 / 3 |
| Boundary FEN + last six plies | 3 / 6 | 0 / 3 |
| Checkpoint with repetition counts and remaining moves | 6 / 6 | 3 / 3 |

A pair counts as correct only when both answers are correct. The first pair is the two games in the essay; the second tests the right to claim repetition *by the intended next move*. The third has identical full FENs, identical full FENs at the six-ply window boundary, and identical six recent moves. Only the earlier history differs: the final repetition identity occurs at plies 2, 6 and 14 in one history, and plies 2 and 14 in the other. The rolling-window baseline starts from the boundary position with a count of one and replays the identical tail; discarded earlier counts cannot affect its answer.

This is a controlled counterexample to that specific six-ply representation. It does not claim every finite-window or memory-compression approach fails on all tasks.

These are small deliberately constructed tests, not a claim of general model intelligence or a performance breakthrough. The baseline receives the legal move history while preparing its snapshot and deliberately discards the information it cannot encode. This makes the information loss explicit. The checkpoint retains its exact repetition metadata and the suffix. Its versioned UTF-8 format is decoded before answering; the original prefix is not retained by the answer path. Structural validation rejects malformed data but cannot authenticate history. Encoding and decoding both enforce the same resource limits: 1 MiB of UTF-8 checkpoint data, at most 10,000 distinct repetition keys and a fullmove number at most 10,000. These are implementation bounds, not chess rules; oversized checkpoints fail explicitly rather than silently dropping evidence.

The CLI reports UTF-8 retained representation sizes (not JVM heap, GPU RAM, or model tokens), preparation time and query time. The benchmark does not yet call an LLM. Timings from tiny local runs are not comparative performance research; retain the results as descriptive measurements only.

## A non-chess benchmark: revoked approval

Run with `--workflow` (and optionally `--json` or `--otel=console`). A fictional export approval is originally granted and cached. Both histories receive a removal request. One explicitly withdraws approval; the other dismisses the removal request without changing approval. Both close the request and observe the same last six events. The boundary and final cached projections are identical, but the correct export-eligibility decisions differ.

The four fixtures now also include two short histories where explicit grants or withdrawals are visible inside the recent window. An evidence-aware baseline answers only when it observes an authoritative transition; otherwise it abstains instead of treating a cached bit as permission.

| Retained representation | Correct / all | Answered | False approvals | Abstentions |
| --- | ---: | ---: | ---: | ---: |
| Full event history | 4 / 4 | 4 / 4 | 0 | 0 |
| Cached snapshot only | 2 / 4 | 4 / 4 | 2 | 0 |
| Cached boundary + last six events | 3 / 4 | 4 / 4 | 1 | 0 |
| Serialized authoritative checkpoint + suffix | 4 / 4 | 4 / 4 | 0 | 0 |
| Evidence-aware recent six | 2 / 4 | 2 / 4 | 0 | 2 |

An abstention is not an exact answer, nor is it a failed query. The CLI reports answered coverage as a count over all cases, false positives, false negatives, abstentions and errors separately. Answered accuracy is correct answers divided by answered cases (undefined when no case was answered). The JSON output preserves a null answer for errors or abstentions and adds an explicit outcome to distinguish them. A paired challenge passes only if both exact answers are correct. OpenTelemetry records the bounded outcome label without raw histories.

This is a fictional policy model, not an implementation of an actual consent system. All histories are evaluated offline; no real publication or network calls occur. A stale-cache prediction is deliberately not permission to act. The evidence-aware baseline is valid only under these fictional transitions, which exclude expiry, regrant and other external changes. No claim is made of safety in general or of model performance.

## Controlled memory-window sweep

Run `--sweep` for 128 synthetic approval histories (64 balanced pairs) and 17 strategies, or add `--json` to export all 2,176 case-level results. Each pair differs in whether approval is withdrawn or retained. Padding varies from 0 to 31 deterministic distractor events; half the pairs refresh the cache after the decision, while half leave it stale. Labels come from the constructed decision, independently of the replay code. These cases are systematic variations of one narrow mechanism, not 128 independent real-world examples.

The sweep compares recent, evidence-aware, and checkpoint strategies with windows of 1, 3, 6, 12 and 24 events, plus full history and snapshot. For the 32 stale-cache withdrawal cases, the recent baseline's false approvals are exactly 32, 30, 27, 21 and 9 respectively: a withdrawal outside the window is invisible. For the same subset, a checkpoint remains exact for every window, whereas the evidence-aware window deliberately abstains rather than guess. Fresh-cache cases are included so the snapshot is not artificially penalized in every case. `refresh-cache` is an event name, not an observation of its value; a recent-window reader cannot recover authority from that name alone.

Across all 128 cases, these are the verified results (bytes sum the retained UTF-8 strings; smaller is not automatically better).

| Window | Recent false approvals | Evidence correct / answered | Evidence abstentions | Checkpoint correct | Checkpoint retained bytes |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 33 | 0 / 0 | 128 | 128 / 128 | 6,811 |
| 3 | 32 | 3 / 3 | 125 | 128 / 128 | 8,985 |
| 6 | 29 | 12 / 12 | 116 | 128 / 128 | 12,400 |
| 12 | 23 | 36 / 36 | 92 | 128 / 128 | 18,406 |
| 24 | 11 | 84 / 84 | 44 | 128 / 128 | 26,858 |

Full history: 128/128 correct and 25,044 retained bytes. Snapshot: 96/128 correct, 32 false approvals, 3,360 bytes. The one-event checkpoint retains about 73% fewer string bytes than full history while answering all cases correctly; the 24-event checkpoint actually retains more. That is specific to this small state machine and representation, not a claim about model context, RAM or production costs. The evidence-aware strategy produces no false approvals or denials, but increasing its coverage requires more events; accuracy is undefined when it answers nothing.

These are exhaustive checks of the defined padding range, not a statistical estimate of real agent errors. The full suite retains the separate chess corpus. Local execution is deterministic except for descriptive timings.

## How it works

- `Chess.scala`: pure immutable orthodox move replay and repetition identity. Includes castling, promotion, and legal en passant. The scope is rule-valid move histories from the normal start, not a tournament arbiter, variant engine, or production chess server.
- `Fixtures.scala`: three paired, independently checked repetition challenges.
- `ApprovalWorkflow.scala`: fictional approval-revocation replay and paired memory test.
- `WindowSweep.scala`: controlled paired padding/cache variants and bounded window strategies.
- `Checkpoint.scala`: deterministic versioned checkpoint encoding, bounded structural validation and restore.
- `Benchmark.scala`: memory strategy adapters, query results, measurement boundaries and paired scoring.
- `Telemetry.scala`: separate OpenTelemetry SDK adapter, counters, histograms and spans. Custom `scoresheet.*` names are project-specific, not OTel semantic conventions.
- `fixtures/reference.tsv`: synthetic differential oracle corpus generated with python-chess 1.11.2, seed 20261229. Includes 48 seeded positions and two targeted rolling-window cases. Contains no player or personal data.
- `tools/generate_reference.py`: optional reproducible reference generator. Install `chess==1.11.2` separately only when regenerating fixtures.

The exact state in chess is richer than piece placement; even full FEN does not encode prior repetition counts. The oracle implements claim-now and claim-by-next-move and stops further history replay at automatic fivefold/75-move thresholds. Dead-position adjudication, resignations, time controls, draw offers, and alternative start positions are out of scope.

## Contribute

Start with [CONTRIBUTING.md](CONTRIBUTING.md) and the [roadmap](ROADMAP.md). Small reproducible fixes and new independent fixtures are particularly welcome. The project is inspired by [Lichess](https://lichess.org/source): a small useful core first, simple local development, source available to everyone, and contributions that make the software better. Not affiliated with or endorsed by Lichess; no Lichess services are used.

AGPL-3.0-or-later. See [LICENSE](LICENSE). Dependencies retain their own licenses.

# Contributing

You shouldn't need a paid API, cloud account, or credentials to improve this project. The quickest way to help is to add a reproducible counterexample or fix a small deficiency.

## Setup

Use Java 21 and Scala CLI 1.9.1. Run `scala test . --jvm system --server=false` from the repository root before changing anything. Run the same command after your change, then `scala run . --jvm system --server=false` and inspect paired correctness.

## Changes we welcome

- Better fixtures: cite the rule, include UCI history and an independently derived expected answer. Pair equivalent snapshots with different history-dependent outcomes when possible.
- Memory strategies: implement `Strategy.prepare` and return a `Memory` with a documented retained representation. Explain what it loses and what it keeps. Do not quietly use history outside that representation.
- Rule fixes: add a failing test first; cross-check position and legality against an independent engine. Rules and benchmarks should not silently disagree.
- Telemetry: keep it separate from domain code, opt-in, and low cardinality. Do not add raw inputs, credentials, prompts, or private user records to telemetry.

Open an issue describing the smallest reproducible problem, expected/observed results, Scala CLI/JDK version and steps. For a pull request, keep the scope narrow and explain the behavior change, tests and limitations. Discussions should focus on the code and evidence, not the person. We welcome contributors of every experience level and background.

Do not submit copied code without compatible licensing and attribution. Contributions are offered under AGPL-3.0-or-later; retain third-party notices. If you used AI assistance, review every change yourself, explain the verification, and credit tools where appropriate. Unverified generated output isn't evidence.

No marketing lists, fabricated results or paid-platform dependencies. Respect other services' policies: generate and replay synthetic games locally. No uploads or bulk games on Lichess.

## Research reporting

Report both single-case and paired accuracy, coverage/abstentions, errors, preparation/query latency and retained representation bytes. Keep input seeds and versions fixed. Clearly distinguish measured results, assumptions and proposed experiments. A chess evaluation is not proof of broad agent reliability.

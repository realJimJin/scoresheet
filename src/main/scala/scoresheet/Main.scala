// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

object Main:
  def main(args: Array[String]): Unit =
    val valid = args.forall(a => a == "--json" || a == "--workflow" || a == "--sweep" || a.startsWith("--otel=") || a.startsWith("--endpoint="))
    if !valid || (args.contains("--workflow") && args.contains("--sweep")) then
      System.err.println("Usage: scala run . -- [--workflow|--sweep] --json --otel=off|console|otlp [--endpoint=http://localhost:4318]")
      sys.exit(2)
    val mode = args.find(_.startsWith("--otel=")).map(_.stripPrefix("--otel=")).getOrElse("off")
    val endpoint = args.find(_.startsWith("--endpoint=")).map(_.stripPrefix("--endpoint="))
    Telemetry.open(mode, endpoint) match
      case Left(error) => System.err.println(error); sys.exit(2)
      case Right(session) =>
        try
          val workflow = args.contains("--workflow")
          val sweep = args.contains("--sweep")
          val fixtures = if sweep then WindowSweep.fixtures else if workflow then ApprovalWorkflow.fixtures else Fixtures.all
          val strategies = if sweep then WindowSweep.strategies else if workflow then ApprovalWorkflow.strategies else Strategy.all
          val results = Benchmark.run(fixtures, strategies, session.observer)
          if args.contains("--json") then
            println(results.map { r =>
              val a = r.answer.toOption.flatten.fold("null")(_.toString)
              s"""{"strategy":"${r.strategy}","fixture":"${r.id}","pair":"${r.pair}","expected":${r.expected},"answer":$a,"correct":${r.correct},"outcome":"${r.outcome}","retainedBytes":${r.retainedBytes},"prepareNs":${r.prepareNs},"queryNs":${r.queryNs}}"""
            }.mkString("[", ",\n", "]"))
          else
            println(s"scoresheet v0.1 — ${if sweep then "approval window sweep" else if workflow then "approval workflow" else "chess"}: ${fixtures.size} deterministic memory tasks, ${fixtures.map(_.pair).distinct.size} paired challenges")
            for s <- strategies do
              val rows = results.filter(_.strategy == s.name)
              val (passed, total) = Benchmark.pairedCorrect(rows)
              val summary = Benchmark.summarize(rows)
              println(f"${s.name}%-22s correct ${summary.correct}/${summary.total} | pairs $passed/$total | answered ${summary.answered}/${summary.total} | abstained ${summary.abstained} | FP ${summary.falsePositive} | FN ${summary.falseNegative} | errors ${summary.errors} | retained bytes total ${rows.map(_.retainedBytes).sum}")
            if workflow || sweep then println("Synthetic decisions only; no real publication or authorization. Missing authoritative state must produce abstention.")
            println("Timings are exploratory; bytes measure the UTF-8 representation, not heap or GPU RAM.")
          if results.exists(_.answer.isLeft) then sys.exit(1)
        finally session.close()

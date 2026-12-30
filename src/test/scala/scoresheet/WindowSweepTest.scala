// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

class WindowSweepTest extends munit.FunSuite:
  import WindowSweep.*
  test("128 distinct cases, balanced paired labels, independently constructed truth") {
    assertEquals(fixtures.size,128)
    assertEquals(fixtures.map(_.moves).distinct.size,128)
    assertEquals(fixtures.count(_.expected),64)
    for (_,pair) <- fixtures.groupBy(_.pair) do
      assertEquals(pair.map(_.expected).toSet,Set(false,true))
      assertEquals(pair.size,2)
    for f <- fixtures do
      assertEquals(ApprovalWorkflow.replay(f.moves).map(_.eligible),Right(f.expected))
  }

  test("checkpoint exact; evidence never guesses; recent window has predictable stale failures") {
    val results = Benchmark.run(fixtures,strategies,Observer.silent)
    assertEquals(results.size,2176)
    for w <- windows do
      def rows(name: String) = results.filter(_.strategy == name)
      assertEquals(Benchmark.summarize(rows(s"checkpoint-$w")),Summary(128,128,0,0,0,0))
      val evidenceRows = rows(s"evidence-$w")
      // Pin the coverage documented in README; a strategy that only abstains
      // must not pass just because it never produces a wrong answer.
      val expectedAnswered = Map(1 -> 0, 3 -> 3, 6 -> 12, 12 -> 36, 24 -> 84)(w)
      val evidence = Benchmark.summarize(evidenceRows)
      assertEquals(evidence,Summary(128,expectedAnswered,0,0,128-expectedAnswered,0),s"window $w")
      assertEquals(evidence.answered,expectedAnswered,s"window $w")
      // Only an explicit grant or withdrawal in the retained events establishes
      // authority. A cache refresh or dismissal alone must not count as evidence.
      val observed = evidenceRows.map(r => r.id -> r.answer).toMap
      for f <- fixtures do
        val visible = f.moves.takeRight(w).exists(e => e == "grant" || e == "withdraw")
        val expected = Option.when(visible)(f.expected)
        assertEquals(observed(f.id),Right(expected),s"window $w, case ${f.id}")
      // In stale paired histories, withdrawal is hidden when close + padding
      // occupies the entire window. Fresh variants are reported separately.
      val stale = rows(s"recent-$w").filter(_.pair.startsWith("sweep-stale-"))
      assertEquals(Benchmark.summarize(stale).falsePositive,33-w)
      val hidden = fixtures.filter(f => f.pair.startsWith("sweep-stale-") && f.moves.size - 4 >= w)
      for (_,pair) <- hidden.groupBy(_.pair) do
        val repr = pair.map(f => ApprovalWorkflow.recentWindow(w,"test").prepare(f.moves).toOption.get.representation)
        assertEquals(repr.distinct.size,1)
    assertEquals(Benchmark.summarize(results.filter(_.strategy == "snapshot-only")),Summary(128,96,32,0,0,0))
    assertEquals(Benchmark.summarize(results.filter(_.strategy == "full-history")),Summary(128,128,0,0,0,0))
  }

  test("window bounds") {
    intercept[IllegalArgumentException](ApprovalWorkflow.recentWindow(0,"bad"))
    intercept[IllegalArgumentException](ApprovalWorkflow.observedWindow(65,"bad"))
    intercept[IllegalArgumentException](ApprovalWorkflow.checkpointWindow(-1,"bad"))
  }

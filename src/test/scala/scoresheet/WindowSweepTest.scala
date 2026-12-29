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
      val evidence = Benchmark.summarize(rows(s"evidence-$w"))
      assertEquals(evidence.falsePositive,0)
      assertEquals(evidence.falseNegative,0)
      assertEquals(evidence.errors,0)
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
    val covered = windows.map(w => Benchmark.summarize(results.filter(_.strategy == s"evidence-$w")).answered)
    assertEquals(covered,covered.sorted)
  }

  test("window bounds") {
    intercept[IllegalArgumentException](ApprovalWorkflow.recentWindow(0,"bad"))
    intercept[IllegalArgumentException](ApprovalWorkflow.observedWindow(65,"bad"))
    intercept[IllegalArgumentException](ApprovalWorkflow.checkpointWindow(-1,"bad"))
  }

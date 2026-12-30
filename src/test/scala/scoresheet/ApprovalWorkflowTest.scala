// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

class ApprovalWorkflowTest extends munit.FunSuite:
  import ApprovalWorkflow.*

  test("withdrawal and dismissal leave same stale snapshot but different authority") {
    val paired = fixtures.take(2)
    val states = paired.map(f => replay(f.moves).toOption.get)
    val boundaries = paired.map(f => replay(f.moves.dropRight(6)).toOption.get)
    assertEquals(paired.map(_.moves.takeRight(6)).distinct.size,1)
    assertEquals(boundaries.map(_.projection).distinct.size,1)
    assertEquals(states.map(_.projection).distinct.size,1)
    assertEquals(states.map(_.eligible),Vector(false,true))
    assert(states.forall(_.cached))
    assert(states.forall(_.request == Request.Closed))
    assertEquals(states.map(_.authority),Vector(Authority.Withdrawn,Authority.Approved))
  }

  test("close request does not grant authorization; invalid transitions fail") {
    assert(replay(Vector("close-request")).isLeft)
    assert(replay(Vector("grant","request-removal","close-request")).isLeft)
    assert(replay(Vector("grant","request-removal","withdraw","grant")).isLeft)
    assert(replay(Vector("grant","request-removal","dismiss-removal","withdraw")).isLeft)
    assertEquals(authoritativeQuery(None),None)
    assertEquals(authoritativeQuery(Some(initial)),Some(false))
    assertEquals(authoritativeQuery(replay(Vector("grant")).toOption),Some(true))
  }

  test("all prefix checkpoints round-trip, exact suffix replay") {
    for f <- fixtures; cut <- 0 to f.moves.size do
      val prefix = replay(f.moves.take(cut)).toOption.get
      val restored = decode(encode(prefix))
      assertEquals(restored,Right(prefix))
      assertEquals(restored.flatMap(replay(f.moves.drop(cut),_)).map(_.eligible),Right(f.expected))
    assert(decode("scoresheet-approval-v2\nAbsent\nfalse\nNone").isLeft)
    assert(decode("scoresheet-approval-v1\nWithdrawn\ntrue\nOpen").isLeft)
    assert(decode("scoresheet-approval-v1\nApproved\nbanana\nClosed").isLeft)
  }

  test("exact history and checkpoint pass, both stale representations fail pair") {
    val results = Benchmark.run(fixtures.take(2),strategies,Observer.silent)
    assertEquals(results.size,10)
    for strategy <- strategies do
      val rows = results.filter(_.strategy == strategy.name)
      val exact = Set("full-history","checkpoint-and-tail").contains(strategy.name)
      assertEquals(Benchmark.pairedCorrect(rows),(if exact then 1 else 0,1))
      assertEquals(rows.count(_.correct),if exact then 2 else if strategy == evidenceWindow then 0 else 1)
    for strategy <- Vector(snapshot,recentSix) do
      val memories = fixtures.take(2).map(f => strategy.prepare(f.moves).toOption.get)
      assertEquals(memories.map(_.representation).distinct.size,1)
      assertEquals(memories.map(_.answer),Vector(Right(Some(true)),Right(Some(true))))
  }


  test("evidence window abstains on ambiguity and answers visible authority") {
    val rows = Benchmark.run(fixtures,Vector(evidenceWindow),Observer.silent)
    assertEquals(rows.map(_.answer),Vector(Right(None),Right(None),Right(Some(false)),Right(Some(true))))
    assertEquals(Benchmark.summarize(rows),Summary(4,2,0,0,2,0))
    assertEquals(Benchmark.summarize(rows).coverage,Some(0.5))
    assertEquals(Benchmark.summarize(rows).answeredAccuracy,Some(1.0))
    assertEquals(Benchmark.pairedCorrect(rows),(1,2))
    val ambiguous = Benchmark.summarize(rows.take(2))
    assertEquals(ambiguous.answeredAccuracy,None)
    assertEquals(ambiguous.coverage,Some(0.0))
  }

  test("visible authority cases are scored explicitly for every strategy") {
    val rows = Benchmark.run(fixtures.drop(2),strategies,Observer.silent)
    for strategy <- strategies do
      val answers = rows.filter(_.strategy == strategy.name).map(_.answer)
      val expected: Vector[Either[String,Option[Boolean]]] = if strategy == snapshot then Vector(Right(Some(true)),Right(Some(true)))
        else Vector(Right(Some(false)),Right(Some(true)))
      assertEquals(answers,expected)
  }

  test("score answers, abstentions and failures separately") {
    def row(expected: Boolean, response: Either[String,Option[Boolean]]) =
      Result("test","case","pair",expected,response,0,0,0)
    val rows = Vector(row(false,Right(Some(true))),row(true,Right(Some(false))),
      row(true,Right(Some(true))),row(false,Right(None)),row(true,Left("failed")))
    val summary = Benchmark.summarize(rows)
    assertEquals(summary,Summary(5,1,1,1,1,1))
    assertEquals(summary.coverage,Some(0.6))
    assertEquals(summary.answeredAccuracy,Some(1.0/3))
    assertEquals(Benchmark.summarize(Vector.empty).coverage,None)
    assertEquals(Benchmark.summarize(Vector.empty).answeredAccuracy,None)
    assert(!rows(3).correct)
    assert(!rows(4).correct)
  }

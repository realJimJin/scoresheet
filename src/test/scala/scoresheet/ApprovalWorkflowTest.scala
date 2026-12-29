// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

class ApprovalWorkflowTest extends munit.FunSuite:
  import ApprovalWorkflow.*

  test("withdrawal and dismissal leave same stale snapshot but different authority") {
    val states = fixtures.map(f => replay(f.moves).toOption.get)
    val boundaries = fixtures.map(f => replay(f.moves.dropRight(6)).toOption.get)
    assertEquals(fixtures.map(_.moves.takeRight(6)).distinct.size,1)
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
    val results = Benchmark.run(fixtures,strategies,Observer.silent)
    assertEquals(results.size,8)
    for strategy <- strategies do
      val rows = results.filter(_.strategy == strategy.name)
      val exact = Set("full-history","checkpoint-and-tail").contains(strategy.name)
      assertEquals(Benchmark.pairedCorrect(rows),(if exact then 1 else 0,1))
      assertEquals(rows.count(_.correct),if exact then 2 else 1)
    for strategy <- Vector(snapshot,recentSix) do
      val memories = fixtures.map(f => strategy.prepare(f.moves).toOption.get)
      assertEquals(memories.map(_.representation).distinct.size,1)
      assertEquals(memories.map(_.answer),Vector(Right(true),Right(true)))
  }

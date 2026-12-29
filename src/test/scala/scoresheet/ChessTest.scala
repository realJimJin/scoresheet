// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

import scala.io.Source

class ChessTest extends munit.FunSuite:
  private def history(ms: String): History = History.replay(ms.split(" ").filter(_.nonEmpty).toVector).fold(sys.error, identity)
  private def play(pos: Position, m: String): Either[String, Position] = Move.parse(m).flatMap(pos.play)
  private def index(s: String): Int = (s(1) - '1') * 8 + s(0) - 'a'
  private def position(ps: (String, Char)*)(rights: String = "", ep: Option[String] = None): Position =
    val b = ps.foldLeft(Vector.fill(64)('.')) { case (board, (sq,c)) => board.updated(index(sq),c) }
    Position(b,true,rights,ep.map(index),0,1)
  private def perft(p: Position,d: Int): Long = if d == 0 then 1L else p.legalMoves.map(m => perft(p.play(m).toOption.get,d-1)).sum

  test("initial move counts and complete FEN") {
    assertEquals(Position.initial.fen, "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")
    assertEquals(perft(Position.initial,1),20L)
    assertEquals(perft(Position.initial,2),400L)
    assertEquals(perft(Position.initial,3),8902L)
  }

  test("identical full FEN, opposite repetition labels") {
    Fixtures.all.groupBy(_.pair).foreach { case (_,fs) =>
      val hs = fs.map(f => History.replay(f.moves).toOption.get)
      assertEquals(hs.map(_.position.fen).distinct.size,1)
      assert(fs.zip(hs).forall((f,h) => f.expected == h.canClaimThreefold))
      assertEquals(hs.map(_.canClaimThreefold).toSet, Set(true,false))
    }
  }

  test("same full FEN and six-ply window hide earlier repetition") {
    val fs = Fixtures.all.filter(_.pair == "same-recent-window")
    assertEquals(fs.size, 2)
    assertEquals(fs.map(_.moves.takeRight(6)).distinct.size, 1)
    val boundaries = fs.map(f => History.replay(f.moves.dropRight(6)).toOption.get)
    assertEquals(boundaries.map(_.position.fen).distinct.size, 1)
    val states = fs.map(f => History.replay(f.moves).toOption.get)
    assertEquals(states.map(h => h.counts(h.position.key)), Vector(3,2))
    val retained = fs.map(f => Strategy.recentSix.prepare(f.moves).toOption.get)
    assertEquals(retained.map(_.representation).distinct.size, 1)
    assertEquals(retained.map(_.answer).distinct.size, 1)
    assertEquals(states.map(_.canClaimThreefold), Vector(true,false))
  }

  test("malformed, illegal, self-check, checkmate") {
    assert(History.replay(Vector("e2e5")).isLeft)
    assert(History.replay(Vector("e2e4","e2e3")).isLeft)
    assert(History.replay(Vector("e1g1")).isLeft)
    assert(History.replay(Vector("xyz")).isLeft)
    assert(history("f2f3 e7e5 g2g4 d8h4").position.legalMoves.isEmpty)
    assert(History.replay(Vector("f2f3","e7e5","g2g4","d8h4","a2a3")).isLeft)
  }

  test("castling moves both pieces, cannot cross attack, rights are lost") {
    val castled = history("e2e4 e7e5 g1f3 b8c6 f1e2 g8f6 e1g1").position
    assert(castled.board(index("g1")) == 'K' && castled.board(index("f1")) == 'R' && castled.castling == "kq")
    val attackedCastle = position("e1" -> 'K', "h1" -> 'R', "a8" -> 'k', "f8" -> 'r')(rights = "K")
    assert(play(attackedCastle,"e1g1").isLeft)
    val lostRook = position("e1" -> 'K', "h1" -> 'R', "a8" -> 'k')(rights = "K")
    assert(play(lostRook,"h1h2").toOption.get.castling.isEmpty)
  }

  test("en passant including unavailable and pinned captures") {
    val ep = history("e2e4 a7a6 e4e5 d7d5").position
    assert(ep.ep.contains(index("d6")) && ep.key.endsWith("d6"))
    val captured = play(ep,"e5d6").toOption.get
    assert(captured.board(index("d6")) == 'P' && captured.board(index("d5")) == '.')
    val inertEp = history("e2e4").position
    assert(inertEp.fen.contains("e3") && inertEp.key.endsWith("-"))
    val pinnedEp = position("e1" -> 'K', "e5" -> 'P', "d5" -> 'p', "a8" -> 'k', "e8" -> 'r')(ep=Some("d6"))
    assert(play(pinnedEp,"e5d6").isLeft && pinnedEp.key.endsWith("-"))
  }

  test("promotion requires a valid piece") {
    val promo = position("h1" -> 'K', "g7" -> 'P', "a8" -> 'k')()
    assert(play(promo,"g7g8").isLeft)
    assertEquals(play(promo,"g7g8q").toOption.get.board(index("g8")), 'Q')
  }

  test("differential corpus: full FEN, claim label and exact legal move set") {
    val input = Source.fromFile("fixtures/reference.tsv")
    try
      val cases = input.getLines().filterNot(_.startsWith("#")).toVector
      assert(cases.size >= 50)
      for line <- cases do
        val Array(id, ms, fen, claim, legal) = line.split("\t", -1): @unchecked
        Fixtures.all.find(_.id == id).foreach { fixture =>
          assertEquals(fixture.moves, ms.split(" ").toVector, id)
          assertEquals(fixture.expected, claim.toBoolean, id)
        }
        val h = history(ms)
        assertEquals(h.position.fen,fen,id)
        assertEquals(h.canClaimThreefold,claim.toBoolean,id)
        val actual = h.position.legalMoves.map(m => Move.name(m.from)+Move.name(m.to)+m.promotion.fold("")(_.toString)).sorted.mkString(" ")
        assertEquals(actual, legal, id)
    finally input.close()
  }

  test("history and checkpoint pass all pairs; snapshot cannot") {
    val rows = Benchmark.run(Fixtures.all,Strategy.all,Observer.silent)
    assertEquals(rows.size,24)
    assertEquals(Benchmark.pairedCorrect(rows.filter(_.strategy=="full-history")),(3,3))
    assertEquals(Benchmark.pairedCorrect(rows.filter(_.strategy=="checkpoint-and-tail")),(3,3))
    assertEquals(Benchmark.pairedCorrect(rows.filter(_.strategy=="snapshot-only")),(0,3))
    val recent = rows.filter(_.strategy == "recent-six")
    assertEquals(Benchmark.pairedCorrect(recent), (0,3))
    assertEquals(recent.count(_.correct), 3)
    assertEquals(Benchmark.pairedCorrect(recent.filter(_.pair == "same-recent-window")), (0,1))
    assert(rows.forall(r => r.retainedBytes > 0 && r.prepareNs >= 0 && r.queryNs >= 0))
  }

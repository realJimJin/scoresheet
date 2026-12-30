// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import scala.io.Source

class CheckpointTest extends munit.FunSuite:
  test("round-trip every fixture at every prefix and replay suffix") {
    for f <- Fixtures.all; cut <- 0 to f.moves.size do
      val h = History.replay(f.moves.take(cut)).toOption.get
      val encoded = Checkpoint.encode(h).toOption.get
      assertEquals(Checkpoint.decode(encoded), Right(h))
      assertEquals(Checkpoint.decode(encoded).flatMap(Checkpoint.encode), Right(encoded))
      assertEquals(Checkpoint.answer(encoded, f.moves.drop(cut)), Right(f.expected), s"${f.id} at $cut")
  }

  test("independent corpus checkpoints match all full histories") {
    val input = Source.fromFile("fixtures/reference.tsv")
    try
      for line <- input.getLines().filterNot(_.startsWith("#")) do
        val Array(id, ms, fen, claim, _) = line.split("\t", -1): @unchecked
        val moves = ms.split(" ").toVector
        val cut = moves.size / 2
        val prefix = History.replay(moves.take(cut)).toOption.get
        val restored = Checkpoint.encode(prefix).flatMap(Checkpoint.decode)
        val end = moves.drop(cut).foldLeft(restored)((h,m) => h.flatMap(_.push(m)))
        assertEquals(end.map(_.position.fen),Right(fen),id)
        assertEquals(end.map(_.canClaimThreefold),Right(claim.toBoolean),id)
    finally input.close()
  }

  test("file round trip uses bytes and suffix only") {
    val f = Fixtures.all.find(_.id == "recent-window-threefold").get
    val encoded = Checkpoint.encode(History.replay(f.moves.dropRight(6)).toOption.get).toOption.get
    val file = Files.createTempFile("scoresheet-checkpoint-", ".txt")
    try
      Files.writeString(file,encoded,UTF_8)
      assertEquals(Checkpoint.answer(Files.readString(file,UTF_8),f.moves.takeRight(6)),Right(true))
    finally Files.deleteIfExists(file)
  }

  test("restore raw en passant, castling rights, and terminal repetition") {
    val lines = Vector(
      "e2e4",
      "e2e4 a7a6 e4e5 d7d5",
      "e2e4 e7e5 g1f3 b8c6 f1e2 g8f6 e1g1",
      "g1f3 g8f6 f3g1 f6g8 " * 4
    )
    for line <- lines do
      val h = History.replay(line.trim.split(" ").toVector).toOption.get
      assertEquals(Checkpoint.encode(h).flatMap(Checkpoint.decode), Right(h))
    val terminal = History.replay(lines.last.trim.split(" ").toVector).toOption.get
    assertEquals(terminal.counts(terminal.position.key),5)
    val terminalEncoded = Checkpoint.encode(terminal).toOption.get
    assertEquals(Checkpoint.answer(terminalEncoded,Vector.empty),Right(false))
    assert(Checkpoint.answer(terminalEncoded,Vector("g1f3")).isLeft)
  }

  test("malformed, inconsistent, oversized and unsupported data fail closed") {
    val valid = Checkpoint.encode(History.initial).toOption.get
    val rows = valid.split("\n").toVector
    val bad = Vector(
      "", valid.replace("v1","v2"), valid + "\n" + rows.last,
      valid.replace("\t1","\t0"), valid.replace("\t1","\t6"),
      valid.replace("\t1","\t2"), valid.replace("\t1","\t01"),
      valid.replace(" w KQkq "," x KQkq "),
      valid.replace(" KQkq "," KK "),
      valid.replace(" - 0 1"," - -1 1"),
      valid.replace(" - 0 1"," e6 0 1"),
      valid.replace("RNBQKBNR","RNBQ1BNR"),
      rows.take(2).mkString("\n"),
      "x" * (1024 * 1024 + 1)
    )
    for raw <- bad do assert(Checkpoint.decode(raw).isLeft, raw.take(100))
    assert(Checkpoint.answer(valid,Vector("e2e5")).isLeft)
  }

  test("bounded checkpoint encoding agrees with decoding at the row limit") {
    // Deliberately synthetic position identities test the structural resource boundary.
    val squares = (0 until 64).filterNot(i => i == 4 || i == 60).toVector
    def positionAt(i: Int): Position =
      val a = squares(i % 62)
      val rem = squares.filterNot(_ == a)
      val b = rem((i / 62) % 61)
      val c = rem.filterNot(_ == b)((i / (62 * 61)) % 60)
      val board = Vector.fill(64)('.').updated(4,'K').updated(60,'k')
        .updated(a,'N').updated(b,'n').updated(c,'R')
      Position(board,false,"",None,0,5000)
    val ps = Vector.tabulate(10001)(positionAt)
    val counts = ps.take(10000).map(p => p.key -> 1).toMap
    assertEquals(counts.size,10000)
    val atLimit = History(ps.head,counts)
    val encoded = Checkpoint.encode(atLimit).toOption.get
    assertEquals(Checkpoint.decode(encoded),Right(atLimit))
    val tooMany = atLimit.copy(counts = counts.updated(ps.last.key,1))
    assertEquals(Checkpoint.encode(tooMany),Left("Checkpoint has too many repetition keys"))
    assert(Checkpoint.decode(encoded + "\n" + ps.last.key + "\t1").isLeft)
    val tooLarge = History.initial.copy(counts = Map(("é" * (1024 * 1024 / 2 + 1)) -> 1))
    assertEquals(Checkpoint.encode(tooLarge),Left("Checkpoint too large"))
    val tooLate = History.initial.copy(position = History.initial.position.copy(fullmove = 10001))
    assertEquals(Checkpoint.encode(tooLate),Left("Checkpoint fullmove exceeds limit"))
  }

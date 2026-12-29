// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import scala.io.Source

class CheckpointTest extends munit.FunSuite:
  test("round-trip every fixture at every prefix and replay suffix") {
    for f <- Fixtures.all; cut <- 0 to f.moves.size do
      val h = History.replay(f.moves.take(cut)).toOption.get
      val encoded = Checkpoint.encode(h)
      assertEquals(Checkpoint.decode(encoded), Right(h))
      assertEquals(Checkpoint.decode(encoded).map(Checkpoint.encode), Right(encoded))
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
        val restored = Checkpoint.decode(Checkpoint.encode(prefix))
        val end = moves.drop(cut).foldLeft(restored)((h,m) => h.flatMap(_.push(m)))
        assertEquals(end.map(_.position.fen),Right(fen),id)
        assertEquals(end.map(_.canClaimThreefold),Right(claim.toBoolean),id)
    finally input.close()
  }

  test("file round trip uses bytes and suffix only") {
    val f = Fixtures.all.find(_.id == "recent-window-threefold").get
    val encoded = Checkpoint.encode(History.replay(f.moves.dropRight(6)).toOption.get)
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
      assertEquals(Checkpoint.decode(Checkpoint.encode(h)), Right(h))
    val terminal = History.replay(lines.last.trim.split(" ").toVector).toOption.get
    assertEquals(terminal.counts(terminal.position.key),5)
    assertEquals(Checkpoint.answer(Checkpoint.encode(terminal),Vector.empty),Right(false))
    assert(Checkpoint.answer(Checkpoint.encode(terminal),Vector("g1f3")).isLeft)
  }

  test("malformed, inconsistent, oversized and unsupported data fail closed") {
    val valid = Checkpoint.encode(History.initial)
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

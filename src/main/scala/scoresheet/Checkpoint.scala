// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

import java.nio.charset.StandardCharsets.UTF_8

/** Versioned, deterministic representation of a trusted history prefix.
  * Structural validation is not authentication or proof of historical provenance.
  */
object Checkpoint:
  private val version = "scoresheet-checkpoint-v1"
  private val maxBytes = 1024 * 1024

  private val maxRows = 10000
  private val maxFullmove = 10000

  private def checkSize(raw: String): Either[String, String] =
    if raw.length > maxBytes || raw.getBytes(UTF_8).length > maxBytes then Left("Checkpoint too large")
    else Right(raw)

  def encode(history: History): Either[String, String] =
    if history.counts.size > maxRows then Left("Checkpoint has too many repetition keys")
    else if history.position.fullmove > maxFullmove then Left("Checkpoint fullmove exceeds limit")
    else
      checkSize(version + "\n" + history.position.fen + "\n" +
        history.counts.toVector.sortBy(_._1).map((k,n) => s"$k\t$n").mkString("\n"))

  private def position(fen: String): Either[String, Position] =
    val fields = fen.split(" ", -1)
    if fields.length != 6 then Left("Invalid checkpoint FEN fields")
    else
      val Array(placement, turn, rights, ep, half, full) = fields: @unchecked
      val ranks = placement.split("/", -1)
      val expanded = ranks.map(_.flatMap { c =>
        if c >= '1' && c <= '8' then "." * (c - '0') else c.toString
      })
      val board = expanded.reverse.mkString.toVector
      val h = half.toIntOption
      val f = full.toIntOption
      val castling = if rights == "-" then "" else rights
      val epIndex = Option.when(ep.matches("[a-h][36]"))((ep(1) - '1') * 8 + ep(0) - 'a')
      val validBoard = ranks.length == 8 && expanded.forall(_.length == 8) &&
        board.forall("PNBRQKpnbrqk.".contains(_)) &&
        board.count(_ == 'K') == 1 && board.count(_ == 'k') == 1 &&
        (board.take(8) ++ board.takeRight(8)).forall(c => c != 'P' && c != 'p')
      if !validBoard || !Set("w","b").contains(turn) ||
          !h.exists(n => n >= 0 && n <= 150) || !f.exists(n => n >= 1 && n <= maxFullmove) ||
          castling != "KQkq".filter(castling.contains(_)) || (ep != "-" && epIndex.isEmpty) then
        Left("Invalid checkpoint position")
      else
        val white = turn == "w"
        val validRights = Vector(('K',4,7,'K','R'),('Q',4,0,'K','R'),('k',60,63,'k','r'),('q',60,56,'k','r'))
          .forall { case (right, king, rook, k, r) =>
            !castling.contains(right) || (board(king) == k && board(rook) == r)
          }
        val validEp = epIndex.forall { target =>
          val direction = if white then 8 else -8
          h.contains(0) && target / 8 == (if white then 5 else 2) && board(target) == '.' &&
            board(target - direction) == (if white then 'p' else 'P') && board(target + direction) == '.'
        }
        val p = Position(board,white,castling,epIndex,h.get,f.get)
        if !validRights || !validEp || p.fen != fen then Left("Noncanonical or inconsistent checkpoint FEN")
        else Right(p)

  def decode(raw: String): Either[String, History] =
    if raw.length > maxBytes || raw.getBytes(UTF_8).length > maxBytes then Left("Checkpoint too large")
    else
      val lines = raw.split("\n", -1).toVector
      if lines.size < 3 || lines.head != version || lines.size > maxRows + 2 then Left("Unsupported or malformed checkpoint")
      else position(lines(1)).flatMap { p =>
        val parsed = lines.drop(2).foldLeft[Either[String, Map[String,Int]]](Right(Map.empty)) { (acc,line) =>
          acc.flatMap { counts =>
            line.split("\t", -1) match
              case Array(key, amount) =>
                amount.toIntOption match
                  case Some(n) if n >= 1 && n <= 5 && amount == n.toString && !counts.contains(key) =>
                    position(key + " 0 1").flatMap { k =>
                      if k.key == key then Right(counts.updated(key,n)) else Left("Invalid repetition identity")
                    }
                  case _ => Left("Invalid or duplicate repetition count")
              case _ => Left("Malformed checkpoint count row")
          }
        }
        parsed.flatMap { counts =>
          val expected = 2L * (p.fullmove - 1) + (if p.white then 1 else 2)
          if !counts.contains(p.key) || counts.values.map(_.toLong).sum != expected || p.halfmove >= expected ||
              counts.exists((key,n) => n == 5 && key != p.key) then Left("Inconsistent checkpoint history")
          else Right(History(p,counts))
        }
      }

  /** The suffix is deliberately kept separately from the checkpoint format. */
  def answer(encoded: String, tail: Vector[String]): Either[String, Boolean] =
    tail.foldLeft(decode(encoded))((h,m) => h.flatMap(_.push(m))).map(_.canClaimThreefold)

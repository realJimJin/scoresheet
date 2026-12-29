// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

final case class Move(from: Int, to: Int, promotion: Option[Char] = None)
object Move:
  def parse(s: String): Either[String, Move] =
    if !s.matches("[a-h][1-8][a-h][1-8][qrbn]?") then Left(s"Invalid UCI move: $s")
    else Right(Move(square(s.take(2)), square(s.slice(2, 4)), s.drop(4).headOption))
  private def square(s: String): Int = (s(1) - '1') * 8 + s(0) - 'a'
  def name(i: Int): String = s"${('a' + i % 8).toChar}${i / 8 + 1}"

final case class Position(
    board: Vector[Char], white: Boolean, castling: String, ep: Option[Int],
    halfmove: Int, fullmove: Int
):
  private def x(i: Int): Int = i % 8
  private def y(i: Int): Int = i / 8
  private def occupied(i: Int): Boolean = board(i) != '.'
  private def ours(i: Int): Boolean = occupied(i) && board(i).isUpper == white
  private def clearLine(a: Int, b: Int): Boolean =
    val dx = Integer.signum(x(b) - x(a))
    val dy = Integer.signum(y(b) - y(a))
    val step = dx + 8 * dy
    Iterator.iterate(a + step)(_ + step).takeWhile(_ != b).forall(i => !occupied(i))

  private def attacked(target: Int, byWhite: Boolean): Boolean =
    board.indices.exists { from =>
      val p = board(from)
      if p == '.' || p.isUpper != byWhite || from == target then false
      else
        val dx = x(target) - x(from)
        val dy = y(target) - y(from)
        val ax = math.abs(dx)
        val ay = math.abs(dy)
        p.toLower match
          case 'p' => ax == 1 && dy == (if byWhite then 1 else -1)
          case 'n' => (ax == 1 && ay == 2) || (ax == 2 && ay == 1)
          case 'k' => ax <= 1 && ay <= 1
          case 'b' => ax == ay && clearLine(from, target)
          case 'r' => (dx == 0 || dy == 0) && clearLine(from, target)
          case 'q' => (ax == ay || dx == 0 || dy == 0) && clearLine(from, target)
          case _ => false
    }

  private def check(side: Boolean): Boolean =
    val king = board.indexOf(if side then 'K' else 'k')
    king < 0 || attacked(king, !side)

  def play(m: Move): Either[String, Position] =
    val a = m.from
    val b = m.to
    def illegal = Left(s"Illegal move: $m")
    if a < 0 || b < 0 || a >= 64 || b >= 64 || a == b || !ours(a) || ours(b) || board(b).toLower == 'k' then illegal
    else
      val piece = board(a)
      val pawn = piece.toLower == 'p'
      val dx = x(b) - x(a)
      val dy = y(b) - y(a)
      val ax = math.abs(dx)
      val ay = math.abs(dy)
      val direction = if white then 1 else -1
      val capturedEp = pawn && ax == 1 && dy == direction && !occupied(b) && ep.contains(b) &&
        board(b - 8 * direction) == (if white then 'p' else 'P')
      val promotes = pawn && y(b) == (if white then 7 else 0)
      val validPromotion = if promotes then m.promotion.exists(c => "qrbn".contains(c)) else m.promotion.isEmpty
      val kingCastle = piece.toLower == 'k' && ay == 0 && ax == 2
      val home = if white then 4 else 60
      val kingSide = dx > 0
      val rookFrom = home + (if kingSide then 3 else -4)
      val rookTo = home + (if kingSide then 1 else -1)
      val right = if white then (if kingSide then 'K' else 'Q') else (if kingSide then 'k' else 'q')
      def castleOk: Boolean =
        val gap = if kingSide then Vector(home + 1, home + 2) else Vector(home - 1, home - 2, home - 3)
        a == home && castling.contains(right) && board(rookFrom) == (if white then 'R' else 'r') &&
          gap.forall(i => !occupied(i)) && !check(white) &&
          !copy(board = board.updated(a, '.').updated(rookTo, piece)).check(white)
      val geometry = piece.toLower match
        case 'p' =>
          (dx == 0 && dy == direction && !occupied(b)) ||
          (dx == 0 && dy == 2 * direction && y(a) == (if white then 1 else 6) && !occupied(b) && !occupied(a + 8 * direction)) ||
          (ax == 1 && dy == direction && (occupied(b) || capturedEp))
        case 'n' => (ax == 1 && ay == 2) || (ax == 2 && ay == 1)
        case 'b' => ax == ay && clearLine(a, b)
        case 'r' => (dx == 0 || dy == 0) && clearLine(a, b)
        case 'q' => (ax == ay || dx == 0 || dy == 0) && clearLine(a, b)
        case 'k' => (ax <= 1 && ay <= 1) || (kingCastle && castleOk)
        case _ => false
      if !geometry || !validPromotion then illegal
      else
        val landed = m.promotion.map(c => if white then c.toUpper else c).getOrElse(piece)
        val moved = board.updated(a, '.').updated(b, landed)
        val removed = if capturedEp then moved.updated(b - 8 * direction, '.') else moved
        val nextBoard = if kingCastle then removed.updated(rookFrom, '.').updated(rookTo, board(rookFrom)) else removed
        val removedRights =
          (if piece == 'K' then "KQ" else if piece == 'k' then "kq" else "") +
          Vector(0 -> 'Q', 7 -> 'K', 56 -> 'q', 63 -> 'k').collect { case (i, r) if a == i || b == i => r }.mkString
        val next = Position(nextBoard, !white, castling.filterNot(c => removedRights.contains(c)),
          Option.when(pawn && ay == 2)((a + b) / 2),
          if pawn || occupied(b) || capturedEp then 0 else halfmove + 1,
          fullmove + (if white then 0 else 1))
        if next.check(white) then illegal else Right(next)

  def legalMoves: Vector[Move] =
    (for
      a <- board.indices if ours(a)
      b <- board.indices if a != b
      p <- if board(a).toLower == 'p' && y(b) == (if white then 7 else 0) then Vector('q','r','b','n').map(Some(_)) else Vector(None)
      m = Move(a,b,p)
      if play(m).isRight
    yield m).toVector

  private def placement: String =
    (7 to 0 by -1).map { rank =>
      val row = board.slice(rank * 8, rank * 8 + 8)
      val out = new StringBuilder
      var empty = 0
      row.foreach { p =>
        if p == '.' then empty += 1
        else
          if empty > 0 then out.append(empty)
          empty = 0
          out.append(p)
      }
      if empty > 0 then out.append(empty)
      out.toString
    }.mkString("/")
  private def prefix = s"$placement ${if white then "w" else "b"} ${if castling.isEmpty then "-" else castling}"
  def fen: String = s"$prefix ${ep.map(Move.name).getOrElse("-")} $halfmove $fullmove"
  // Position equivalence disregards a double-push target if no legal en passant capture exists.
  def key: String =
    val usableEp = ep.filter { target =>
      board.indices.exists(i => ours(i) && board(i).toLower == 'p' && math.abs(x(target) - x(i)) == 1 && play(Move(i,target)).isRight)
    }
    s"$prefix ${usableEp.map(Move.name).getOrElse("-")}"

object Position:
  val initial: Position = Position(("RNBQKBNRPPPPPPPP" + "." * 32 + "pppppppprnbqkbnr").toVector, true, "KQkq", None, 0, 1)

final case class History(position: Position, counts: Map[String, Int]):
  def push(uci: String): Either[String, History] =
    if counts.getOrElse(position.key, 0) >= 5 || position.halfmove >= 150 then Left("Automatic draw already reached")
    else for
      move <- Move.parse(uci)
      next <- position.play(move)
    yield History(next, counts.updated(next.key, counts.getOrElse(next.key, 0) + 1))
  def canClaimThreefold: Boolean =
    val n = counts.getOrElse(position.key, 0)
    if n >= 5 || position.halfmove >= 150 then false
    else
      val moves = position.legalMoves
      moves.nonEmpty && (n >= 3 || moves.exists(m => position.play(m).exists(p => counts.getOrElse(p.key, 0) >= 2)))
object History:
  val initial: History = History(Position.initial, Map(Position.initial.key -> 1))
  def replay(moves: Vector[String]): Either[String, History] =
    moves.foldLeft[Either[String, History]](Right(initial))((h, m) => h.flatMap(_.push(m)))

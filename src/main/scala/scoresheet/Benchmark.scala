// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

import java.nio.charset.StandardCharsets.UTF_8

/** A retained representation is prepared from a legal event sequence, then queried. */
trait Memory:
  def representation: String
  def answer: Either[String, Option[Boolean]]
  final def bytes: Int = representation.getBytes(UTF_8).length

trait Strategy:
  def name: String
  def prepare(moves: Vector[String]): Either[String, Memory]

object Strategy:
  val fullHistory: Strategy = new Strategy:
    val name = "full-history"
    def prepare(moves: Vector[String]): Either[String, Memory] = Right(new Memory:
      val representation = moves.mkString(" ")
      def answer = History.replay(moves).map(h => Some(h.canClaimThreefold))
    )

  val snapshot: Strategy = new Strategy:
    val name = "snapshot-only"
    def prepare(moves: Vector[String]): Either[String, Memory] =
      History.replay(moves).map { h =>
        val p = h.position
        new Memory:
          val representation = p.fen
          def answer = Right(Some(History(p, Map(p.key -> 1)).canClaimThreefold))
      }

  val checkpoint: Strategy = new Strategy:
    val name = "checkpoint-and-tail"
    def prepare(moves: Vector[String]): Either[String, Memory] =
      val cut = moves.size / 2
      History.replay(moves.take(cut)).map { saved =>
        val tail = moves.drop(cut)
        val encoded = Checkpoint.encode(saved)
        new Memory:
          val representation = encoded + "\n\n" + tail.mkString(" ")
          def answer = Checkpoint.answer(encoded, tail).map(Some(_))
      }

  /** Keep only a boundary position and the last six plies; discard earlier counts. */
  val recentSix: Strategy = new Strategy:
    val name = "recent-six"
    def prepare(moves: Vector[String]): Either[String, Memory] =
      val cut = math.max(0, moves.size - 6)
      History.replay(moves.take(cut)).map { prefix =>
        val boundary = prefix.position
        val tail = moves.drop(cut)
        new Memory:
          val representation = boundary.fen + "\n" + tail.mkString(" ")
          def answer =
            val start = History(boundary, Map(boundary.key -> 1))
            tail.foldLeft[Either[String, History]](Right(start))((h,m) => h.flatMap(_.push(m))).map(h => Some(h.canClaimThreefold))
      }

  val all: Vector[Strategy] = Vector(fullHistory, snapshot, recentSix, checkpoint)

final case class Result(strategy: String, id: String, pair: String, expected: Boolean,
    answer: Either[String, Option[Boolean]], retainedBytes: Int, prepareNs: Long, queryNs: Long):
  def correct: Boolean = answer == Right(Some(expected))
  def outcome: String = answer match
    case Left(_) => "error"
    case Right(None) => "abstained"
    case Right(Some(value)) if value == expected => "correct"
    case Right(Some(true)) => "false-positive"
    case Right(Some(false)) => "false-negative"

final case class Summary(total: Int, correct: Int, falsePositive: Int, falseNegative: Int, abstained: Int, errors: Int):
  def answered: Int = correct + falsePositive + falseNegative
  def coverage: Option[Double] = Option.when(total > 0)(answered.toDouble / total)
  def answeredAccuracy: Option[Double] = Option.when(answered > 0)(correct.toDouble / answered)

object Benchmark:
  def summarize(results: Vector[Result]): Summary =
    val counts = results.groupMapReduce(_.outcome)(_ => 1)(_ + _).withDefaultValue(0)
    Summary(results.size, counts("correct"), counts("false-positive"), counts("false-negative"), counts("abstained"), counts("error"))

  def run(fixtures: Vector[Fixture], strategies: Vector[Strategy], observer: Observer): Vector[Result] =
    for strategy <- strategies; f <- fixtures yield
      observer.measure(strategy.name, f) {
        val start = System.nanoTime()
        val memory = observer.stage("prepare")(strategy.prepare(f.moves))
        val prepared = System.nanoTime()
        val answer = observer.stage("query")(memory.flatMap(_.answer))
        val queried = System.nanoTime()
        observer.stage("verify") { Result(strategy.name, f.id, f.pair, f.expected, answer, memory.toOption.fold(0)(_.bytes), prepared-start, queried-prepared) }
      }

  def pairedCorrect(results: Vector[Result]): (Int, Int) =
    val pairs = results.groupBy(_.pair).values.toVector
    (pairs.count(rows => rows.size >= 2 && rows.forall(_.correct)), pairs.size)

trait Observer:
  def stage[A](name: String)(run: => A): A = run
  def measure(strategy: String, fixture: Fixture)(run: => Result): Result
object Observer:
  val silent: Observer = new Observer:
    def measure(strategy: String, fixture: Fixture)(run: => Result) = run

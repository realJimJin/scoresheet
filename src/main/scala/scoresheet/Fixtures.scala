// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

final case class Fixture(id: String, pair: String, moves: Vector[String], expected: Boolean)
object Fixtures:
  private val repeated = Vector("g1f3","g8f6","f3g1","f6g8","g1f3","g8f6","f3g1","f6g8")
  private val essayAlternative = Vector("g1f3","g8f6","b1c3","b8c6","f3g1","f6g8","c3b1","c6b8")
  private val nextAlternative = Vector("g1f3","b8c6","b1c3","g8f6","f3g1","c6b8","c3b1","f6g8")
  // Both histories reach the initial position after eight plies. Their next
  // six plies are identical, including the complete FEN at the window boundary.
  private val commonTail = Vector("b1c3","b8c6","g1f3","g8f6","c3b1","c6b8")
  val all: Vector[Fixture] = Vector(
    Fixture("current-threefold", "claim-now", repeated, true),
    Fixture("current-twofold", "claim-now", essayAlternative, false),
    Fixture("next-move-threefold", "claim-next", repeated.dropRight(1), true),
    Fixture("next-move-twofold", "claim-next", nextAlternative.dropRight(1), false),
    Fixture("recent-window-threefold", "same-recent-window", repeated ++ commonTail, true),
    Fixture("recent-window-twofold", "same-recent-window", essayAlternative ++ commonTail, false)
  )

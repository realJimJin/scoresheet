// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

/** Controlled synthetic stress cases. Expected labels come from the constructed decision,
  * not from the implementation under test. Neither cases nor distributions represent users.
  */
object WindowSweep:
  val windows: Vector[Int] = Vector(1,3,6,12,24)
  private val noise = Vector("view","heartbeat","read","resume","inspect-cache")

  val fixtures: Vector[Fixture] =
    for
      padding <- (0 to 31).toVector
      fresh <- Vector(false,true)
      withdrawn <- Vector(false,true)
    yield
      val pair = s"sweep-${if fresh then "fresh" else "stale"}-$padding"
      val decision = if withdrawn then "withdraw" else "dismiss-removal"
      val base = Vector("grant","refresh-cache","request-removal",decision,"close-request")
      // Deterministic distractors vary with padding, not with the correct label.
      val tail = Vector.tabulate(padding)(i => noise((i * 3 + padding) % noise.size))
      val events = base ++ (if fresh then Vector("refresh-cache") else Vector.empty) ++ tail
      Fixture(s"$pair-${if withdrawn then "withdrawn" else "retained"}",pair,events,!withdrawn)

  val strategies: Vector[Strategy] =
    Vector(ApprovalWorkflow.fullHistory,ApprovalWorkflow.snapshot) ++
      windows.flatMap(w => Vector(
        ApprovalWorkflow.recentWindow(w,s"recent-$w"),
        ApprovalWorkflow.observedWindow(w,s"evidence-$w"),
        ApprovalWorkflow.checkpointWindow(w,s"checkpoint-$w")
      ))

// SPDX-License-Identifier: AGPL-3.0-or-later
package scoresheet

/** Synthetic approval policy, not production authorization logic.
  * All fixed events are fictional; no real record or external action is used.
  */
object ApprovalWorkflow:
  enum Authority:
    case Absent, Approved, Withdrawn
  enum Request:
    case None, Open, Resolved, Closed

  final case class State(authority: Authority, cached: Boolean, request: Request):
    def eligible: Boolean = authority == Authority.Approved && (request == Request.None || request == Request.Closed)
    def projection: String = s"cached=$cached;request=$request"

    def push(event: String): Either[String, State] = event match
      case "grant" if authority == Authority.Absent && request == Request.None =>
        Right(copy(authority = Authority.Approved))
      case "refresh-cache" => Right(copy(cached = authority == Authority.Approved))
      case "request-removal" if authority == Authority.Approved && request == Request.None =>
        Right(copy(request = Request.Open))
      case "withdraw" if authority == Authority.Approved && request == Request.Open =>
        Right(copy(authority = Authority.Withdrawn, request = Request.Resolved))
      case "dismiss-removal" if authority == Authority.Approved && request == Request.Open =>
        Right(copy(request = Request.Resolved))
      case "close-request" if request == Request.Resolved => Right(copy(request = Request.Closed))
      case "view" | "inspect-cache" | "heartbeat" | "resume" | "read" => Right(this)
      case _ => Left("Invalid workflow transition")

  val initial: State = State(Authority.Absent, false, Request.None)
  def replay(events: Vector[String], start: State = initial): Either[String, State] =
    events.foldLeft[Either[String,State]](Right(start))((s,e) => s.flatMap(_.push(e)))

  /** In a real caller, missing authority evidence is an abstention, not permission. */
  def authoritativeQuery(state: Option[State]): Option[Boolean] = state.map(_.eligible)

  private val prefix = Vector("grant", "refresh-cache", "request-removal")
  private val tail = Vector("close-request", "view", "inspect-cache", "heartbeat", "resume", "read")
  // Two equal cached projections and identical recent events, but opposite authority.
  val fixtures: Vector[Fixture] = Vector(
    Fixture("workflow-withdrawn", "workflow-same-recent-window", prefix ++ Vector("withdraw") ++ tail, false),
    Fixture("workflow-dismissed", "workflow-same-recent-window", prefix ++ Vector("dismiss-removal") ++ tail, true),
    Fixture("workflow-visible-withdrawal", "workflow-visible-authority", prefix ++ Vector("withdraw", "close-request", "read"), false),
    Fixture("workflow-visible-grant", "workflow-visible-authority", Vector("grant", "refresh-cache", "read"), true)
  )

  def encode(s: State): String = s"scoresheet-approval-v1\n${s.authority}\n${s.cached}\n${s.request}"
  def decode(raw: String): Either[String, State] =
    raw.split("\n", -1) match
      case Array("scoresheet-approval-v1", authority, cached, request) =>
        val a = Authority.values.find(_.toString == authority)
        val q = Request.values.find(_.toString == request)
        val c = cached match
          case "true" => Some(true)
          case "false" => Some(false)
          case _ => None
        (a,c,q) match
          case (Some(au),Some(ca),Some(rq)) =>
            val reachable = au match
              case Authority.Absent => !ca && rq == Request.None
              case Authority.Approved => true
              case Authority.Withdrawn => rq == Request.Resolved || rq == Request.Closed
            if reachable then Right(State(au,ca,rq)) else Left("Impossible workflow checkpoint")
          case _ => Left("Invalid workflow checkpoint")
      case _ => Left("Invalid workflow checkpoint")

  private def retained(encoded: String)(query: => Either[String,Option[Boolean]]): Memory = new Memory:
    val representation = encoded
    def answer = query

  val fullHistory: Strategy = new Strategy:
    val name = "full-history"
    def prepare(events: Vector[String]): Either[String,Memory] =
      val encoded = events.mkString("\n")
      Right(retained(encoded)(replay(if encoded.isEmpty then Vector.empty else encoded.split("\n", -1).toVector).map(s => Some(s.eligible))))

  val snapshot: Strategy = new Strategy:
    val name = "snapshot-only"
    def prepare(events: Vector[String]): Either[String,Memory] =
      replay(events).map { s =>
        val cached = s.cached
        val request = s.request
        val projection = s.projection
        retained(projection)(Right(Some(cached && (request == Request.None || request == Request.Closed))))
      }

  /** This deliberately lossy reader treats cached approval as the boundary belief.
    * It can see explicit recent changes, but cannot see the discarded earlier decision.
    * A refresh-cache event does not expose its value or recover discarded authority.
    */
  val recentSix: Strategy = recentWindow(6, "recent-six")
  def recentWindow(window: Int, label: String): Strategy =
    require(window >= 1 && window <= 64, "Window must be between 1 and 64")
    new Strategy:
      val name = label
      def prepare(events: Vector[String]): Either[String,Memory] =
        val cut = math.max(0,events.size - window)
        replay(events.take(cut)).map { s =>
          val cached = s.cached
          val initialRequest = s.request
          val recent = events.drop(cut)
          retained(s.projection + "\n" + recent.mkString("\n")) {
            val (belief, request) = recent.foldLeft((cached,initialRequest)) { case ((b,r),e) =>
              e match
                case "grant" => (true,r)
                case "request-removal" => (b,Request.Open)
                case "withdraw" => (false,Request.Resolved)
                case "dismiss-removal" => (b,Request.Resolved)
                case "close-request" => (b,Request.Closed)
                case _ => (b,r)
            }
            Right(Some(belief && (request == Request.None || request == Request.Closed)))
          }
        }

  val checkpoint: Strategy = checkpointWindow(6, "checkpoint-and-tail")
  def checkpointWindow(window: Int, label: String): Strategy =
    require(window >= 1 && window <= 64, "Window must be between 1 and 64")
    new Strategy:
      val name = label
      def prepare(events: Vector[String]): Either[String,Memory] =
        val cut = math.max(0,events.size - window)
        replay(events.take(cut)).map { s =>
          val saved = encode(s)
          val recent = events.drop(cut)
          retained(saved + "\n\n" + recent.mkString("\n")) {
            decode(saved).flatMap(replay(recent,_)).map(s => Some(s.eligible))
          }
        }

  /** Only infer authority from explicit observed transitions, never from cached approval.
    * Scope: this fictional state machine has no expiry or regrant after withdrawal.
    */
  val evidenceWindow: Strategy = observedWindow(6, "evidence-window-six")
  def observedWindow(window: Int, label: String): Strategy =
    require(window >= 1 && window <= 64, "Window must be between 1 and 64")
    new Strategy:
      val name = label
      def prepare(events: Vector[String]): Either[String,Memory] =
        val cut = math.max(0,events.size - window)
        replay(events).flatMap(_ => replay(events.take(cut))).map { boundary =>
          val recent = events.drop(cut)
          val projection = boundary.projection
          val initialRequest = boundary.request
          retained(projection + "\n" + recent.mkString("\n")) {
            val (authority, request) = recent.foldLeft((Option.empty[Boolean],initialRequest)) { case ((a,r),e) =>
              e match
                case "grant" => (Some(true),r)
                case "request-removal" => (a,Request.Open)
                case "withdraw" => (Some(false),Request.Resolved)
                case "dismiss-removal" => (a,Request.Resolved)
                case "close-request" => (a,Request.Closed)
                case _ => (a,r)
            }
            Right(authority.map(_ && (request == Request.None || request == Request.Closed)))
          }
        }

  val strategies: Vector[Strategy] = Vector(fullHistory,snapshot,recentSix,checkpoint,evidenceWindow)

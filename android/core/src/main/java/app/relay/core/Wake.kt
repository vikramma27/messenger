package app.relay.core

/**
 * Whether a copy may wake the other phone through Google when its own line is closed (the service reads only this
 * number, never what is inside): 0 never, 1 yes, 2 urgent. Signals that never show anything do not wake (typing,
 * read marks, status, live moves): Android lowers the priority of an app whose wake-ups show nothing. What is not
 * named here wakes, so that nothing that should arrive is left waiting.
 */
object Wake {
    const val NEVER = 0
    const val YES = 1
    const val URGENT = 2

    /** Call signals that only matter to phones already in the call; every other one rings, or stops the ringing everywhere. */
    private val IN_CALL = setOf("offer", "answer", "ice", "state", "live", "small", "table", "muted", "camera", "captions", "captions-seen")

    fun of(body: Content): Int = when (body) {
        is Receipts, is Heard, is Typing, is Presence, is StorySeen, is PlaceMove, is ProfileCard, is OldFaces, is SyncContact, is Have, is Resend -> NEVER
        is ThreadState, is ThreadPart, is ThreadMark, is ThreadAsk, is ThreadOwn -> NEVER // the message of a countdown wakes, and the key of a day
        is ChainMove -> if (body.what == Plays.ADD || body.what == Plays.ALL) YES else NEVER
        is CallSignal -> if (body.what in IN_CALL) NEVER else URGENT
        is Hand -> if (body.what == Straight.ASK || body.what == Straight.HERE) YES else NEVER // both start a transfer, which shows itself
        is Past -> of(body.packet.body)
        else -> YES
    }
}

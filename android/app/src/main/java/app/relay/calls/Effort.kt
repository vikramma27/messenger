package app.relay.calls

/**
 * Whether this phone keeps up with the pictures of a larger call. One picture that stutters is the doing of whoever sends it. When most of them
 * stutter at the same moment though nothing is lost on the way, it is this phone, and the voices would be next: it asks for smaller pictures then,
 * and if that is not enough, for fewer. Up again only after a calm while, and later each time that it did not last.
 */
class Effort {
    /** [FULL]: as large as they are shown; then half and a quarter of that; [FEW]: also only [SOME] at a time. */
    var step = FULL
        private set
    private var bad = 0
    private var calm = 0L // since when it keeps up; 0: it does not
    private var rose = 0L // the last step up; 0: there was none, or it held
    private var wait = CALM

    /** One look, at [t] milliseconds of a clock that only runs forward: [come] pictures come over good lines, [poor] of them stutter. [hot]: the phone is. True when the step has changed. */
    fun look(t: Long, come: Int, poor: Int, hot: Boolean): Boolean {
        if (hot || come > 1 && poor * 2 > come) {
            calm = 0
            if (step == FEW || ++bad < 2) return false // one bad moment is none
            if (rose > 0 && t - rose < SOON) wait = minOf(wait * 2, LONGEST)
            rose = 0; bad = 0; step++
            return true
        }
        bad = 0
        if (rose > 0 && t - rose > HELD) { rose = 0; wait = CALM }
        if (step == FULL || come == 0 || poor * 4 > come) { calm = 0; return false }
        if (calm == 0L) calm = t
        if (t - calm < wait) return false
        step--; calm = 0; rose = t
        return true
    }

    /** So large a picture is asked for that is shown [px] large. */
    fun of(px: Int) = if (px <= 0) px else maxOf(FIT_STEP, px shr minOf(step, 2))

    companion object {
        const val FULL = 0
        const val FEW = 3
        const val SOME = 4
        const val CALM = 20_000L
        const val SOON = 30_000L
        const val HELD = 60_000L
        const val LONGEST = 300_000L
    }
}

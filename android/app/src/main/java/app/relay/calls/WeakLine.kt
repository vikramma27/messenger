package app.relay.calls

/**
 * The way from this phone to one other phone, as it is now: [lost] the part of what was sent that did not arrive there (0 to 1), [delay] the seconds
 * there and back, [room] how many bits a second fit through (0: not known), [most] how many of them the picture may take.
 */
class Reach(val lost: Double, val delay: Double, val room: Int, val most: Int)

/**
 * This phone's picture on its way to one other phone. When the line gets weak the voice goes first: the picture becomes smaller in steps, and then it
 * rests. Once the line has been good for a while it comes back, step by step. After a step up that did not hold the next one waits longer, so that on
 * a line at the edge the picture does not come and go all the time.
 */
class WeakLine {
    var step = FULL
        private set
    private var bad = 0
    private var calm = 0L // since when the line is good; 0: it is not
    private var rose = 0L // the last step up; 0: there was none, or it held
    private var wait = CALM

    /** One look, at [t] milliseconds of a clock that only runs forward. True when the step has changed. */
    fun look(t: Long, way: Reach): Boolean {
        val rests = step == REST
        val narrow = !rests && way.room in 1 until maxOf(way.most / 4, LEAST)
        if (way.lost > 0.10 || way.delay > 1.2 || narrow) {
            calm = 0
            if (rests || ++bad < 2) return false // one bad moment is none
            return down(t, if (way.lost > 0.30 || way.room in 1 until LEAST) REST else step + 1)
        }
        bad = 0
        if (rose > 0 && t - rose > HELD) { rose = 0; wait = CALM }
        if (step == FULL) return false
        // While the picture rests nothing measures how much would fit through: then the voice alone tells how the line is.
        val good = way.lost < 0.04 && way.delay < 0.8 && (rests || way.room == 0 || way.room >= way.most * 0.9)
        if (!good) { calm = 0; return false }
        if (calm == 0L) calm = t
        if (t - calm < if (rests) maxOf(wait, REST_LEAST) else wait) return false
        step--; calm = 0; rose = t
        return true
    }

    private fun down(t: Long, to: Int): Boolean {
        if (rose > 0 && t - rose < SOON) wait = minOf(wait * 2, LONGEST)
        rose = 0; bad = 0; step = to
        return true
    }

    /** The person turns the camera on: it is tried at once, whatever the line was before. */
    fun again() { if (step == REST) step = REST - 1; bad = 0; calm = 0; rose = 0; wait = CALM }

    companion object {
        /** As large as the call allows; smaller; small; no picture. */
        const val FULL = 0
        const val REST = 3
        /** Below this many bits a second a picture only takes the voice's place. */
        const val LEAST = 80_000
        const val CALM = 10_000L
        const val REST_LEAST = 15_000L
        const val SOON = 20_000L
        const val HELD = 60_000L
        const val LONGEST = 60_000L
    }
}

/** What a picture may take at a step of [WeakLine]; [short]: the camera's shorter side. The voice is never touched. */
fun stepped(r: Rates, step: Int, short: Int): Rates {
    if (step <= WeakLine.FULL) return r
    val (part, smaller) = if (step == 1) 0.45 to 1.5 else 0.18 to 2.5
    return Rates(minOf(r.video, maxOf(100_000, (r.video * part).toInt())), maxOf(r.scale, minOf(r.scale * smaller, short / 144.0)), r.sound)
}

/** "state" says it when the camera is on and the picture only rests because the line is weak; older apps read "camera off". */
internal const val RESTS = "rests"

internal const val ON_WIFI = "Video only on Wi-Fi: your camera starts there. Tap Video again to keep it off."
internal const val SHARE_ON_WIFI = "Your screen can be shared on Wi-Fi. You chose \"Video only on Wi-Fi\" in the settings."
internal const val VOICES_ONLY = "This connection only has room for voices. Your camera comes back on a better one."
internal const val SHARE_LATER = "This connection only has room for voices. Your screen can be shared on a better one."
/** What the page says while the camera waits; it goes when the camera may film again. */
internal val WAITING = setOf(ON_WIFI, SHARE_ON_WIFI, VOICES_ONLY, SHARE_LATER)
/** "filmless" says it when the call goes over the small relay of who sends it. */
internal const val VOICES = "voices"

/** Who does not get this phone's picture now although it films or shares its screen, and why; empty when all get it. */
internal fun unseenWords(c: Call): String {
    val off = if (c.camera || c.sharing) c.others.filter { it.unsent } else emptyList()
    if (off.isEmpty()) return ""
    val all = c.many && off.size == c.others.size
    val who = if (!c.many) c.name else if (all) "The others" else off.joinToString(" and ") { it.name.substringBefore(' ') }
    val more = c.many && (all || off.size > 1)
    return if (off.any { !it.unwanted }) "Weak connection. $who ${if (more) "hear" else "hears"} you, but your picture is paused."
        else "$who ${if (more) "are" else "is"} without video now and only ${if (more) "hear" else "hears"} you."
}

/** Why there is no picture of somebody. */
internal fun pictureless(c: Call, s: Seat) = when {
    s.camera -> "The picture is coming"
    s.rests -> "Weak connection, picture paused"
    c.offWifi && c.video -> "Video only on Wi-Fi"
    c.reserve && c.video -> "Only room for voices"
    c.crowded && c.video -> "Too many people for pictures"
    else -> "Camera off"
}

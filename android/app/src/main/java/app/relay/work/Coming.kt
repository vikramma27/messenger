package app.relay.work

import app.relay.core.Secrets
import kotlinx.serialization.Serializable
import java.io.File
import java.security.SecureRandom

/**
 * An account at Blomp that the person is opening on Blomp's own page. The address and the password wait here, sealed as [Ways] does it, until Blomp lets them in:
 * that can take a while, for a letter has to be answered, and Android may end the app meanwhile.
 * [at]: when it began. [tried]: how often Blomp was asked and said no; [last]: when. [locked]: Blomp takes no more tries for now.
 */
@Serializable
data class Coming(val mail: String, val word: String, val at: Long, val tried: Int = 0, val last: Long = 0, val locked: Boolean = false) {
    internal val way get() = Way(Way.BLOMP, Blomp.ENTER, mail, word)
    /** Never the address or the password: this can end up in a report about a fault. */
    override fun toString() = "an account that is being opened"
}

/** Keeps the [Coming] account, for seven days at most. */
class Comings(file: File, secrets: Secrets) {
    private val kept = Sealed(file, secrets, Coming.serializer())
    internal var clock: () -> Long = System::currentTimeMillis

    val now: Coming? @Synchronized get() = kept.now?.let { c -> if (clock() - c.at in -DAY..LONGEST) c else { forget(); null } }
    @Synchronized fun begin(mail: String, word: String) = kept.keep(clock().let { Coming(mail, word, it, last = it) })
    /** Blomp said no once more; [locked]: and that it is enough. */
    @Synchronized internal fun no(locked: Boolean) { now?.let { kept.keep(it.copy(tried = it.tried + 1, last = clock(), locked = locked)) } }
    /** Asked now, whatever came of it. */
    @Synchronized internal fun asked() { now?.let { kept.keep(it.copy(last = clock(), locked = false)) } }
    @Synchronized fun forget() = kept.forget()

    companion object {
        private const val DAY = 86_400_000L
        const val LONGEST = 7 * DAY
        /** So often the app asks while the page is open; after that only when the person comes back or says so. A wrong password too many locks an account, and Blomp does not say how many that is. */
        const val MOST = 15
        /** Never sooner after the last time than this, in seconds. */
        const val GAP = 20
        /** How long the page waits before it asks again, in seconds: 20, 30, 40 … All fifteen take more than twenty minutes. */
        internal fun pause(tried: Int) = GAP + 10 * tried.coerceIn(0, MOST)

        /** What Blomp's page asks of a password: from 12 to 48 signs, with a letter, a digit and one of the others. */
        fun fits(word: String) = word.length in 12..48 && word.none { it <= ' ' || it > '~' } && word.any { it.isLetter() } && word.any { it.isDigit() } && word.any { !it.isLetterOrDigit() }

        private const val LETTERS = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ"; private const val DIGITS = "23456789"; private const val SIGNS = "@$!" // the ones the page names itself
        /** A password nobody can guess and everybody can read off a screen: no l, I, 1, O or 0. */
        fun make(dice: SecureRandom = SecureRandom()): String {
            fun one(of: String) = of[dice.nextInt(of.length)]
            val all = mutableListOf(one(LETTERS), one(DIGITS), one(SIGNS)); repeat(17) { all += one(LETTERS + DIGITS) }
            all.shuffle(dice); return all.joinToString("")
        }
    }
}

/** What came of asking whether the account is open yet. */
enum class Knock { OPEN, WAIT, LOCKED, LOST }

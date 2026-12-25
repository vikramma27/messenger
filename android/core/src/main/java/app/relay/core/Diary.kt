package app.relay.core

import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The record of what went wrong, for a person to read and pass on: only the kind of event, the time and the kind of error.
 * Nothing free-form ever goes in: a kind is one of [Kind], a reason is the class name of an error and its [Trouble].
 * So no name, number, text, key or address can get in, whatever an error's message says. Kept to [MAX_LINES] lines.
 */
object Diary {
    enum class Kind(val words: String) {
        STARTED("the app started"),
        CHATS_NOT_OPENED("the chats could not be opened"),
        MESSAGE_SKIPPED("a message that came could not be read"),
        SENDING_STOPPED("sending stopped and waits"),
        WILL_RETRY("the service could not be reached, tried again later"),
        LINKED_PHONE("chats or files of a linked phone did not come"),
        FILES_NOT_COPIED("files could not be copied"),
        BACKUP_FAILED("a backup was not made"),
        CALL_FAILED("a step of a call failed"),
        UPKEEP_FAILED("tidying up failed"),
        BACKGROUND_FAILED("work in the background failed"),
        SAVE_FAILED("something could not be saved"),
        OTHER("something else failed"),
    }

    const val MAX_LINES = 300
    private const val NAME = "events.txt"
    private val lock = Any()
    private var file: File? = null
    private val kept = ArrayDeque<String>()
    var clock: () -> Long = System::currentTimeMillis

    /** Where the record lives: the app's own folder that is not backed up. Before this the record is kept in memory only. */
    fun open(dir: File) = synchronized(lock) {
        val f = File(dir, NAME)
        file = f
        val old = runCatching { if (f.exists()) f.readLines() else emptyList() }.getOrDefault(emptyList()) // an unreadable record starts again empty
        kept.clear()
        old.filter(::wellFormed).takeLast(MAX_LINES).forEach(kept::addLast)
    }

    /** One event. [x] gives only its kind, never its message. */
    fun note(kind: Kind, x: Throwable? = null) {
        val line = buildString {
            append(Instant.ofEpochMilli(clock()).truncatedTo(ChronoUnit.SECONDS)).append(' ').append(kind.name)
            if (x != null) append(' ').append(reason(x))
        }
        synchronized(lock) {
            kept.addLast(line)
            while (kept.size > MAX_LINES) kept.removeFirst()
            runCatching { file?.writeText(kept.joinToString("\n", postfix = "\n")) } // the record must never make the app fail
        }
    }

    /** The kind of an error: its class and the class of its cause, with the kind of trouble. */
    fun reason(x: Throwable): String {
        val names = generateSequence(x) { it.cause }.take(2).map { it.javaClass.simpleName.ifEmpty { "Error" } }.filter { SAFE.matches(it) }.toList()
        val t = Trouble.of(x)?.name?.lowercase()
        return (names.ifEmpty { listOf("Error") } + listOfNotNull(t)).joinToString(" ")
    }

    fun lines(): List<String> = synchronized(lock) { kept.toList() }

    /** The record as a person reads it: newest first, each kind in words. */
    fun readable(): List<String> = lines().reversed().map { l ->
        val p = l.split(' ', limit = 3)
        val k = Kind.entries.firstOrNull { it.name == p.getOrNull(1) }
        listOfNotNull(p[0].replace('T', ' ').removeSuffix("Z") + " UTC", k?.words ?: p.getOrNull(1), p.getOrNull(2)?.let { "($it)" }).joinToString("  ")
    }

    fun clear() = synchronized(lock) { kept.clear(); runCatching { file?.delete() } }

    private val SAFE = Regex("[A-Za-z][A-Za-z0-9]{0,60}")
    private val LINE = Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ [A-Z_]+( [A-Za-z0-9]+)*""")
    private fun wellFormed(l: String) = LINE.matches(l)

    /** The kinds that [Engine.fault] is called with in the code. */
    internal fun kindOf(what: String): Kind = when (what) {
        "message skipped" -> Kind.MESSAGE_SKIPPED
        "sending stopped" -> Kind.SENDING_STOPPED
        "chats of a linked phone", "chats of a linked phone wait" -> Kind.LINKED_PHONE
        "copying files" -> Kind.FILES_NOT_COPIED
        "Chosen folder" -> Kind.BACKUP_FAILED
        "upkeep" -> Kind.UPKEEP_FAILED
        else -> Kind.OTHER
    }
}

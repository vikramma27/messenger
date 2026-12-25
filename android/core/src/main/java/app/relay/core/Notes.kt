package app.relay.core

/** Notes to oneself: an ordinary chat with one member, seen as a collection. */
object Notes {
    /** A note that is done carries this sign of its writer, so that every own device knows it, also one with an older app. */
    const val DONE = "\u2705"

    /** What [Dao.notesPage] shows. */
    const val ALL = 0; const val OPEN = 1; const val DONE_ONLY = 2; const val PINNED = 3
    const val WORDS = 10; const val LINKS = 11; const val LOOKS = 12; const val SOUNDS = 13; const val FILES = 14; const val CARDS = 15
    const val TAGGED = 20

    /** So many notes with one tag are shown at most: a query takes no more names than this on old Android versions. */
    const val MOST = 900

    private val WEB = Regex("http.*://", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    fun link(body: String) = WEB.containsMatchIn(body)

    /** `#word`: letters of every script with their signs, digits and _, not a number alone and not the end of an address. */
    val TAG = Regex("""(?<![\p{L}\p{M}\p{N}_/&#])#(?=[\p{N}_]*[\p{L}])[\p{L}\p{M}\p{N}_]{1,40}""")
    fun tags(body: String): List<String> = if ('#' !in body) emptyList() else TAG.findAll(body).map { it.value.drop(1).lowercase() }.toList()
}

/** One note, as much of it as the cloth needs. [tagged]: the whole words, only where a # is in them. */
data class NoteRow(val guid: String, val at: Long, val kind: Int, val start: String, val tagged: String, val link: Boolean, val file: Int, val pinned: Boolean, val done: Boolean) {
    val tags: List<String> get() = Notes.tags(tagged)

    /** The same choice as in [Dao.notesPage]. */
    fun fits(what: Int, tag: String): Boolean = when (what) {
        Notes.ALL -> true; Notes.OPEN -> !done; Notes.DONE_ONLY -> done; Notes.PINNED -> pinned; Notes.TAGGED -> tag in tags
        Notes.WORDS -> file < 0 && kind == MessageKind.TEXT && !link
        Notes.LINKS -> file < 0 && kind == MessageKind.TEXT && link
        Notes.LOOKS -> file == FileKind.IMAGE || file == FileKind.VIDEO || file == FileKind.STICKER
        Notes.SOUNDS -> file == FileKind.VOICE || file == FileKind.AUDIO
        Notes.FILES -> file == FileKind.FILE
        Notes.CARDS -> file < 0 && kind != MessageKind.TEXT
        else -> false
    }
}

package app.relay.ui

import java.util.concurrent.ConcurrentHashMap

/**
 * Words that were sent, but are no message yet: the picture of their link is still on its way, or a message before them waits for its own.
 * Until they are written they stand in front of the draft of their chat, so an app that is ended in between loses nothing.
 */
class OnTheWay {
    private val all = ConcurrentHashMap<String, List<String>>()

    fun put(chat: String, words: String) { all.compute(chat) { _, was -> was.orEmpty() + words } }
    fun drop(chat: String, words: String) { all.compute(chat) { _, was -> (was.orEmpty() - words).ifEmpty { null } } }

    /** What is kept for the chat: the words on their way, then what stands in the field. */
    fun with(chat: String, field: String) = (all[chat].orEmpty() + field).filter(String::isNotEmpty).joinToString("\n")

    /** The other way round, for a page that opens and a list that is looked at while they go. */
    fun without(chat: String, kept: String) = all[chat].orEmpty().fold(kept, ::less)

    companion object {
        /** [kept] without [words] at its beginning; what does not begin with them stays as it is. */
        fun less(kept: String, words: String) = if (kept.startsWith(words)) kept.removePrefix(words).removePrefix("\n").ifBlank { "" } else kept
    }
}

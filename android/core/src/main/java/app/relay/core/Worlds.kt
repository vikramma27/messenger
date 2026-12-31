package app.relay.core

import kotlinx.serialization.Serializable

/**
 * Something to open and go on with, sent in a chat: a sky, a garden, a place in history, a countdown. [seed] is all that is needed to begin with the same
 * on another phone; only the page of its [kind] can read it. An older app shows the words of the message.
 */
@Serializable data class WorldCard(val kind: String, val title: String, val seed: String) {
    /** As another phone sent it. What stands in [seed] is checked once more by the page that opens it. */
    internal fun safe(): WorldCard? = takeIf { kind in KINDS && title.isNotBlank() && title.length <= TITLE && seed.length <= SEED && seed.all { it >= ' ' } }
    companion object {
        const val GRAVITY = "gravity"; const val GARDEN = "garden"; const val ATLAS = "atlas"; const val THREAD = "thread"
        val KINDS = setOf(GRAVITY, GARDEN, ATLAS, THREAD)
        const val TITLE = 80; const val SEED = 6_000
        /** So it stands in what a message carries. */ const val MARK = "\"world\":{"; /** A countdown stays where messages disappear, and says nothing about its chat. */ internal const val STAYS = "\"world\":{\"kind\":\"thread\""
    }
}
fun Message.world(): WorldCard? = if (kind != MessageKind.TEXT || WorldCard.MARK !in extra) null else runCatching { json.decodeFromString(Extra.serializer(), extra).world }.getOrNull()

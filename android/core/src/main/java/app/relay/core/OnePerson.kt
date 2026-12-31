package app.relay.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * A status for exactly one person. Whom it is for stands beside the status, in Kv, and goes with it. Nobody else gets the status, nor the
 * word that it was deleted: a message about something one never had would tell that there was something.
 */
object OnePerson {
    /** Under this name and that of the status: the person it is for. */
    const val KEY = "storyFor/"
    /** Every status on this phone that is for one person alone, and for whom; what others put up for this person names this person. */
    fun flow(e: Engine): Flow<Map<String, String>> = e.dao.kvStartingFlow(KEY).map { all -> all.associate { it.k.removePrefix(KEY) to it.v.decodeToString() } }.distinctUntilChanged()
}

fun Tx.onlyFor(story: String): String? = kv(OnePerson.KEY + story)?.decodeToString()
fun Tx.onlyFor(story: String, who: String) = put(Kv(OnePerson.KEY + story, who.encodeToByteArray()))

/** [who] is blocked or no contact any more: what was put up for them alone is taken back. It is for nobody now. */
internal fun Tx.takeBackFrom(who: String, e: Engine) = kvStarting(OnePerson.KEY).filter { it.v.decodeToString() == who }.forEach { x ->
    val s = story(x.k.removePrefix(OnePerson.KEY))
    if (s == null) dropKv(x.k) else if (s.who == e.need().id) with(e.chats) { takeBack(s) }
}

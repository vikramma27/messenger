package app.relay.work

import android.content.Context
import app.relay.R
import app.relay.core.Engine
import app.relay.core.Preview
import app.relay.graph

/** "It is your turn" in a word chain: once a day at most, by day, and only where notifications may be shown. Until then nothing is counted as said. */
internal object PlayBells {
    private fun can(c: Context, e: Engine) = e.me.value != null && e.settings.value.notify && c.graph.notifier.allowed(Notifier.REMIND)
    suspend fun next(c: Context, e: Engine): Long? = if (can(c, e)) e.plays.next(System.currentTimeMillis()) else null
    suspend fun ring(c: Context, e: Engine) {
        if (!can(c, e)) return
        val b = e.plays.due(System.currentTimeMillis()) ?: return
        val (who, hidden) = e.tx { contact(b.chat)?.shown to (chat(b.chat)?.locked != false) }
        val nameless = hidden || e.settings.value.preview == Preview.NOTHING; val word = b.read().words.last().text
        c.graph.notifier.let { n -> n.post("n-chain-${b.chat}", n.base(Notifier.REMIND, "Your word chain waits for you", if (nameless) "" else if (e.settings.value.preview == Preview.ALL) "The last word of $who is “$word”. No hurry." else "With $who. No hurry.",
            open = if (hidden) "home" else "chain/${b.chat}/${b.id}", shown = "Your word chain waits for you", sign = R.drawable.ic_link)) }
    }
}

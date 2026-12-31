package app.relay.work

import android.content.Context
import app.relay.R
import app.relay.core.ChatKind
import app.relay.core.Engine
import app.relay.core.Knotted
import app.relay.core.Preview
import app.relay.graph
import app.relay.ui.shown
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** "A knot can be opened", at the hour the maker chose: quiet, one for each chat, and as much of it as notifications may show. */
internal object ThreadBells {
    private fun tag(chat: String) = "n-knot-$chat"
    private fun can(c: Context, e: Engine) = e.me.value != null && e.settings.value.notify && c.graph.notifier.allowed(Notifier.QUIET)

    /** One by one: the alarm and the key that came can both ask at the same moment. */
    private val turn = Mutex()
    suspend fun ring(c: Context, e: Engine) = turn.withLock {
        if (!can(c, e)) return@withLock // nothing is counted as told
        e.threads.bells { b, n -> tell(c, e, b.chat, b.id, "A knot can be opened", "A knot of a countdown can be opened") { where, all -> if (all) "“${b.title}”, $where" else where.replaceFirstChar(Char::uppercase) }; n >= 0 }
    }

    /** What happened: a knot is ready, or was opened on another phone; or somebody answered. */
    suspend fun heard(c: Context, e: Engine, x: Knotted) {
        if (x.what == Knotted.DUE) { if (e.me.value?.let { me -> e.threads.of(x.chat, x.id)?.ready(e.now(), me.id)?.isEmpty() } != false) c.graph.notifier.drop(tag(x.chat)); return ring(c, e) }
        if (!can(c, e)) return
        val who = e.tx { contact(x.who)?.shown } ?: return
        tell(c, e, x.chat, x.id, "$who has answered in your countdown", "Somebody has answered in your countdown") { where, _ -> where.replaceFirstChar(Char::uppercase) }
    }

    private suspend fun tell(c: Context, e: Engine, chat: String, id: String, title: String, bare: String, text: (where: String, all: Boolean) -> String) {
        val n = c.graph.notifier; val s = e.settings.value; if (n.onScreen(e, chat)) return
        val (x, name) = e.tx { chat(chat) to (contact(chat)?.shown) }; if (x == null || x.mutedUntil > System.currentTimeMillis()) return
        val nameless = x.locked || s.preview == Preview.NOTHING; val where = when (x.kind) { ChatKind.SELF -> "in your notes"; ChatKind.GROUP -> "in ${x.title}"; else -> "in the chat with ${name ?: "your contact"}" }
        n.show(tag(chat), n.base(Notifier.QUIET, if (nameless) bare else title, if (nameless) "" else text(where, s.preview == Preview.ALL), open = if (x.locked) "home" else "thread/$chat/$id", shown = bare, sign = R.drawable.ic_schedule).apply { if (nameless) extras.putBoolean(Notifier.NAMELESS, true) })
        if (!x.locked && e.tx { chat(chat) }?.locked == true) n.bare(e, chat) // hidden while this was made up
    }
}

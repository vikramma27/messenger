package app.relay.worlds

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Engine
import app.relay.core.KnotIs
import app.relay.core.ThreadBook
import app.relay.ui.Button
import app.relay.ui.Dyed
import app.relay.ui.Glyph
import app.relay.ui.Line
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Page
import app.relay.ui.Say
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.glow
import app.relay.ui.rememberNow
import java.time.Instant
import java.time.ZoneId
import java.util.WeakHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

/** Under the name of the chat while a countdown runs: the time to its next knot, and the way to it. */
@Composable
internal fun ThreadStrip(chat: String) {
    val e = LocalActs.current.engine; val nav = LocalNav.current; val me = e.me.collectAsStateWithLifecycle().value?.id.orEmpty(); val all by remember(chat) { e.threads.booksFlow(chat) }.collectAsStateWithLifecycle(emptyList()); if (all.isEmpty()) return
    val now = rememberNow(15_000); val runs = all.filter { it.runs(now, me) }; val b = runs.minByOrNull { if (it.ready(now, me).isNotEmpty()) 0L else it.next(now)?.let { n -> it.times[n] } ?: Long.MAX_VALUE } ?: return
    val ready = b.ready(now, me).isNotEmpty(); if (!ready && b.next(now) == null) return
    Dyed(b.looks().color) {
        Row(Modifier.fillMaxWidth().background(Ui.dye.tint).clickable(onClickLabel = "Open the countdown", role = Role.Button) { nav.go(Page.Thread(chat, b.id)) }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val dye = Ui.dye; Canvas(Modifier.size(20.dp)) { tied(Offset(size.width / 2, size.height / 2), if (ready) KnotIs.READY else KnotIs.WAITS, dye.solid, dye.solid, dye.tint, 5.5.dp.toPx()) }
            Column(Modifier.weight(1f)) { Say(b.title, Type.label, lines = 1); Say(threadState(b, now, me) + (if (runs.size > 1) ", and ${runs.size - 1} more" else ""), Type.caption, color = Ui.c.text2, lines = 2) }
            Glyph(R.drawable.ic_chevron_right, size = 20.dp, tint = Ui.c.text2)
        }
        Line()
    }
}

// ---- the list of chats: one look for all of them, once a minute while the list is in sight

private val opening = WeakHashMap<Engine, StateFlow<Set<String>>>()
private fun openingOf(e: Engine) = synchronized(opening) {
    opening.getOrPut(e) { combine(flow { while (true) { emit(Unit); delay(60_000) } }, e.threads.booksFlow()) { _, all -> val me = e.me.value?.id.orEmpty(); val now = e.now(); all.filter { today(it, now, me) }.map { it.chat }.toSet() }.distinctUntilChanged().stateIn(e.scope, SharingStarted.WhileSubscribed(5_000), emptySet()) }
}
/** A knot can be opened, or one opens later on this day of the calendar here. */
internal fun today(b: ThreadBook, now: Long, me: String, zone: ZoneId = ZoneId.systemDefault()): Boolean {
    if (b.draft) return false; if (b.runs(now, me) && b.ready(now, me).isNotEmpty()) return true; if (b.stopped > 0) return false
    val d = Instant.ofEpochMilli(now).atZone(zone).toLocalDate(); return b.knots.any { (n, k) -> k.opened == 0L && !b.dead(n) && Instant.ofEpochMilli(b.times[n]).atZone(zone).toLocalDate() == d }
}
@Composable internal fun opensToday(chat: String): Boolean { val e = LocalActs.current.engine; val all by remember(e) { openingOf(e) }.collectAsStateWithLifecycle(); return chat in all }
/** The light of a knot round the face of a chat. It stands still. */
@Composable internal fun Modifier.knotLight(chat: String, dye: Color): Modifier = if (!opensToday(chat)) this else semantics { stateDescription = "A knot of a countdown opens today" }.glow(true, dye)

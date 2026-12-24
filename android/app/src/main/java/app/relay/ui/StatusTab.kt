package app.relay.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.StoryGroup

/** Everybody's status, and this person's own: what is new, what was seen, and the way to put up something. */
@Composable
fun StatusTab() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val now = rememberNow(60_000)
    val all by produceState<List<StoryGroup>?>(null, now / 60_000) { a.dao.storyGroupsFlow(now).collect { value = it } }
    val me by a.engine.me.collectAsStateWithLifecycle()
    val mine = all?.find { it.contact.id == me?.id }
    val (new, seen) = all.orEmpty().filter { it.contact.id != me?.id }.partition { it.fresh > 0 }
    val list = rememberLazyListState()
    val lifted by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 } }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            HomeBar("Status", lifted)
            ConnectionBanner()
            LazyColumn(Modifier.weight(1f), list, PaddingValues(bottom = 160.dp)) {
                item("me") {
                    if (mine != null) Person(mine, "My status", me?.picture) { nav.go(Page.Status(mine.contact.id)) }
                    else Item("My status", "Add a photo, a video or some words. They disappear after 24 hours.", R.drawable.ic_add) { nav.go(Page.NewStatus(false)) }
                }
                if (new.isNotEmpty()) item("new") { Section("New") }
                items(new, { it.contact.id }) { g -> Person(g, g.contact.shown, g.contact.avatar, Modifier.animateItem()) { nav.go(Page.Status(g.contact.id)) } }
                if (seen.isNotEmpty()) item("seen") { Section("Seen") }
                items(seen, { it.contact.id }) { g -> Person(g, g.contact.shown, g.contact.avatar, Modifier.animateItem()) { nav.go(Page.Status(g.contact.id)) } }
                if (all != null && new.isEmpty() && seen.isEmpty()) item("none") { Empty("Nothing from your contacts yet", "What they put up appears here for 24 hours.") }
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            IconBtn(R.drawable.ic_edit, "Write a status") { nav.go(Page.NewStatus(false)) }
            Fab(R.drawable.ic_photo_camera, "Photo or video status") { nav.go(Page.NewStatus(true)) }
        }
    }
}

/** One person: the ring has a part for each thing put up, coloured while something in it is new. */
@Composable
private fun Person(g: StoryGroup, name: String, picture: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = LocalContext.current
    val color = if (g.fresh > 0) dyeOf(g.contact.id).solid else Ui.c.lineStrong
    Item(name, moment(c, g.latest) + if (g.count > 1) " · ${g.count}" else "", modifier = modifier, onClick = onClick, end = {
        Box(Modifier.drawBehind {
            val w = 2.4.dp.toPx(); val r = size.minDimension / 2 - w / 2; val gap = if (g.count > 1) 12f else 0f; val part = 360f / g.count
            for (i in 0 until g.count) drawArc(color, -90f + i * part + gap / 2, part - gap, false, Offset(center.x - r, center.y - r), Size(r * 2, r * 2), style = Stroke(w, cap = StrokeCap.Round))
        }.padding(5.dp)) { Avatar(g.contact.id, name, picture, 46.dp) }
    })
}

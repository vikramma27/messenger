package app.relay.worlds

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Atlas
import app.relay.core.AtlasCard
import app.relay.core.AtlasFinds
import app.relay.core.AtlasTrail
import app.relay.core.Cities
import app.relay.core.City
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Chip
import app.relay.ui.Field
import app.relay.ui.IconBtn
import app.relay.ui.Item
import app.relay.ui.LocalActs
import app.relay.ui.Palette
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Type
import app.relay.ui.Ui
import kotlin.math.abs
import kotlin.math.max

/** The finds that are in sight now, as small lights. Filled anew while drawing, without making anything. */
internal class AtlasGlow {
    val id = IntArray(MOST); val x = FloatArray(MOST); val y = FloatArray(MOST); val near = FloatArray(MOST); var n = 0
    /** From far away only what is known in many languages; the closer one comes, the more there is. */
    fun look(d: AtlasDesk, all: AtlasFinds?, dp: Float, hidden: Boolean) {
        n = 0; if (hidden || all == null) return
        val b = d.ball(); val least = when { d.span > 110f -> 40; d.span > 60f -> 22; d.span > 34f -> 12; d.span > 18f -> 6; else -> 0 }; val reach = REACH
        var i = all.from(d.place - reach); val rim = 6 * dp
        while (i < all.size && all.at[i] <= d.place + reach) {
            if ((all.known(i) >= least || i == d.find) && b.seen(all.lon[i], all.y[i]) && b.front > 0.3f && b.x > -rim && b.y > -rim && b.x < d.wide + rim && b.y < d.high + rim) {
                // When there are more than can be drawn, a later one takes the place of an earlier one, in turn.
                val k = if (n < MOST) n++ else i % MOST; id[k] = i; x[k] = b.x; y[k] = b.y; near[k] = 1f - (abs(all.at[i] - d.place) / reach).let { it * it }
            }
            i++
        }
    }
    fun hit(p: Offset, dp: Float): Int { var best = -1; var far = 22 * dp; for (i in 0 until n) { val d = (Offset(x[i], y[i]) - p).getDistance(); if (d < far) { far = d; best = id[i] } }; return best }
    companion object { const val MOST = 700; const val REACH = 26f }
}

@Composable
internal fun AtlasLights(d: AtlasDesk, glow: AtlasGlow, c: Palette, dp: Float, hidden: Boolean) = Canvas(Modifier.fillMaxSize()) {
    val all = d.finds; glow.look(d, all, dp, hidden); if (all == null) return@Canvas
    for (k in 0 until glow.n) { val i = glow.id[k]; val at = Offset(glow.x[k], glow.y[k]); val on = i == d.find; val a = if (on) 1f else 0.25f + 0.75f * glow.near[k]; val dye = c.dyes[dyeFor(all.kind(i))].solid
        val r = dp * (if (on) 7f else 2.1f + minOf(1.6f, all.known(i) / 60f)); drawCircle(c.surface, r + 1.2f * dp, at, alpha = a * 0.85f)
        // What was read already is a ring; what is new is full.
        if (all.id(i) in d.trail.finds && !on) drawCircle(dye, r, at, alpha = a, style = androidx.compose.ui.graphics.drawscope.Stroke(1.2f * dp)) else drawCircle(dye, r, at, alpha = a)
        if (on && d.covered > 0f) drawLine(dye, at, Offset(size.width / 2, size.height - d.covered), 1.6f * dp) else if (on && d.aside > 0f) drawLine(dye, at, Offset(size.width - d.aside, at.y), 1.6f * dp) }
}

/** A find, opened: less than a card, and it says so. From here one goes on to what lies around it. */
@Composable
internal fun AtlasFindPanel(d: AtlasDesk, i: Int, modifier: Modifier, onAround: () -> Unit, onClose: () -> Unit) {
    val all = d.finds ?: return; val open = LocalUriHandler.current; val a = LocalActs.current; val scroll = remember(i) { androidx.compose.foundation.ScrollState(0) }
    val cards = remember(i) { nearCards(d.atlas, all.lat[i], all.lon[i], 250f).sortedBy { abs(it.at - all.at[i]) }.take(2) }
    Column(modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            AtlasKnot(all.kind(i), 20); Say(all.date(i), Type.labelSmall, Modifier.weight(1f), Ui.c.text2); IconBtn(R.drawable.ic_close, "Close the find", onClick = onClose)
        }
        Column(Modifier.verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
            Say(all.title(i), Type.titleSmall, Modifier.semantics { heading() }); all.about(i).takeIf { it.isNotEmpty() }?.let { Say(it.replaceFirstChar(Char::uppercase), Type.body) }
            Say("From an open collection, not checked by us", Type.caption, color = Ui.c.text2)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button("Around here", kind = Btn.TONAL, small = true, icon = R.drawable.ic_my_location, onClick = onAround)
                Button("Read on", kind = Btn.TONAL, small = true, icon = R.drawable.ic_open_in_new) { runCatching { open.openUri(all.page(i)) }.onFailure { a.say("This phone has no app for opening web pages.") } }
            }
            cards.forEach { n -> AtlasNear(n, "Told nearby") { d.show(n) } }
        }
    }
}

internal fun nearCards(all: Atlas, lat: Float, lon: Float, km: Float): List<AtlasCard> { val long = kotlin.math.cos(Math.toRadians(lat.toDouble())).toFloat(); return all.cards.filter { kotlin.math.hypot(it.lat - lat, away(it.lon, lon) * long) * 111.2f <= km } }

@Composable
internal fun AtlasFindRow(all: AtlasFinds, i: Int, read: Boolean, onOpen: () -> Unit) =
    Item(all.title(i), all.date(i) + all.about(i).let { if (it.isEmpty()) "" else " · $it" } + if (read) " · read" else "", front = { Box(Modifier.size(24.dp), Alignment.Center) { AtlasKnot(all.kind(i), 18) } }, onClick = onOpen)

/** What happened around one place, from the oldest time until now; what was not read yet can stand alone. [town]: null while none was chosen. */
@Composable
internal fun AtlasAround(d: AtlasDesk, name: String?, lat: Float, lon: Float, onTown: ((City) -> Unit)?, onClose: () -> Unit) = Sheet(onClose) {
    val finds = d.finds; var q by rememberSaveable { mutableStateOf("") }; var choosing by rememberSaveable { mutableStateOf(name == null) }; var fresh by rememberSaveable { mutableStateOf(false) }; var km by rememberSaveable { mutableStateOf(60) }
    if (choosing && onTown != null) {
        Say("Which town is yours?", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 6.dp).semantics { heading() }); Say("It is kept only on this phone. You see what happened around it in five thousand years.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Field(q, { q = it.take(40) }, "Town", hint = "A town or a country") }
        val towns = remember(q) { Cities.find(q, java.time.ZoneId.systemDefault().id).take(30) }
        if (towns.isEmpty()) Say("This town is not in the list. Choose a larger one nearby.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
        LazyColumn(Modifier.heightIn(max = 420.dp)) { items(towns) { t -> Item(t.name, t.land, R.drawable.ic_location_on) { choosing = false; q = ""; onTown(t) } } }
    } else {
        val told = remember(lat, lon, km) { nearCards(d.atlas, lat, lon, max(km, 120).toFloat()) }; val lights = remember(lat, lon, km, finds) { finds?.near(lat, lon, km.toFloat(), 400).orEmpty() }
        val t = d.trail; val rows = remember(told, lights, fresh, t) { (told.filter { !fresh || it.id !in t.cards }.map { it.year to it as Any } + lights.filter { !fresh || finds!!.id(it) !in t.finds }.map { finds!!.year(it) to it as Any }).sortedBy { it.first } }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Say("Around ${name ?: "here"}", Type.title, Modifier.weight(1f).semantics { heading() }); if (onTown != null) Button("Another town", kind = Btn.TEXT, small = true) { choosing = true } }
        val left = told.count { it.id !in t.cards } + lights.count { finds!!.id(it) !in t.finds }; Say("${told.size + lights.size} moments, $left of them new to you", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { listOf(25, 60, 150).forEach { n -> Chip("$n km", km == n) { km = n } }; Chip("Only new ones", fresh) { fresh = !fresh } }
        if (rows.isEmpty()) Say(if (fresh) "You have read everything here. Look a little further." else "Nothing in the atlas lies so near. Look a little further.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
        LazyColumn(Modifier.heightIn(max = 460.dp)) { items(rows) { (_, r) -> if (r is AtlasCard) AtlasRow(r, r.id in t.cards) { onClose(); d.show(r) } else AtlasFindRow(finds!!, r as Int, finds.id(r) in t.finds) { onClose(); d.show(r) } } }
    }
}

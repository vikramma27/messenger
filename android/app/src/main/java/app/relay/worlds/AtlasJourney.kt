package app.relay.worlds

import android.media.AudioAttributes
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Atlas
import app.relay.core.AtlasFinds
import app.relay.core.AtlasJourney
import app.relay.core.AtlasTime
import app.relay.core.AtlasTrail
import app.relay.ui.Ask
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.IconBtn
import app.relay.ui.Item
import app.relay.ui.Palette
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.work.Mouth
import app.relay.work.PhoneMouth
import kotlin.math.max
import kotlinx.coroutines.delay

/** Who reads a journey out: the phone's own voice, as loud as music. Tests put a silent one in. */
internal object AtlasVoice { var make: (Context) -> Mouth = { PhoneMouth(it, AudioAttributes.USAGE_MEDIA) } }

@Composable
internal fun AtlasJourneys(d: AtlasDesk, onClose: () -> Unit, onGo: (AtlasJourney, Int) -> Unit) = Sheet(onClose) {
    Say("Journeys", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 6.dp).semantics { heading() }); Say("A thread is sewn from place to place, and at each halt something is told.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    d.atlas.journeys.forEach { j -> val at = d.trail.journeys[j.id] ?: -1; val last = j.stops.size - 1
        Item(j.title, j.about + " " + when { at < 0 -> "${j.stops.size} halts"; at >= last -> "${j.stops.size} halts, done"; else -> "You are at halt ${at + 1} of ${j.stops.size}" }, front = { AtlasSpool(j.dye, (at + 1f) / j.stops.size) }) { onGo(j, if (at in 0 until last) at else 0) } }
}

/** A small spool: as full as the journey is far. */
@Composable
private fun AtlasSpool(dye: Int, share: Float) { val c = Ui.c; val d = c.dyes[dye]
    Canvas(Modifier.padding(2.dp).then(Modifier.height(28.dp)).then(Modifier.padding(horizontal = 12.dp))) { val r = size.height / 2; drawCircle(d.tint, r, center); drawArc(d.solid, -90f, 360f * share.coerceIn(0f, 1f), false, Offset(center.x - r * 0.78f, center.y - r * 0.78f), Size(r * 1.56f, r * 1.56f), style = Stroke(r * 0.3f, cap = StrokeCap.Round)); drawCircle(d.solid, r * 0.32f, center) } }

/** One halt of a journey. It goes on by itself when it was read out or long enough to be read, until somebody lets it stand. */
@Composable
internal fun AtlasJourneyPanel(d: AtlasDesk, j: AtlasJourney, at: Int, modifier: Modifier, onAt: (Int) -> Unit, onClose: () -> Unit) {
    val s = j.stops[at]; val last = at == j.stops.size - 1; val context = LocalContext.current; val mouth = remember { AtlasVoice.make(context) }
    var goes by rememberSaveable(j.id) { mutableStateOf(true) }; var aloud by rememberSaveable { mutableStateOf(false) }; val scroll = remember(j, at) { androidx.compose.foundation.ScrollState(0) }; val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    LaunchedEffect(j, at) { d.visit(j, at) }
    LaunchedEffect(j, at, goes, aloud) { if (!goes) return@LaunchedEffect; delay(1_200)
        val before = System.currentTimeMillis(); if (aloud) mouth.say("${s.card.title}. ${s.told}"); delay((readingTime(s.told) - if (aloud) System.currentTimeMillis() - before else 0).coerceAtLeast(900)); if (!last) onAt(at + 1) else goes = false }
    androidx.compose.runtime.DisposableEffect(mouth) { onDispose { mouth.stop() } }
    Column(modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Say("${j.title} · ${at + 1} of ${j.stops.size}", Type.labelSmall, Modifier.weight(1f), Ui.c.text2, lines = 2)
            IconBtn(if (aloud) R.drawable.ic_volume_up else R.drawable.ic_volume_off, if (aloud) "Do not read it out" else "Read it out") { aloud = !aloud; if (!aloud) mouth.stop() }; IconBtn(R.drawable.ic_close, "End the journey", onClick = onClose)
        }
        Column(Modifier.weight(1f, false).verticalScroll(scroll).padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp)) {
            if (!large) AtlasScene(s.card, Modifier.clip(Shape.m))
            Say(s.card.title, if (large) Type.titleSmall else Type.title, Modifier.semantics { heading() }); Say("${s.card.date} · ${s.card.place}", Type.labelSmall, color = Ui.c.text2); Say(s.told, Type.body)
            if (last) Say("This is the end of the thread.", Type.label, color = Ui.c.text2)
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_chevron_right, "The halt before", Modifier.rotate(180f), enabled = at > 0) { onAt(at - 1) }
            IconBtn(if (goes) R.drawable.ic_pause else R.drawable.ic_play_arrow, if (goes) "Wait here" else "Go on by itself") { goes = !goes; if (!goes) mouth.stop() else if (last) onAt(0) }
            Button("The whole card", kind = Btn.TEXT, small = true) { onClose(); d.show(s.card) }
            IconBtn(R.drawable.ic_chevron_right, "The next halt", enabled = !last) { onAt(at + 1) }
        }
    }
}
/** So long somebody needs who reads calmly. */
internal fun readingTime(s: String): Long = 2_500L + s.length * 62L

/** The thread of a journey: sewn up to where one is, and only marked from there on. */
@Composable
internal fun AtlasThread(d: AtlasDesk, c: Palette, dp: Float) {
    val j = d.journey ?: return; val path = remember { Path() }; val dye = c.dyes[j.dye].solid; val sewn = remember(dp) { Stroke(3.2f * dp, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f * dp, 5f * dp))) }; val marked = remember(dp) { Stroke(1.3f * dp, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f * dp, 6f * dp))) }; val under = remember(dp) { Stroke(6f * dp, cap = StrokeCap.Round) }
    val come = androidx.compose.animation.core.animateFloatAsState(d.halt.toFloat(), if (Ui.still) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(1_500), label = "thread")
    Canvas(Modifier.fillMaxSize()) {
        val b = d.ball(); val far = come.value
        fun leg(i: Int, share: Float, style: Stroke, color: androidx.compose.ui.graphics.Color, alpha: Float) {
            val p = j.stops[i].card; val q = j.stops[i + 1].card; var dx = q.x - p.x; if (dx > 180f) dx -= 360f else if (dx < -180f) dx += 360f; val dy = q.y - p.y; val bow = 0.12f; path.rewind(); var on = false; val n = (24 * share).toInt().coerceAtLeast(1)
            for (k in 0..n) { val t = share * k / n; val up = bow * 4 * t * (1 - t); if (b.seen(p.x + dx * t + dy * up, p.y + dy * t - kotlin.math.abs(dx) * up)) { if (on) path.lineTo(b.x, b.y) else path.moveTo(b.x, b.y); on = true } else on = false }
            drawPath(path, color, alpha = alpha, style = style)
        }
        for (i in 0 until j.stops.size - 1) { leg(i, 1f, marked, c.text2, 0.7f); val share = (far - i).coerceIn(0f, 1f); if (share > 0f) { leg(i, share, under, c.surface, 0.55f); leg(i, share, sewn, dye, 1f) } }
        for (i in j.stops.indices) { val s = j.stops[i].card; if (i != d.halt && b.seen(s.x, s.y)) { drawCircle(c.surface, 5f * dp, Offset(b.x, b.y)); if (i <= far) drawCircle(dye, 3.6f * dp, Offset(b.x, b.y)) else drawCircle(dye, 3.6f * dp, Offset(b.x, b.y), style = Stroke(1.2f * dp)) } }
        j.stops.getOrNull(d.halt)?.card?.let { s -> if (b.seen(s.x, s.y)) { val at = Offset(b.x, b.y); if (d.covered > 0f) drawLine(dye, at, Offset(size.width / 2, size.height - d.covered), 2 * dp, StrokeCap.Round); knot(at, 13 * dp, dye, c, 1f, Stroke(2.1f * dp, cap = StrokeCap.Round), dp) } }
    }
}

/** What was opened so far, woven into one cloth: each row a part of the world, from the oldest time at the left until today at the right. */
@Composable
internal fun AtlasTravels(d: AtlasDesk, onClose: () -> Unit, onEmpty: () -> Unit, onNext: () -> Unit) = Sheet(onClose) {
    val t = d.trail; val all = d.atlas; val finds = d.finds; var ask by rememberSaveable { mutableStateOf(false) }; val c = Ui.c; val parts = Atlas.REGIONS.keys.toList()
    val cards = remember(t) { all.cards.filter { it.id in t.cards } }; val lights = remember(t, finds) { if (finds == null) emptyList() else (0 until finds.size).filter { finds.id(it) in t.finds } }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp)) {
        Say("Your travels", Type.title, Modifier.semantics { heading() }); Say("Each thing you opened is a stitch. The cloth is kept only on this phone.", Type.body, color = c.text2)
        Canvas(Modifier.fillMaxWidth().height(190.dp).clip(Shape.m).semantics { contentDescription = "The cloth of your travels: ${cards.size} of ${all.cards.size} cards and ${lights.size} finds" }) {
            drawRect(c.surface2); val end = AtlasTime.place(AtlasTime.last().toFloat()); val row = size.height / parts.size; val dp = density
            for (i in 1 until parts.size) drawLine(c.line, Offset(0f, row * i), Offset(size.width, row * i), dp)
            fun stitch(at: Float, line: Int, lift: Float, kind: Char, long: Float) { val x = 6 * dp + (size.width - 12 * dp) * at / end; val y = row * (line + 0.5f + lift); drawRoundRect(c.dyes[dyeFor(kind)].solid, Offset(x - 1.5f * dp, y - long / 2), Size(3f * dp, long), CornerRadius(1.5f * dp)) }
            for (q in lights) stitch(finds!!.at[q], parts.indexOf(partOf(finds, q)).coerceAtLeast(0), ((finds.id(q) % 5) - 2) * 0.12f, finds.kind(q), row * 0.22f)
            for (q in cards) stitch(q.at, parts.indexOf(q.region), 0f, q.kind, row * 0.72f)
        }
        Say("${cards.size} of ${all.cards.size} cards, ${lights.size} of ${finds?.size ?: 0} finds, ${all.journeys.count { (t.journeys[it.id] ?: -1) >= it.stops.size - 1 }} of ${all.journeys.size} journeys", Type.label)
        val least = Atlas.REGIONS.entries.maxByOrNull { (k, _) -> val n = all.cards.filter { it.region == k }; if (n.isEmpty()) 0f else n.count { it.id !in t.cards } / n.size.toFloat() }; if (cards.isNotEmpty() && least != null) Say("You have seen the least of: ${least.value}.", Type.body, color = c.text2)
        Button("Something I have not seen", icon = R.drawable.ic_casino, onClick = onNext)
        if (cards.isNotEmpty() || lights.isNotEmpty() || t.journeys.isNotEmpty()) Button("Empty the cloth", kind = Btn.TEXT, icon = R.drawable.ic_delete) { ask = true }
    }
    if (ask) Ask("Empty the cloth?", "Everything you opened counts as new again. Your town stays.", "Empty", danger = true, onNo = { ask = false }) { ask = false; onEmpty() }
}
/** To which part of the world a find belongs, roughly: only for its row in the cloth. */
internal fun partOf(f: AtlasFinds, i: Int): String { val a = f.lat[i]; val o = f.lon[i]
    return when { o < -30f -> "am"; a < -8f && o > 110f || o > 150f && a < 20f -> "oc"; a in 7.5f..13.6f && o in 76f..80.6f -> "ta"; a in 5f..36f && o in 67f..92f -> "in"; a < 24f && o in 92f..150f -> "se"; o > 92f -> "cn"; a < 31f && o < 34f || a < 14f && o < 52f -> "af"; o > 34f && a < 50f -> "me"; else -> "eu" } }

package app.relay.calls

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.ai.Tongue
import app.relay.ai.Tongues
import app.relay.ui.Ask
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Chip
import app.relay.ui.Glyph
import app.relay.ui.IconBtn
import app.relay.ui.Item
import app.relay.ui.LocalActs
import app.relay.ui.Motion
import app.relay.ui.Say
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.cloth
import app.relay.ui.forText
import app.relay.ui.size

/**
 * The captions are a band of cloth woven on at the top of the page. It takes its own room and everything else moves down for it: so it can lie over no
 * face, no button and no game. The same place says that the other person has captions on. Without either the page is as it always was.
 */
@Composable
fun Banded(c: Call?, content: @Composable () -> Unit) {
    val on = c != null && c.stage != Stage.OVER && c.stage != Stage.ASKING && (c.captions.step != Written.Step.OFF || c.readBy.isNotEmpty())
    Column(Modifier.fillMaxSize()) {
        if (on) Band(c)
        Box(Modifier.weight(1f).fillMaxWidth().then(if (on) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier), propagateMinConstraints = true) { content() }
    }
}

@Composable
private fun Band(c: Call) {
    val cloth = Ui.dye.cloth; val ink = Ui.dye.onCloth
    Column(
        Modifier.fillMaxWidth().then(if (Ui.still) Modifier else Modifier.animateContentSize(Motion.snappy(true))).cloth(cloth).drawWithContent {
            drawContent()
            // the selvedge: a dark cord with a light seam on it, where the band is sewn to the page
            val y = size.height - 2.5.dp.toPx()
            drawLine(Color.Black.copy(alpha = 0.35f), Offset(0f, y), Offset(size.width, y), 5.dp.toPx())
            drawLine(ink.copy(alpha = 0.85f), Offset(0f, y), Offset(size.width, y), 1.6.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())))
        }.statusBarsPadding().padding(bottom = 6.dp).testTag("caption-band"), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (c.captions.step != Written.Step.OFF) Words(c, ink)
        if (c.readBy.isNotEmpty()) Sign(c, ink)
    }
}

/** What they say. The place is as high as its lines from the start, so that nothing jumps while they speak; the newest words are always in it. */
@Composable
private fun Words(c: Call, ink: Color) {
    val a = LocalActs.current; val w = c.captions
    val lock by a.graph.lock.shown.collectAsStateWithLifecycle()
    val shut = c.shut || c.veiled || lock
    val d = LocalDensity.current
    val high = with(d) { LocalWindowInfo.current.containerSize.height.toDp() }
    val letter = if (w.tongue?.code == "ta") "\u0B85" else "A"; val style = Type.body.forText(letter) // Tamil stands in taller lines, also where an English word is among them
    val lines = if (high < 480.dp) 1 else if (high < 700.dp || d.fontScale > 1.5f || c.atTable != null) 2 else 3
    Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Say("${c.name} · ${w.tongue?.name.orEmpty()}, with mistakes", Type.caption, color = ink.copy(alpha = 0.85f), lines = 1)
            Box(Modifier.fillMaxWidth().clipToBounds()) {
                // Empty lines of the same letters give the height: so a line is there whole or not at all, in every script and size.
                Say(List(lines) { letter }.joinToString("\n"), style, Modifier.alpha(0f).clearAndSetSemantics { testTag = "caption-room" })
                val text = when {
                    shut -> "Unlock the phone to read the captions."
                    w.step == Written.Step.ASKS -> "Telling ${c.name} that captions are on…"
                    else -> w.text.ifEmpty { "Listening…" }
                }
                Say(text, style, Modifier.matchParentSize().wrapContentHeight(Alignment.Bottom, unbounded = true).testTag("caption-words"), ink.copy(alpha = if (shut || w.text.isEmpty()) 0.75f else 1f))
            }
        }
        IconBtn(R.drawable.ic_close, "Turn captions off", tint = ink) { a.graph.captions.stop(c) }
    }
    Box(Modifier.fillMaxWidth().height(12.dp)) { c.others.singleOrNull()?.let { VoiceThread(it.voice, filmDye(c.key), Color.White, Modifier.fillMaxWidth().height(12.dp), thick = 2.dp) } } // its place stays while they are silent
}

/** The other person has captions on: said as long as it is so. */
@Composable
private fun Sign(c: Call, ink: Color) = Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("caption-sign").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Glyph(R.drawable.ic_text_fields, size = 18.dp, tint = ink)
    Say("${if (c.veiled) c.name else c.readBy.joinToString(", ") { it.name }} has captions on: your words are written there and not kept.", Type.bodySmall, Modifier.weight(1f), ink)
}

/** The way to them in the menu of the call; none on a phone whose processor has no recogniser. */
@Composable
internal fun CaptionItem(c: Call, onTap: () -> Unit) {
    if (c.since == 0L || !LocalActs.current.graph.captions.can) return
    val on = c.captions.step != Written.Step.OFF
    Item(if (on) "Captions are on" else "Captions", if (on) "What ${c.name} says, as words on this phone" else "Read what the other person says. They are told.", R.drawable.ic_text_fields) { onTap(); c.captions.sheet = true }
}

@Composable
internal fun CaptionSheet(c: Call) {
    if (!c.captions.sheet) return
    val close = { c.captions.sheet = false }
    app.relay.ui.Sheet(close) {
        Say("Captions", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
        Say("What ${c.name} says stands as words at the top of your screen. This phone understands it alone, without the internet, and keeps nothing. ${c.name} sees the whole time that captions are on.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        Languages(c, close)
    }
}

@Composable
private fun Languages(c: Call, close: () -> Unit) {
    val a = LocalActs.current; val context = LocalContext.current; val all = a.graph.captions; val tongues = a.graph.tongues
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val coming by tongues.coming.collectAsStateWithLifecycle(); val turn by tongues.turn.collectAsStateWithLifecycle()
    val on = c.captions.step != Written.Step.OFF
    val t: Tongue = c.captions.tongue?.takeIf { on } ?: Tongues.of(s.callTongue)
    val here = remember(t, turn) { all.has(t) }
    var ask by remember { mutableStateOf(false) }
    if (!on) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { Tongues.ALL.forEach { x -> Chip(x.name, x.code == t.code) { a.run { engine.save { it.copy(callTongue = x.code) } } } } }
    Say(if (t.code == "ta") "Tamil has many errors: in our trials more than every fourth word was wrong. Take it as a help, and ask again when it matters." else "Expect mistakes, most of all with names, numbers and noise. Ask again when it matters.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), Ui.c.text)
    val why = if (on) null else all.why(c)
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        when {
            on -> Button("Turn captions off", Modifier.fillMaxWidth(), Btn.OUTLINE) { close(); all.stop(c) }
            why != null -> Say(why, Type.body, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text)
            coming != null -> Say("${t.name.takeIf { coming?.first == t.code } ?: "Another language"} is on its way, ${((coming?.second ?: 0f) * 100).toInt()} %. The call goes on.", Type.body, Modifier.padding(horizontal = 4.dp), Ui.c.text)
            !here -> Button("Get ${t.name}, ${size(context, t.size)}", Modifier.fillMaxWidth(), icon = R.drawable.ic_download) { ask = true }
            else -> Button("Turn captions on", Modifier.fillMaxWidth(), icon = R.drawable.ic_text_fields) { val no = all.start(c, t); if (no == null) close() else a.say(no) }
        }
    }
    if (ask) Ask("Download ${size(context, t.size)}?", "It is the open recogniser tinyASR, fetched once from GitHub. On mobile data it counts. It stays on this phone, and nothing of your calls goes there.", "Download", danger = false, onNo = { ask = false }) { ask = false; tongues.fetch(t) { a.fault(it) } }
}

package app.relay.worlds

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.relay.R
import app.relay.core.ReadySkies
import app.relay.core.Skies
import app.relay.core.SkyTask
import app.relay.core.SkyTasks
import app.relay.core.SkyText
import app.relay.core.SkyThrow
import app.relay.core.SkyTry
import app.relay.core.WorldCard
import app.relay.core.json
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Glyph
import app.relay.ui.IconBtn
import app.relay.ui.LightBars
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Menu
import app.relay.ui.MenuItem
import app.relay.ui.OnBlack
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Strung
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.haptics
import app.relay.ui.low
import app.relay.ui.plural
import app.relay.ui.rememberOnce
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/** How the page was left: a sky as its text, or a task with its throws, which end the same when they are thrown again. */
@Serializable
private data class SkyLeft(val title: String, val seed: String = "", val task: String = "", val throws: List<SkyThrow> = emptyList(), val step: Long = 0, val kind: Int = 1, val dye: Int = 4, val pace: Int = 1, val touched: Boolean = false)

/** The table one works at: the stage, and what is told beside it. */
@Stable
internal class SkyDesk(val stage: SkyStage) {
    var title by mutableStateOf("")
    /** Why there is no sky here. */
    var bad by mutableStateOf<String?>(null)
    var ready by mutableStateOf(false)
    /** Something of one's own is in it: it is kept for the next time. */
    var touched = false

    fun ready(id: String) { val r = ReadySkies.of(id) ?: return; stage.open(r.begin(), r.wide); title = r.title; touched = false; begin() }
    fun task(t: SkyTask) { stage.open(SkyTry(t)); title = t.title; touched = false; stage.runs = false; ready = true; bad = null }
    fun text(seed: String, name: String, own: Boolean): Boolean { val s = SkyText.read(seed) ?: return false; stage.open(s, 430.0); stage.look(); title = name; touched = own; begin(); return true }
    private fun begin() { ready = true; bad = null; stage.runs = !stage.still && stage.sky.n > 0 }

    internal fun leave(): String {
        val t = stage.tried; val s = if (t != null) SkyLeft(title, task = t.task.id, throws = t.throws.toList(), step = t.sky.steps) else SkyLeft(title, SkyText.write(stage.sky))
        return if (!ready || bad != null) "" else json.encodeToString(SkyLeft.serializer(), s.copy(kind = stage.kind, dye = stage.dye, pace = stage.pace, touched = touched))
    }
    internal fun back(text: String) {
        val x = runCatching { json.decodeFromString(SkyLeft.serializer(), text) }.getOrNull() ?: return; val t = SkyTasks.of(x.task)
        if (t != null) { stage.open(SkyTry.again(t, x.throws, x.step)); title = t.title; ready = true } else if (text(x.seed, x.title, x.touched)) stage.runs = false else return
        stage.kind = x.kind.coerceIn(0, 4); stage.dye = x.dye.coerceIn(0, 7); stage.pace = x.pace.coerceIn(PACES.indices)
    }
}

/** A night cloth with suns and planets in it, which pull at each other. [seed]: a sky that somebody sent. */
@Composable
fun GravityPage(seed: String) = OnBlack { GravityRoom(seed) }

@Composable
private fun GravityRoom(seed: String) {
    val a = LocalActs.current; val c = LocalContext.current; val dp = LocalDensity.current.density; val still = Ui.still; val tap = haptics()
    val skies = remember { Skies(a.engine) }
    val desk = rememberSaveable(saver = Saver<SkyDesk, String>({ it.leave() }, { SkyDesk(SkyStage(SkyArt.of(dp), still)).apply { back(it) } })) { SkyDesk(SkyStage(SkyArt.of(dp), still)) }
    val stage = desk.stage; SideEffect { stage.still = still }
    val sound = remember { SkySound(c) }
    DisposableEffect(sound) {
        stage.beat = { b, big -> sound.play(b, big); when (b) { SkyBeat.THROW -> tap.play(Tap.START); SkyBeat.BREAK -> tap.play(Tap.LONG); SkyBeat.MERGE, SkyBeat.FALL -> if (big > 0.2f) tap.play(Tap.THRESHOLD); SkyBeat.KNOT, SkyBeat.TIE -> tap.play(Tap.THRESHOLD); SkyBeat.DONE -> tap.play(Tap.LOCK); SkyBeat.LOST -> tap.play(Tap.ERROR); SkyBeat.GONE -> Unit } }
        onDispose { stage.beat = { _, _ -> }; sound.close() }
    }
    LaunchedEffect(Unit) {
        if (desk.ready) return@LaunchedEffect
        if (seed.isEmpty()) { val last = skies.last(); if (last == null || !desk.text(last, "Where you left off", true)) desk.ready("solar") }
        else if (!desk.text(seed, "A sky you were sent", true)) desk.bad = unreadable(seed)
    }
    fun leave() { if (desk.touched && desk.ready && desk.bad == null && stage.tried == null) { val s = SkyText.write(stage.sky); a.run { skies.leave(s) } } }
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(stage, life) { life.repeatOnLifecycle(Lifecycle.State.RESUMED) { try { while (true) { snapshotFlow { stage.awake }.first { it }; stage.rest(); while (stage.awake) withFrameNanos { stage.frame(it) } } } finally { leave() } } }
    val tried = stage.tried; stage.news
    LaunchedEffect(tried, tried?.state) { if (tried?.state == SkyTry.DONE) a.run { skies.earn(tried.task.id, tried.stars) } }
    LightBars()
    var sheet by rememberSaveable { mutableStateOf("") }; var who by rememberSaveable { mutableIntStateOf(0) }; var tab by rememberSaveable { mutableIntStateOf(0) }; var goes by rememberSaveable { mutableStateOf("") }
    fun choose(t: Int) { tab = t; sheet = "skies" }
    val bad = desk.bad
    BoxWithConstraints(Modifier.fillMaxSize().background(SkyArt.GROUND)) {
        val lying = maxHeight < 480.dp && maxWidth > maxHeight; val most = maxHeight * if (lying) 1f else 0.56f
        var top by remember { mutableIntStateOf(0) }; var foot by remember { mutableIntStateOf(0) }; var end by remember { mutableIntStateOf(0) }
        SkyCloth(stage, top, if (lying) 0 else if (sheet == "numbers") maxOf(foot, constraints.maxHeight * 5 / 8) else foot, if (lying) end else 0, bad == null) { who = it; sheet = "body" }
        Head(desk, Modifier.align(Alignment.TopStart).onSizeChanged { top = it.height }, end = if (lying) end else 0, onSkies = { choose(if (tried != null) 1 else 0) }, onSheet = { s -> if (s == "send" || s == "keep") { stage.runs = false; goes = SkyText.write(stage.sky) }; sheet = s })
        if (bad == null) {
            Column(
                Modifier.align(if (lying) Alignment.CenterEnd else Alignment.BottomCenter).onSizeChanged { foot = it.height; end = it.width }.windowInsetsPadding(WindowInsets.safeDrawing.only(if (lying) WindowInsetsSides.Vertical + WindowInsetsSides.End else WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(8.dp)
                    .widthIn(max = if (lying) 308.dp else 520.dp).fillMaxWidth().heightIn(max = most).clip(Shape.l).background(Ui.c.surface.copy(alpha = 0.93f)).border(1.dp, Ui.c.line, Shape.l).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                if (tried == null) KindRow(stage) { sheet = "throw" } else TaskPart(desk, tried, { sheet = "numbers" }, { choose(1) })
                if (tried == null || tried.state == SkyTry.OPEN) TimeRow(desk)
            }
        } else Column(Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 420.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            Say(bad, Type.body, align = TextAlign.Center); Button("Begin with a sky of your own") { desk.ready("solar") }
        }
    }
    fun close() { sheet = "" }
    val inSight = !low() && with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } > 680.dp && LocalDensity.current.fontScale < 1.3f // beside the sheet there is still sky to be seen
    when (sheet) {
        "skies" -> SkiesSheet(skies, tab, { desk.ready(it); close() }, { leave(); desk.task(it); close() }, { m -> if (!desk.text(m.seed, m.name, true)) a.say(unreadable(m.seed)); close() }, { close() })
        "throw" -> ThrowSheet(stage, { sheet = "numbers" }) { close() }
        "numbers" -> NumbersSheet(stage, inSight) { if (stage.thrown > 0) desk.touched = true; close() }
        "body" -> BodySheet(stage, who) { if (stage.tried == null) desk.touched = true; close() }
        "all" -> AllSheet(stage, { who = it; sheet = "body" }, { close() })
        "keep" -> KeepSheet(skies, goes, if (ReadySkies.ALL.any { it.title == desk.title } || desk.title == "Where you left off") "My sky" else desk.title, { close() }) { desk.title = it; close() }
        "send" -> {
            val s = remember(goes) { SkyText.read(goes) }; val name = desk.title.let { if (it == "Where you left off" || it == "A sky you were sent") "A sky" else it }
            // From this moment on both have the same: what was rounded on the way is rounded here as well.
            if (s != null) SendWorld(WorldCard(WorldCard.GRAVITY, name, goes), "$name: ${skyWords(s)}.\n\nTo play on with it, the newest version of the app is needed.") { desk.text(goes, desk.title, desk.touched); stage.runs = false; close() } else close()
        }
    }
    LaunchedEffect(stage.thrown) { if (stage.thrown > 0) desk.touched = true }
}

/** The cloth itself. One finger throws, two look around, a touch asks what this is. */
@Composable
private fun SkyCloth(stage: SkyStage, top: Int, foot: Int, end: Int, on: Boolean, onBody: (Int) -> Unit) {
    stage.news; val tap = haptics(); val dp = LocalDensity.current.density; val words = "The sky: ${skyWords(stage.sky)}. ${if (stage.runs) "It moves" else "Time stands still"}"
    Canvas(Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = words }.pointerInput(stage, on) {
        if (on) awaitEachGesture {
            val down = awaitFirstDown(); val from = down.position; var mode = 0; var felt = 0 // 0 undecided, 1 aims, 2 looks around, 3 slides
            val slop = viewConfiguration.touchSlop; var at = from
            try {
                do {
                    val e = awaitPointerEvent(); val n = e.changes.count { it.pressed }
                    if (e.changes.any { !it.pressed && it.previousPressed && it.isConsumed }) { if (mode == 1) stage.forget(); mode = 4 } // the phone took the finger away: that is not letting go
                    if (n > 1) { if (mode == 1) stage.forget(); mode = 2; val m = e.calculateCentroid(useCurrent = false); if (m != Offset.Unspecified) { val d = e.calculatePan(); stage.pinch(m.x, m.y, e.calculateZoom(), d.x, d.y) } }
                    else e.changes.firstOrNull { it.id == down.id }?.let { p ->
                        if (mode == 0 && (p.position - from).getDistance() > slop) mode = if (stage.mayThrow(stage.fromX(from.x), stage.fromY(from.y))) 1 else 3
                        if (mode == 1) { stage.aim(from.x, from.y, p.position.x, p.position.y); val f = (stage.speed / 60).toInt(); if (f != felt) { felt = f; tap.play(Tap.PICK) } }
                        if (mode == 3) { val d = p.position - at; stage.slide(d.x, d.y) }
                        at = p.position
                    }
                    e.changes.forEach { if (it.positionChanged()) it.consume() }
                } while (e.changes.any { it.pressed })
                if (mode == 1) { if (hypot(at.x - from.x, at.y - from.y) < 12 * dp) stage.forget() else stage.letGo() } // brought back to where it began: not thrown
                else if (mode == 0) stage.under(from.x, from.y).let { if (it != 0) onBody(it) }
                mode = 4
            } finally { if (mode == 1) stage.forget() } // the phone took the finger away
        }
    }) { stage.fit(size.width, size.height, top.toFloat(), foot.toFloat(), end.toFloat()); stage.tick; stage.draw(drawContext.canvas.nativeCanvas) }
}

@Composable
private fun Head(desk: SkyDesk, modifier: Modifier, end: Int, onSkies: () -> Unit, onSheet: (String) -> Unit) {
    val nav = LocalNav.current; val stage = desk.stage; val free = stage.tried == null && desk.bad == null
    Column(modifier.fillMaxWidth().padding(end = with(LocalDensity.current) { end.toDp() }).background(Brush.verticalGradient(0f to SkyArt.GROUND, 0.6f to SkyArt.GROUND.copy(alpha = 0.7f), 1f to SkyArt.GROUND.copy(alpha = 0f))).windowInsetsPadding(WindowInsets.safeDrawing.only(if (end > 0) WindowInsetsSides.Top + WindowInsetsSides.Start else WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 4.dp)) {
        Row(Modifier.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_arrow_back, "Back", onClick = rememberOnce { nav.back() })
            Whole(desk.title.ifEmpty { "Gravity" }, Type.title, Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() }, lines = 2)
            IconBtn(R.drawable.ic_star, "Skies and tasks", onClick = onSkies)
            if (desk.bad == null) Menu(listOfNotNull(
                if (free) MenuItem("Send this sky", R.drawable.ic_forward) { onSheet("send") } else null,
                if (free) MenuItem("Keep this sky", R.drawable.ic_save) { onSheet("keep") } else null,
                MenuItem("See everything", R.drawable.ic_crop_free) { stage.look() },
                MenuItem("What is in it", R.drawable.ic_checklist) { onSheet("all") },
            ))
        }
        val hint = if (stage.aiming) "Speed ${stage.speed.roundToInt()}" + (if (stage.ends) ". It runs into another body" else "") else if (!free || stage.thrown > 0) "" else "Pull back anywhere as with a bow, and let go"
        if (hint.isNotEmpty()) Say(hint, Type.bodySmall, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
        if (stage.follow != 0 && !stage.aiming) { val i = stage.sky.at(stage.follow); if (i >= 0) Row(Modifier.padding(start = 12.dp, bottom = 10.dp).clip(Shape.s).background(Ui.c.surface.copy(alpha = 0.9f)).clickable(role = Role.Button, onClickLabel = "Stop following") { stage.leave(); stage.changed() }.heightIn(min = 48.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Glyph(R.drawable.ic_my_location, size = 18.dp); Say("Seen from the ${kindWord(stage.sky.kind[i]).lowercase()}", Type.label); Glyph(R.drawable.ic_close, size = 18.dp, label = "Stop following") } }
    }
}

@Composable
private fun KindRow(stage: SkyStage, onMore: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    KindBeads(stage, Modifier.weight(1f)); IconBtn(R.drawable.ic_palette, "Mass and colour", onClick = onMore)
}

@Composable
private fun TimeRow(desk: SkyDesk) {
    val stage = desk.stage; val task = stage.tried
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (task == null) IconBtn(R.drawable.ic_undo, "One moment back") { if (stage.back()) desk.touched = true } else IconBtn(R.drawable.ic_replay, "Begin again") { desk.task(task.task) }
        Box(Modifier.size(52.dp).clip(Shape.full).background(Ui.c.ink).clickable(role = Role.Button) { stage.runs = !stage.runs }.semantics { contentDescription = if (stage.runs) "Stop the time" else "Let time go on" }, Alignment.Center) { Glyph(if (stage.runs) R.drawable.ic_pause else R.drawable.ic_play_arrow, size = 28.dp, tint = Ui.c.onInk) }
        IconBtn(R.drawable.ic_skip_next, "One small step on") { stage.small() }
        Strung(stage.pace.toFloat(), { stage.pace = it.roundToInt().coerceIn(PACES.indices) }, "How fast time goes", Modifier.weight(1f), 0f..4f, 3, { PACE_WORDS[it.roundToInt().coerceIn(PACES.indices)] })
    }
}

/** What is to be done, how far it is, and at the end how it went. */
@Composable
private fun TaskPart(desk: SkyDesk, t: SkyTry, onAim: () -> Unit, onAll: () -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp)) {
    desk.stage.news
    if (t.state == SkyTry.OPEN) {
        Row(verticalAlignment = Alignment.CenterVertically) { Say(t.task.say, Type.body, Modifier.weight(1f)); if (t.left > 0) IconBtn(R.drawable.ic_gesture, "Aim by numbers", onClick = onAim) }
        Say(listOfNotNull(if (t.of > 1) "${t.done} of ${t.of}" else null, if (t.left == 0) "No throws left" else plural(t.left, "throw") + " left").joinToString(" · "), Type.captionBold, color = Ui.c.text2)
    } else {
        val won = t.state == SkyTry.DONE; val bits = t.stars
        Say(if (won) "Done" else "Not this time", Type.title)
        if (won) t.task.stars.forEachIndexed { i, s -> val got = bits shr i and 1 == 1; Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(if (got) R.drawable.ic_star_fill else R.drawable.ic_star, tint = if (got) Ui.c.dyes[1].solid else Ui.c.text3, label = if (got) "Star earned" else "Star not earned"); Say(s, Type.body, color = if (got) Ui.c.text else Ui.c.text2) } }
        else Say(t.task.say, Type.body, color = Ui.c.text2)
        val next = SkyTasks.ALL.getOrNull(SkyTasks.ALL.indexOf(t.task) + 1)
        if (won && next != null) Button("Next: ${next.title}", icon = R.drawable.ic_skip_next) { desk.task(next) }
        Button("Once more", kind = if (won) Btn.TONAL else Btn.PRIMARY, icon = R.drawable.ic_replay) { desk.task(t.task) }
        Button("All tasks", Modifier.fillMaxWidth(), Btn.TEXT, onClick = onAll)
    }
}

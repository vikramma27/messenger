package app.relay.worlds

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.relay.R
import app.relay.core.Garden
import app.relay.core.GardenGift
import app.relay.core.GardenJar
import app.relay.core.GardenShelf
import app.relay.core.WorldCard
import app.relay.ui.Acts
import app.relay.ui.Ask
import app.relay.ui.Empty
import app.relay.ui.Glyph
import app.relay.ui.IconBtn
import app.relay.ui.LocalActs
import app.relay.ui.Menu
import app.relay.ui.MenuItem
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Spinner
import app.relay.ui.Tap
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.haptics
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What the finger does in the garden. */
internal enum class GardenHand(val title: String, val does: String) {
    LOOK("Look", "Touch an animal to see its life"), RAIN("Rain", "It rains where your finger is"), WARM("Warmth", "The ground gets warm under your finger"), WIND("Wind", "Stroke over the garden: the wind goes with you, and seeds fly along"),
    SEEDS("Seeds", "Something grows where you touch"), GRAZER("Grazers", "Touch where two new grazers come in"), HUNTER("Hunters", "Touch where two new hunters come in"),
}
/** What lies over the garden. */
internal enum class GardenPart { NONE, LIFE, WHO, BANDS, DIARY, TASKS, NAME, AWAY, SEND, DROP }

private val GARDEN_PACES = intArrayOf(1, 4, 16)
/** So many steps a second at the plain pace: a day takes twelve seconds. */
private const val STEPS = 20
internal val SEASON_NAMES = listOf("spring", "summer", "autumn", "winter")

/** A garden that is looked at: what lives there, its picture, and the hand in it. [frame] is read while drawing only, [seen] by the words. */
@Stable
internal class GardenLive(val jar: GardenJar, dp: Float) {
    val g: Garden = jar.garden; val art = GardenArt(dp); val view = GardenView()
    var frame by mutableIntStateOf(0); private set
    var seen by mutableIntStateOf(0); private set
    private var before = -1; private var owed = 0f; private var held = 0f
    /** The person holds the picture where it is; else it goes after whoever is chosen. */
    var own = false

    fun redraw() { frame++ }
    fun told() { seen++; art.callers = g.names.keys.toIntArray(); art.called = g.names.values.toTypedArray() }
    private fun words() { val now = ((g.time / (Garden.DAY / 8)) * 31 + g.plants) * 31 * 31 + g.grazers * 31 + g.hunters; if (now != before) { before = now; seen++ }; if (art.callers.size != g.names.size) told() }

    fun pass(steps: Int) { repeat(steps) { g.step() }; if (view.chosen != 0 && g.find(view.chosen) < 0) { view.chosen = 0; own = false }; words() }
    /** The garden as it is, without movement. */
    fun show() { art.follow(g, 0f); redraw() }

    /** One picture later, [dt] seconds. */
    fun beat(dt: Float, pace: Int) {
        owed = minOf(owed + dt * STEPS * pace, 48f); val n = owed.toInt(); owed -= n; if (n > 0) pass(n)
        view.clock = (view.clock + dt) % 3600f; if (view.hand != null) { held += dt; if (held > .08f) { held = 0f; reach() } }
        art.follow(g, dt); near(dt); redraw()
    }
    private fun near(dt: Float) {
        if (own) return
        val i = g.find(view.chosen); val k = 1f - exp(-dt * 3f); val to = if (i >= 0) 1.8f else 1f
        view.zoom += (to - view.zoom) * k
        if (i >= 0) { view.midX += (art.atX(art.rx[i], art.ry[i]) - view.midX) * k * 1.4f; view.midY += (art.atY(art.ry[i]) - view.midY) * k * 1.4f }
    }

    /** From a point of the page to the same point of the picture. */
    fun inside(at: Offset): Offset { val z = view.zoom; if (z <= 1.001f) return at; val w = art.w; val h = art.h; return Offset((at.x - w / 2) / z + view.midX.coerceIn(w / 2 / z, w - w / 2 / z), (at.y - h / 2) / z + view.midY.coerceIn(h / 2 / z, h - h / 2 / z)) }
    fun move(pan: Offset, by: Float) {
        own = true; val w = art.w; val h = art.h; if (view.zoom <= 1.001f) { view.midX = w / 2; view.midY = h / 2 }
        view.zoom = (view.zoom * by).coerceIn(1f, 4f); val z = view.zoom
        view.midX = (view.midX - pan.x / z).coerceIn(w / 2 / z, w - w / 2 / z); view.midY = (view.midY - pan.y / z).coerceIn(h / 2 / z, h - h / 2 / z); redraw()
    }

    /** What the hand does where it is now. */
    fun reach() {
        val y = art.groundY(view.handY); if (!(y >= -60 && y <= Garden.WIDE + 60)) return
        val x = art.groundX(view.handX, y)
        when (view.hand) { GardenHand.RAIN -> g.rainAt(x, y); GardenHand.WARM -> g.warmAt(x, y); GardenHand.SEEDS -> g.sow(x, y); else -> Unit }
        words()
    }
    fun letIn(kind: Int, at: Offset): Boolean { val y = art.groundY(at.y); return g.letIn(kind, art.groundX(at.x, y), y).also { words(); show() } }
}

/** What happened in a garden while nobody looked. */
internal class GardenAway(val days: Int, val from: Int, val grazers: Int, val hunters: Int, val green: Int)

@Composable
internal fun GardenRoom(id: String, onShelf: () -> Unit) {
    val a = LocalActs.current; val shelf = remember { GardenShelf(a.engine) }; val dp = LocalDensity.current.density
    var live by remember(id) { mutableStateOf<GardenLive?>(null) }; var gone by remember(id) { mutableStateOf(false) }; var away by remember(id) { mutableStateOf<GardenAway?>(null) }
    var part by rememberSaveable(id) { mutableStateOf(GardenPart.NONE) }; var round by remember(id) { mutableIntStateOf(0) }; var chosen by rememberSaveable(id) { mutableIntStateOf(0) }
    // These outlive the garden's own page: who let the time stand finds it standing when coming back.
    val hands = rememberSaveable(id) { mutableStateOf(GardenHand.LOOK) }; val going = rememberSaveable(id) { mutableStateOf(true) }; val paces = rememberSaveable(id) { mutableIntStateOf(0) }
    // It is kept whenever the page goes out of sight, and nothing runs from then on. What was missed is made up when it comes back.
    LifecycleStartEffect(id) { round++; onStopOrDispose { live?.let { keep(a, shelf, it) }; live = null } }
    LaunchedEffect(id, round) {
        if (round == 0 || live != null) return@LaunchedEffect
        val jar = shelf.open(id); if (jar == null) { gone = true; return@LaunchedEffect }
        val g = jar.garden; val days = if (jar.waits) 0 else GardenShelf.missed(jar.left, a.engine.now())
        val was = GardenAway(days, g.day, g.grazers, g.hunters, g.green.toInt())
        val l = GardenLive(jar, dp); withContext(Dispatchers.Default) { if (days > 0) g.run(days); l.art.sew(g) }
        l.view.chosen = if (g.find(chosen) >= 0) chosen else 0; l.told(); live = l
        if (days > 0) { away = was; keep(a, shelf, l); if (part == GardenPart.NONE) part = GardenPart.AWAY } else if (part == GardenPart.AWAY) part = GardenPart.NONE
    }
    val l = live
    if (gone) Column { TopBar("Small garden", onShelf); Empty("This garden is no longer here", "It was given away, or its place on this phone was damaged.", action = "To your gardens") { onShelf() } }
    else if (l == null) Column { TopBar("Small garden", onShelf); Box(Modifier.fillMaxSize(), Alignment.Center) { Spinner(40.dp) } }
    else {
        LaunchedEffect(l) { while (true) { delay(45_000); keep(a, shelf, l) } }
        Inside(l, hands, going, paces, chosen, part, { part = it }, { chosen = it }, onShelf)
        GardenParts(l, part, away, { part = it }, { l.view.chosen = it; l.own = false; chosen = it; l.told(); l.redraw() }) { keep(a, shelf, l) }
        if (part == GardenPart.SEND) { val gift = remember { GardenGift.of(l.g) }; SendWorld(WorldCard(WorldCard.GARDEN, l.jar.name.take(WorldCard.TITLE), gift.text()), "A small garden: ${l.jar.name}. Plants, grazers and hunters live in it by themselves. To grow the same one, the newest version of the app is needed.") { part = GardenPart.NONE } }
        if (part == GardenPart.DROP) Ask("Give “${l.jar.name}” away?", "The garden and everything that was written down in it are gone then. This cannot be undone.", "Give it away", onNo = { part = GardenPart.NONE }) { a.run { shelf.drop(id) }; onShelf() }
    }
}

/** The numbers are taken at once, the rest is done aside. One that was given away does not come back. */
private fun keep(a: Acts, shelf: GardenShelf, l: GardenLive) { val packed = GardenShelf.pack(l.jar, a.engine.now()); a.run { shelf.keep(l.jar.id, packed) } }

@Composable
private fun Inside(l: GardenLive, hands: MutableState<GardenHand>, going: MutableState<Boolean>, paces: MutableIntState, chosen: Int, part: GardenPart, onPart: (GardenPart) -> Unit, onChosen: (Int) -> Unit, onShelf: () -> Unit) {
    val a = LocalActs.current; val still = Ui.still; val life = LocalLifecycleOwner.current.lifecycle; val g = l.g
    var hand by hands; var runs by going; var pace by paces; var ahead by remember { mutableIntStateOf(0) }
    LaunchedEffect(l, runs, pace, still, part, ahead) {
        if (ahead > 0) { while (ahead > 0) { withFrameNanos { }; l.pass(Garden.DAY); l.show(); ahead-- }; return@LaunchedEffect }
        if (!runs || part != GardenPart.NONE) return@LaunchedEffect // who reads, does not miss anything
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (still) while (true) { delay(1000); l.pass(STEPS * GARDEN_PACES[pace]); l.show() }
            else { var last = 0L; while (true) withFrameNanos { t -> if (last != 0L) l.beat(((t - last) / 1e9f).coerceIn(0f, .1f), GARDEN_PACES[pace]); last = t } }
        }
    }
    val bar: @Composable () -> Unit = {
        l.seen
        TopBar(l.jar.name, onShelf, note = "Day ${g.day}, ${SEASON_NAMES[g.season]}", soft = false) {
            // With large letters the day needs the room; the diary is in the list then.
            val large = LocalDensity.current.fontScale > 1.4f; if (!large) IconBtn(R.drawable.ic_auto_stories, "Diary") { onPart(GardenPart.DIARY) }
            Menu((if (large) listOf(MenuItem("Diary", R.drawable.ic_auto_stories) { onPart(GardenPart.DIARY) }) else emptyList()) + listOf(
                MenuItem("Who lives here", R.drawable.ic_group) { onPart(GardenPart.WHO) }, MenuItem("Bands of the past", R.drawable.ic_ballot) { onPart(GardenPart.BANDS) }, MenuItem("Things to try", R.drawable.ic_checklist) { onPart(GardenPart.TASKS) },
                MenuItem("Send to a chat", R.drawable.ic_share) { onPart(GardenPart.SEND) }, MenuItem("Ten days ahead", R.drawable.ic_skip_next) { ahead = 10 }, MenuItem("Name of the garden", R.drawable.ic_edit) { onPart(GardenPart.NAME) },
                MenuItem(if (l.jar.waits) "Let it live on while I am away" else "Let it wait while I am away", R.drawable.ic_hourglass_empty) { l.jar.waits = !l.jar.waits; l.told(); a.say(if (l.jar.waits) "It stands still while you are away." else "It lives on while you are away: a day for every ten minutes, 60 days at most.") },
                MenuItem("Give it away", R.drawable.ic_delete, danger = true) { onPart(GardenPart.DROP) },
            ))
        }
    }
    val panel: @Composable (Modifier) -> Unit = { m -> Panel(l, m, hand, { hand = it }, runs, { runs = !runs }, GARDEN_PACES[pace], { pace = (pace + 1) % GARDEN_PACES.size }) { onPart(GardenPart.BANDS) } }
    val glass: @Composable (Modifier) -> Unit = { m -> Box(m) {
        Glass(l, hand, Modifier.matchParentSize(), { id -> l.view.chosen = id; l.own = false; onChosen(id); l.told(); l.redraw() }) { onPart(GardenPart.WHO) }
        Chosen(l, chosen, Modifier.align(Alignment.BottomCenter).padding(12.dp), { l.view.chosen = 0; l.own = false; if (still || !runs) l.view.zoom = 1f; onChosen(0); l.told(); l.redraw() }) { onPart(GardenPart.LIFE) }
    } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Ui.c.bg)) {
        val side = if (maxWidth > 700.dp) 320.dp else 260.dp
        if (maxWidth > maxHeight && maxHeight < 560.dp) Row(Modifier.fillMaxSize()) { glass(Modifier.weight(1f).fillMaxHeight()); Column(Modifier.width(side).fillMaxHeight().verticalScroll(rememberScrollState())) { bar(); panel(Modifier) } }
        else Column(Modifier.fillMaxSize()) { bar(); glass(Modifier.weight(1f).fillMaxWidth()); panel(Modifier.navigationBarsPadding()) }
    }
}

/** The garden behind its glass, and the fingers on it. Two of them bring it nearer. */
@Composable
private fun Glass(l: GardenLive, hand: GardenHand, modifier: Modifier, onPick: (Int) -> Unit, onWho: () -> Unit) {
    val a = LocalActs.current; val tap = haptics(); val page = Ui.c.bg.toArgb(); val g = l.g; val scale = LocalDensity.current.fontScale
    fun lets(kind: Int, at: Offset) { if (l.letIn(kind, at)) tap.play(Tap.PICK) else a.say(if (!g.land(l.art.groundX(at.x, l.art.groundY(at.y)), l.art.groundY(at.y))) "Nobody can stand there." else if (kind == Garden.GRAZER) "There is no room for more grazers." else "There is no room for more hunters.") }
    l.seen; val words = "The garden on day ${g.day}, ${SEASON_NAMES[g.season]}: ${counted(g.plants, "plant")}, ${counted(g.grazers, "grazer")}, ${counted(g.hunters, "hunter")}. ${hand.does}."
    Canvas(modifier.clipToBounds().onSizeChanged { l.art.fit(it.width.toFloat(), it.height.toFloat(), g.start); l.art.follow(g, 0f) }.semantics {
        contentDescription = words
        onClick(if (hand == GardenHand.LOOK) "See who lives here" else "${hand.title} in the middle") {
            val mid = Offset(l.art.w / 2, l.art.atY(330f))
            when (hand) { GardenHand.LOOK -> onWho(); GardenHand.GRAZER -> lets(Garden.GRAZER, mid); GardenHand.HUNTER -> lets(Garden.HUNTER, mid); GardenHand.WIND -> { g.blow(200f, 0f); l.redraw() }; else -> { l.view.hand = hand; l.view.handX = mid.x; l.view.handY = mid.y; repeat(6) { l.reach() }; l.view.hand = null; l.redraw() } }
            true
        }
    }.pointerInput(l, hand) {
        awaitEachGesture {
            val down = awaitFirstDown(); val v = l.view; var at = down.position; var two = false; var far = 0f; down.consume()
            fun put(p: Offset) { l.inside(p).let { v.handX = it.x; v.handY = it.y } }
            val holds = hand == GardenHand.RAIN || hand == GardenHand.WARM || hand == GardenHand.SEEDS || hand == GardenHand.WIND
            put(at); v.handDX = 0f; v.handDY = 0f; if (holds) { v.hand = hand; l.reach(); l.redraw() }
            try {
                while (true) {
                    val e = awaitPointerEvent(); val on = e.changes.filter { it.pressed }; if (on.isEmpty()) break
                    if (on.size > 1) { two = true; v.hand = null; if (e.calculateCentroid() != Offset.Unspecified) l.move(e.calculatePan(), e.calculateZoom()) }
                    else if (!two) {
                        val d = on[0].positionChange(); at = on[0].position; far += d.getDistance(); put(at)
                        if (hand == GardenHand.LOOK) { if (far > viewConfiguration.touchSlop && v.zoom > 1.01f) l.move(d, 1f) }
                        else if (holds) { v.handDX = v.handDX * .6f + d.x; v.handDY = v.handDY * .6f + d.y; if (hand == GardenHand.WIND) g.blow(d.x / l.art.w * Garden.WIDE, d.y / l.art.h * Garden.WIDE) else if (d != Offset.Zero && hand == GardenHand.SEEDS) l.reach(); l.redraw() }
                    }
                    e.changes.forEach { it.consume() }
                }
                if (!two && far <= viewConfiguration.touchSlop * 1.5f) { val p = l.inside(at); when (hand) { GardenHand.LOOK -> { val who = l.art.hit(g, p.x, p.y, 34.dp.toPx() / v.zoom); if (who != 0) tap.play(Tap.PICK); onPick(who) }; GardenHand.GRAZER -> lets(Garden.GRAZER, p); GardenHand.HUNTER -> lets(Garden.HUNTER, p); else -> Unit } }
            } finally { v.hand = null; l.redraw() }
        }
    }) {
        l.frame; l.view.page = page; l.art.text = 13f * scale.coerceAtMost(1.6f)
        l.art.fit(size.width, size.height, g.start); if (l.frame == 0) l.art.follow(g, 0f)
        drawIntoCanvas { l.art.draw(it.nativeCanvas, g, l.view) }
    }
}

/** Whoever was touched, in one line; a touch shows the whole life. */
@Composable
private fun Chosen(l: GardenLive, who: Int, modifier: Modifier, onClose: () -> Unit, onLife: () -> Unit) {
    l.seen; val i = l.g.find(who); if (i < 0) return
    Row(modifier.clip(Shape.m).background(Ui.c.surface).clickable(onClickLabel = "See its life", role = Role.Button, onClick = onLife).padding(start = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f, false).padding(vertical = 6.dp)) { Say(called(l.g, who), Type.titleSmall, lines = 1); Say(doingWords(l.g, i), Type.bodySmall, color = Ui.c.text2, lines = 2) }
        IconBtn(R.drawable.ic_close, "Let it go", tint = Ui.c.text2, onClick = onClose)
    }
}

/** What stands below the glass: how many there are, the pace, and what the finger does. */
@Composable
private fun Panel(l: GardenLive, modifier: Modifier, hand: GardenHand, onHand: (GardenHand) -> Unit, runs: Boolean, onRuns: () -> Unit, pace: Int, onPace: () -> Unit, onBands: () -> Unit) {
    l.seen; val g = l.g; val all = "${counted(g.plants, "plant")}, ${counted(g.grazers, "grazer")}, ${counted(g.hunters, "hunter")}"
    Column(modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(Shape.s).clickable(onClickLabel = "Bands of the past", role = Role.Button, onClick = onBands).semantics(mergeDescendants = true) { contentDescription = all }.padding(horizontal = 8.dp).heightIn(min = 48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Count(g.plants, Ui.c.dyes[2].solid, 0, Modifier.weight(1f, false)); Count(g.grazers, Ui.c.dyes[1].solid, 1, Modifier.weight(1f, false)); Count(g.hunters, Ui.c.dyes[5].solid, 2, Modifier.weight(1f, false))
            }
            IconBtn(if (runs) R.drawable.ic_pause else R.drawable.ic_play_arrow, if (runs) "Let the time stand" else "Let the time go on", onClick = onRuns)
            Box(Modifier.size(56.dp, 48.dp).clip(Shape.s).background(Ui.c.surface2).clickable(onClickLabel = "Change the pace", role = Role.Button, onClick = onPace).semantics { contentDescription = "Pace: $pace times" }, Alignment.Center) { Whole("$pace×", Type.label, color = Ui.c.text) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).selectableGroup(), Arrangement.spacedBy(6.dp)) { GardenHand.entries.forEach { h -> Tool(l, h, h == hand) { onHand(h) } } }
        Say(hand.does, Type.caption, Modifier.padding(horizontal = 16.dp), Ui.c.text2, lines = 2)
    }
}

/** A number with its sign: a leaf, a round and a pointed one, so that nobody has to go by the colour. */
@Composable
private fun Count(n: Int, color: Color, sign: Int, modifier: Modifier) = Row(modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
    Canvas(Modifier.size(14.dp)) {
        val w = size.width; val line = 2.2.dp.toPx()
        when (sign) { 0 -> { drawLine(color, Offset(w / 2, w), Offset(w / 2, w * .1f), line, StrokeCap.Round); drawLine(color, Offset(w / 2, w * .7f), Offset(w * .1f, w * .35f), line, StrokeCap.Round); drawLine(color, Offset(w / 2, w * .6f), Offset(w * .9f, w * .25f), line, StrokeCap.Round) }
            1 -> drawCircle(color, w * .42f)
            else -> { drawLine(color, Offset(w * .1f, w * .9f), Offset(w / 2, w * .1f), line, StrokeCap.Round); drawLine(color, Offset(w / 2, w * .1f), Offset(w * .9f, w * .9f), line, StrokeCap.Round); drawLine(color, Offset(w * .1f, w * .9f), Offset(w * .9f, w * .9f), line, StrokeCap.Round) } }
    }
    Whole("$n", Type.titleSmall, color = Ui.c.text, least = .5f)
}

@Composable
private fun Tool(l: GardenLive, h: GardenHand, on: Boolean, onClick: () -> Unit) {
    val ink = if (on) Ui.c.onInk else Ui.c.text
    Column(Modifier.width(if (LocalDensity.current.fontScale > 1.4f) 92.dp else 70.dp).clip(Shape.s).background(if (on) Ui.c.ink else Ui.c.surface2).selectable(on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 4.dp, vertical = 7.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
        if (h == GardenHand.LOOK) Glyph(R.drawable.ic_visibility, size = 26.dp, tint = ink)
        else Canvas(Modifier.size(34.dp, 26.dp)) { if (h == GardenHand.GRAZER || h == GardenHand.HUNTER) drawIntoCanvas { l.art.portrait(it.nativeCanvas, size.width, size.height, if (h == GardenHand.GRAZER) Garden.GRAZER else Garden.HUNTER, if (h == GardenHand.GRAZER) .13f else .62f, 1.2f) } else sign(h, ink) }
        Whole(h.title, Type.caption, color = ink, least = .6f)
    }
}

private fun DrawScope.sign(h: GardenHand, ink: Color) {
    val w = size.width; val s = size.height; val line = 2.1.dp.toPx(); val mid = Offset(w / 2, s / 2)
    fun thread(x: Float, y: Float, a: Float, b: Float) = drawLine(ink, Offset(w * x, s * y), Offset(w * a, s * b), line, StrokeCap.Round)
    when (h) {
        GardenHand.RAIN -> for (k in 0..4) { val x = .18f + k * .16f; val y = if (k % 2 == 0) .12f else .42f; thread(x, y, x - .05f, y + .30f) }
        GardenHand.WARM -> { drawCircle(ink, s * .22f, mid); for (k in 0 until 8) { val t = k * PI.toFloat() / 4; val to = Offset(cos(t), sin(t)); drawLine(ink, mid + to * (s * .33f), mid + to * (s * .47f), line, StrokeCap.Round) } }
        GardenHand.WIND -> for (k in 0..2) { val y = .24f + k * .26f; thread(.10f + k * .08f, y, .70f, y); thread(.70f, y, .84f, y - .12f) }
        else -> { thread(.5f, .95f, .5f, .45f); thread(.5f, .62f, .28f, .40f); thread(.5f, .55f, .72f, .30f); for (k in 0..2) drawCircle(ink, 1.7.dp.toPx(), Offset(w * (.2f + .3f * k), s * .12f)) }
    }
}

// ---- words

/** Its name, or what it is and its number. */
internal fun called(g: Garden, who: Int): String = g.names[who] ?: g.kin[who].let { k -> if (k == null) "Somebody long forgotten" else "${if (k.kind == Garden.GRAZER) "Grazer" else "Hunter"} $who" }

internal fun doingWords(g: Garden, i: Int): String {
    val days = g.age(i) / Garden.DAY; val fed = g.fed(i)
    val does = when (g.doing[i]) { Garden.EATS -> if (g.gait[i] < .1f) "eats" else "goes to eat"; Garden.CHASES -> "runs after a grazer"; Garden.FLEES -> "runs away"; Garden.RESTS -> "rests"; Garden.STALKS -> "creeps up on a grazer"; else -> "wanders" }
    return "${if (days == 0) "Born today" else if (days == 1) "1 day old" else "$days days old"}, $does, ${if (fed < .25f) "very hungry" else if (fed < .55f) "hungry" else if (fed < .8f) "fed" else "full"}"
}

package app.relay.worlds

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Atlas
import app.relay.core.AtlasCard
import app.relay.core.AtlasMap
import app.relay.core.AtlasSeed
import app.relay.core.AtlasTime
import app.relay.core.WorldCard
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Chip
import app.relay.ui.Field
import app.relay.ui.IconBtn
import app.relay.ui.Item
import app.relay.ui.Line
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Menu
import app.relay.ui.MenuItem
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Skeleton
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt

private object AtlasMode { const val MAP = 0; const val SIDE = 1; const val GUESS = 2; const val FIVE = 3 }
/** Over how many degrees one looks first: from Arabia to the islands of the east, with India in the middle. */
private const val FIRST_SPAN = 62f

/** [seed]: a moment or a question that somebody sent into [chat]; [mine]: it was this person. */
@Composable
fun AtlasPage(seed: String, chat: String = "", mine: Boolean = false) {
    val nav = LocalNav.current; val kept = rememberAtlas()
    if (kept == null) Column { TopBar("Atlas", { nav.back() }); Skeleton(4) } else AtlasOpen(kept, remember(seed) { AtlasSeed.of(seed) }, seed.isNotEmpty(), chat, mine)
}

/** Where one was, for after turning the phone and for coming back from another page. */
@Composable
private fun rememberDesk(k: AtlasKept): AtlasDesk {
    val scope = rememberCoroutineScope(); val still = Ui.still
    var at by rememberSaveable { mutableStateOf(floatArrayOf(AtlasTime.place(1010f), 79f, AtlasMap.y(16f), FIRST_SPAN)) }; var card by rememberSaveable { mutableStateOf<String?>(null) }
    val d = remember(k, still) { AtlasDesk(k, scope, still, at[0], at[1], at[2], at[3]).also { it.chosen = card?.let(k.atlas.byId::get) } }
    DisposableEffect(d) { onDispose { at = floatArrayOf(d.place, d.x, d.y, d.span); card = d.chosen?.id } }
    LaunchedEffect(d) { androidx.compose.runtime.snapshotFlow { listOf(d.year, d.chosen?.id) }.collect { at = floatArrayOf(d.place, d.x, d.y, d.span); card = d.chosen?.id } }
    return d
}

@Composable
private fun AtlasOpen(k: AtlasKept, seed: AtlasSeed?, sent: Boolean, chat: String, mine: Boolean) {
    val nav = LocalNav.current; val d = rememberDesk(k); val a = LocalActs.current
    var way by rememberSaveable { mutableStateOf(if (seed is AtlasSeed.Question || seed is AtlasSeed.Answer) AtlasMode.GUESS else AtlasMode.MAP) }
    var begun by rememberSaveable { mutableStateOf(false) }; var searching by rememberSaveable { mutableStateOf(false) }; var about by rememberSaveable { mutableStateOf(false) }
    var many by remember { mutableStateOf<List<AtlasCard>?>(null) }; var sending by rememberSaveable { mutableStateOf(false) }
    val round = rememberRound(k.atlas, seed, chat, mine); val today = remember { LocalDate.now() }; val day = remember(k) { k.atlas.ofDay(today) }
    LaunchedEffect(d) { if (!begun) { begun = true; when {
        seed is AtlasSeed.Moment -> { val c = seed.card?.let(k.atlas.byId::get); if (c != null && c.year == seed.year) d.show(c) else d.fly(seed.year, seed.lon, AtlasMap.y(seed.lat)) }
        sent && seed == null -> a.say("This moment cannot be read by this version of the app.")
    } } }
    val still = Ui.still; val shown = d.chosen; LaunchedEffect(shown, d.covered, d.aside, still) { if (still && shown != null && (d.covered > 0f || d.aside > 0f)) d.fly(shown.year, shown.x, shown.y) } // without a flight the height of the card is known only now
    fun side(later: Boolean) { val c = k.atlas.beside(d.year, d.chosen, later); if (c != null) d.show(c) else a.say(if (later) "This is the last moment in the atlas." else "This is the first moment in the atlas.") }
    var journeys by rememberSaveable { mutableStateOf(false) }; var travels by rememberSaveable { mutableStateOf(false) }; var near by rememberSaveable { mutableStateOf(false) }; var around by rememberSaveable { mutableStateOf(-1) }
    var number by rememberSaveable { mutableStateOf(0L) }
    AtlasMemory(d)
    fun fresh() { val t = d.trail; val left = k.atlas.cards.filter { it.id !in t.cards }; if (left.isNotEmpty()) d.show(left.random()) else d.finds?.let { f -> (0 until f.size).filter { f.id(it) !in t.finds }.maxByOrNull { f.known(it) }?.let(d::show) } }
    BackHandler(d.journey != null || d.find >= 0) { if (d.journey != null) d.journey = null else d.find = -1 }
    BackHandler(d.journey == null && d.find < 0 && (way != AtlasMode.MAP || d.chosen != null)) { if (d.chosen != null && way == AtlasMode.MAP) d.chosen = null else { way = AtlasMode.MAP; round.leave() } }
    Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
        TopBar(when (way) { AtlasMode.SIDE -> "Side by side"; AtlasMode.GUESS -> "Guess the year"; AtlasMode.FIVE -> "Five questions"; else -> "Atlas" }, { if (way == AtlasMode.MAP) nav.back() else { way = AtlasMode.MAP; round.leave() } }, soft = false) {
            if (way == AtlasMode.MAP) {
                IconBtn(R.drawable.ic_search, "Search") { searching = true }
                if (k.atlas.journeys.isNotEmpty()) IconBtn(R.drawable.ic_navigation, "Journeys") { journeys = true }
                IconBtn(R.drawable.ic_my_location, "Near you") { near = true }
                Menu(listOfNotNull(
                    MenuItem("Side by side", R.drawable.ic_swap_horiz) { d.chosen = null; d.find = -1; d.journey = null; way = AtlasMode.SIDE },
                    MenuItem("Something new", R.drawable.ic_casino) { d.journey = null; fresh() },
                    MenuItem("Your travels", R.drawable.ic_auto_stories) { travels = true },
                    day?.let { MenuItem("Card of the day", R.drawable.ic_event) { d.show(it) } },
                    MenuItem("Five questions", R.drawable.ic_emoji_events) { d.chosen = null; d.find = -1; d.journey = null; number = System.nanoTime(); way = AtlasMode.FIVE },
                    MenuItem("Guess the year", R.drawable.ic_help) { d.chosen = null; d.find = -1; d.journey = null; round.next(); way = AtlasMode.GUESS },
                    MenuItem("The whole earth", R.drawable.ic_language) { d.chosen = null; d.find = -1; d.globe() },
                    MenuItem("Send this moment", R.drawable.ic_share) { sending = true },
                    MenuItem("About this atlas", R.drawable.ic_info) { about = true },
                ))
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val lying = maxWidth > maxHeight * 1.25f && maxWidth > 560.dp; val most = maxHeight * if (lying) 1f else if (maxHeight < 420.dp) 0.84f else 0.62f; val rim = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.toPx() }
            if (way == AtlasMode.SIDE) AtlasSide(d, onMap = { way = AtlasMode.MAP; d.show(it) }) else {
                AtlasMapView(d, Modifier.fillMaxSize(), way == AtlasMode.GUESS && !round.open || way == AtlasMode.FIVE, round.card.takeIf { way == AtlasMode.GUESS }, onMany = { many = it }) { d.chosen = null; d.find = -1 }
                if (way == AtlasMode.MAP && d.chosen == null && d.find < 0 && d.journey == null && day != null && maxHeight > 260.dp) AtlasSlip(day, Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(12.dp)) { d.show(day) }
                val panel = Modifier.align(if (lying) Alignment.CenterEnd else Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(10.dp).widthIn(max = if (lying) 380.dp else 560.dp).heightIn(max = most)
                    .onSizeChanged { d.covered = if (lying) 0f else it.height + rim; d.aside = if (lying) it.width + rim else 0f }
                val c = d.chosen
                if (way == AtlasMode.FIVE) AtlasFivePanel(d, number, panel, { number = System.nanoTime() }) { way = AtlasMode.MAP } else if (way == AtlasMode.GUESS) AtlasGuess(d, round, chat, panel, onNext = { d.chosen = null; round.next() }) else if (d.journey != null) AtlasJourneyPanel(d, d.journey!!, d.halt.coerceIn(0, d.journey!!.stops.size - 1), panel, { d.halt = it }) { d.journey = null }
                else if (d.find >= 0) AtlasFindPanel(d, d.find, panel, { around = d.find }) { d.find = -1 } else if (c != null) AtlasPanel(c, panel, { d.chosen = null }, { sending = true }, k.atlas) { d.show(it) } else LaunchedEffect(Unit) { d.covered = 0f; d.aside = 0f }
            }
        }
        AtlasWheel(d, Modifier.navigationBarsPadding(), low = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480, onHand = { if (way == AtlasMode.MAP) { d.chosen = null; d.find = -1; d.journey = null } }, onSide = if (way == AtlasMode.GUESS && !round.open || way == AtlasMode.FIVE) null else { later -> side(later) })
    }
    if (searching) AtlasSearch(k.atlas, d.finds, { searching = false; d.show(it) }, { searching = false }) { searching = false; d.show(it) }
    if (journeys) AtlasJourneys(d, { journeys = false }) { j, at -> journeys = false; d.journey = j; d.halt = at }
    if (travels) AtlasTravels(d, { travels = false }, { d.trail = app.relay.core.AtlasTrail(home = d.trail.home) }) { travels = false; d.journey = null; fresh() }
    if (near) d.trail.town.let { t -> AtlasAround(d, t?.name, t?.lat?.toFloat() ?: 0f, t?.lon?.toFloat() ?: 0f, { d.trail = d.trail.copy(home = "${it.name}|${it.lat}|${it.lon}") }) { near = false } }
    d.finds?.let { f -> if (around >= 0) AtlasAround(d, f.title(around), f.lat[around], f.lon[around], null) { around = -1 } }
    if (about) AtlasAbout(k.atlas) { about = false }
    many?.let { all -> Sheet({ many = null }) { Say("At this place, around ${AtlasTime.words(d.year)}", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 6.dp)); all.forEach { c -> AtlasRow(c) { many = null; d.show(c) } } } }
    if (sending) { val c = d.chosen; val year = c?.year ?: d.year
        SendWorld(WorldCard(WorldCard.ATLAS, (c?.title ?: "The world in ${AtlasTime.words(year)}").take(WorldCard.TITLE), AtlasSeed.Moment(year, c?.lat ?: AtlasMap.lat(d.y).coerceIn(-90f, 90f), c?.lon ?: d.x, c?.id).text()),
            if (c != null) "${c.title} (${c.date}, ${c.place}). ${c.text}" else "A look at the map of the world in ${AtlasTime.words(year)}, in the atlas of history.") { sending = false } }
}

/** Reads the finds and what this person has opened, and keeps every step of the travels. */
@Composable
private fun AtlasMemory(d: AtlasDesk) {
    val e = LocalActs.current.engine; val c = LocalContext.current
    LaunchedEffect(d) {
        val old = app.relay.core.AtlasTrail.read(e); val now = d.trail; d.trail = old.copy(cards = old.cards + now.cards, finds = old.finds + now.finds)
        d.onRead = { k, i -> val t = d.trail; if (k != null && k.id !in t.cards) d.trail = t.copy(cards = t.cards + k.id) else if (i >= 0) d.finds?.id(i)?.let { n -> if (n !in t.finds) d.trail = t.copy(finds = t.finds + n) } }
        d.chosen?.let { d.onRead(it, -1) }
        d.finds = runCatching { AtlasStore.finds(c) }.getOrNull()
        androidx.compose.runtime.snapshotFlow { d.trail }.collect { app.relay.core.AtlasTrail.keep(e, it) }
    }
    LaunchedEffect(d) { androidx.compose.runtime.snapshotFlow { d.journey?.id to d.halt }.collect { (j, at) -> if (j != null && (d.trail.journeys[j] ?: -1) < at) d.trail = d.trail.copy(journeys = d.trail.journeys + (j to at)) } }
}

/** The card of the day, as a slip pinned to the map. */
@Composable
private fun AtlasSlip(c: AtlasCard, modifier: Modifier, onOpen: () -> Unit) =
    Row(modifier.widthIn(max = 300.dp).clip(Shape.m).background(Ui.c.surface).clickable(onClickLabel = "Open the card of the day", onClick = onOpen).padding(horizontal = 12.dp, vertical = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        AtlasKnot(c.kind, 22)
        Column(Modifier.weight(1f, false)) { Say("Card of the day", Type.captionBold, color = Ui.c.text2); Say(c.title, Type.label, lines = 2) }
    }

@Composable
internal fun AtlasKnot(kind: Char, size: Int, modifier: Modifier = Modifier) {
    val p = Ui.c; Canvas(modifier.padding(2.dp).atSize(size)) { knot(center, this.size.minDimension / 2, p.dyes[dyeFor(kind)].solid, p, 1f, Stroke(this.size.minDimension * 0.09f, cap = StrokeCap.Round), density) }
}
private fun Modifier.atSize(n: Int) = size(n.dp)

/** A card, opened in its place: it hangs from its knot over the lower part of the map. */
@Composable
internal fun AtlasPanel(c: AtlasCard, modifier: Modifier, onClose: () -> Unit, onSend: () -> Unit, all: Atlas, onOpen: (AtlasCard) -> Unit) {
    val near = remember(c) { all.meanwhile(c) }; val alive = remember(c) { all.aliveWith(c.id) }
    val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f; val scroll = remember(c) { androidx.compose.foundation.ScrollState(0) }
    Column(modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            AtlasKnot(c.kind, 26); Say(if (large) c.date else "${c.date} · ${c.place}", Type.labelSmall, Modifier.weight(1f), Ui.c.text2)
            IconBtn(R.drawable.ic_share, "Send this card", onClick = onSend); IconBtn(R.drawable.ic_close, "Close the card", onClick = onClose)
        }
        Column(Modifier.verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
            if (!large) AtlasScene(c, Modifier.clip(Shape.m))
            Say(c.title, if (large) Type.titleSmall else Type.title, Modifier.semantics { heading() }); if (large) Say(c.place, Type.labelSmall, color = Ui.c.text2); Say(c.text, Type.body)
            if (near.isNotEmpty()) { Say("Meanwhile", Type.titleSmall, Modifier.padding(top = 6.dp).semantics { heading() }); near.forEach { n -> AtlasNear(n, Atlas.SHORT[n.region].orEmpty()) { onOpen(n) } } }
            if (alive.isNotEmpty()) { Say("Who lived at the same time", Type.titleSmall, Modifier.padding(top = 6.dp).semantics { heading() }); alive.forEach { n -> AtlasNear(n, all.lives[n.id]!!.let { "${AtlasTime.words(it[0])} to ${AtlasTime.words(it[1])}" }) { onOpen(n) } } }
            AtlasSources(c)
        }
    }
}

/** Another moment that belongs to this one, as one line. */
@Composable
internal fun AtlasNear(c: AtlasCard, note: String, onOpen: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(Shape.s).background(Ui.c.bg).clickable(onClickLabel = "Go there", onClick = onOpen).heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        AtlasKnot(c.kind, 22); Column(Modifier.weight(1f)) { Say(c.title, Type.label); Say("$note · ${c.date}", Type.caption, color = Ui.c.text2) }
    }

@Composable
internal fun AtlasSources(c: AtlasCard) {
    val open = LocalUriHandler.current; val a = LocalActs.current
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
        Say("${Atlas.KINDS[c.kind]}. Checked against", Type.caption, color = Ui.c.text2)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { c.sources.forEach { s -> Button(s.name, kind = Btn.TONAL, small = true, icon = R.drawable.ic_open_in_new) { runCatching { open.openUri(s.url) }.onFailure { a.say("This phone has no app for opening web pages.") } } } }
    }
}

@Composable
internal fun AtlasRow(c: AtlasCard, read: Boolean = false, onOpen: () -> Unit) = Item(c.title, "${c.date} · ${c.place}" + if (read) " · read" else "", front = { androidx.compose.foundation.layout.Box(Modifier.size(30.dp), Alignment.Center) { AtlasKnot(c.kind, 24) } }, onClick = onOpen)

@Composable
private fun AtlasSearch(all: Atlas, finds: app.relay.core.AtlasFinds?, onFind: (Int) -> Unit, onClose: () -> Unit, onPick: (AtlasCard) -> Unit) = Sheet(onClose) {
    var q by rememberSaveable { mutableStateOf("") }; val found = remember(q) { all.search(q) }; val lights = remember(q, finds) { finds?.search(q, 20).orEmpty() }; val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.padding(horizontal = 16.dp)) { Field(q, { q = it.take(60) }, "Search the atlas", hint = "A word, a place or a year", focus = focus) }
    if (q.isBlank()) {
        Section("Look for")
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { listOf("Thanjavur", "Madurai", "Chola", "paper", "queen", "Baghdad", "stars", "79 AD").forEach { w -> Chip(w) { q = w } } }
    } else if (found.isEmpty() && lights.isEmpty()) Say("Nothing in the atlas has this. Try another word, a town or a year such as 1010 or 300 BC.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
    else { found.forEach { c -> AtlasRow(c) { onPick(c) } }; if (lights.isNotEmpty()) { Section("Finds"); lights.forEach { i -> AtlasFindRow(finds!!, i, false) { onFind(i) } } } }
}

@Composable
private fun AtlasAbout(all: Atlas, onClose: () -> Unit) = Sheet(onClose) {
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say("About this atlas", Type.title, Modifier.semantics { heading() })
        Say("The realms are drawn soft on purpose. Where a realm of old times ended is known only roughly, it changed from year to year, and much of it is disputed to this day. The cloth shows about where, never exactly. Many peoples and realms are not drawn at all.", Type.body)
        Say("No borders of today's states are drawn, and no realm after 1949.", Type.body)
        Say("The ways of trade are laid roughly too. They show from where to where, not each bay and pass.", Type.body)
        Say("There are ${all.cards.size} cards. The texts are our own. The date of each was looked up in two works that are named on the card. “About” means that the year is not known exactly, “perhaps about” that scholars disagree.", Type.body)
        Say("The small lights are finds from Wikidata, an open collection that anybody may use (CC0). There are more than fifteen thousand. We have not checked them, and some dates or places may be wrong.", Type.body)
        Say("What is told cannot hold the history of the world, and what is chosen is a choice. India and the Tamil land have more than their share, because this is where the atlas began.", Type.body)
        Say("Land, lakes and rivers as they are today: Natural Earth, public domain. Everything lies on this phone and works without the internet.", Type.body)
        Line(); Section("The knots", side = 0.dp)
        Atlas.KINDS.forEach { (k, name) -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { AtlasKnot(k, 22); Say(name, Type.body) } }
    }
}

// ---- in a chat

/** A small piece of the map with the moment on it. What cannot be read is said, and never falls over. */
@Composable
internal fun AtlasLook(seed: String, modifier: Modifier) {
    val s = remember(seed) { AtlasSeed.of(seed) }; val k = rememberAtlas(); val p = Ui.c; val c = LocalContext.current
    val world by produceState<AtlasSea?>(null, p.dark) { value = AtlasStore.world(c, p) }
    val card = when (s) { is AtlasSeed.Moment -> s.card; is AtlasSeed.Question -> s.card; is AtlasSeed.Answer -> s.card; null -> null }?.let { k?.atlas?.byId?.get(it) }
    val lon = card?.lon ?: (s as? AtlasSeed.Moment)?.lon ?: 79f; val y = card?.y ?: AtlasMap.y((s as? AtlasSeed.Moment)?.lat ?: 11f)
    val year = (s as? AtlasSeed.Moment)?.year
    val words = when (s) { is AtlasSeed.Moment -> AtlasTime.words(s.year); is AtlasSeed.Question -> "In which year?"; is AtlasSeed.Answer -> "Both have guessed"; null -> "This cannot be read here" }
    val filters = remember(p) { p.dyes.map { ColorFilter.tint(it.solid) } }; val loop = remember { Stroke(4f, cap = StrokeCap.Round) }
    Box(modifier.heightIn(min = 132.dp, max = 132.dp).clip(Shape.s).semantics { contentDescription = "A piece of the map. $words" }) {
        Canvas(Modifier.fillMaxSize()) {
            val w = world; drawRect(p.dyes[4].tint); if (w == null || k == null || s == null) return@Canvas
            val scale = size.width / 70f; val left = (lon - 35f).coerceIn(-180f, 110f); val top = y - size.height / scale / 2; drawRect(p.surface)
            if (year != null) k.realms.forEach { r -> val a = strength(AtlasTime.place(year.toFloat()), r.shape.from, r.shape.to); if (a > 0f) drawImage(r.image, dstOffset = IntOffset(((r.left - left) * scale).roundToInt(), ((r.top - top) * scale).roundToInt()), dstSize = IntSize(max(1, (r.wide * scale).roundToInt()), max(1, (r.high * scale).roundToInt())), alpha = a * 0.55f, colorFilter = filters[r.shape.dye]) }
            drawImage(w.image, dstOffset = IntOffset(((w.left - left) * scale).roundToInt(), ((w.top - top) * scale).roundToInt()), dstSize = IntSize((w.wide * scale).roundToInt(), (w.high * scale).roundToInt()))
            knot(Offset((lon - left) * scale, (y - top) * scale), 9.dp.toPx(), p.dyes[card?.let { dyeFor(it.kind) } ?: 0].solid, p, 1f, loop, density)
        }
        Say(words, Type.captionBold, Modifier.align(Alignment.BottomStart).padding(8.dp).clip(Shape.xs).background(p.surface.copy(alpha = 0.92f)).padding(horizontal = 8.dp, vertical = 3.dp), p.text, lines = 2)
    }
}

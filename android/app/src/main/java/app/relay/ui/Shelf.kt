package app.relay.ui

import android.content.Context
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Message
import app.relay.core.StickerName
import app.relay.core.StickerWords
import app.relay.core.Stickers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

// The shelf beside the emoji: first the two ways to make a sticker of one's own, then what was used lately, one's own, the liked ones, our packs, the free
// sets, and what was brought in. Only small pictures lie in it; of those that are seen two at a time move, and only while the shelf stands still.

/** One sticker of the shelf, wherever it is from. [key] is its name in the lists of [Stickers], [id] the one that travels with it. */
internal sealed class Patch(val key: String, val id: String, val means: String, val faces: List<String>, val find: List<String>) {
    val says = if (means.isEmpty()) "Sticker" else "Sticker: $means"
    class Ours(val o: Own) : Patch(Stickers.Key.own(o.id), o.id, o.means, o.faces, o.find + o.text + o.means)
    class Others(val f: Free) : Patch(Stickers.Key.free(f.id), f.id, f.means, listOf(f.face), f.find + f.means)
    class Kept(val f: FileRow, faces: List<String>, title: String) : Patch(Stickers.Key.file(f.name), "", "", faces, listOf(title))
    /** Whether it can move at all; for a file Android says so once it is opened. */
    val moves get() = when (this) { is Ours -> true; is Others -> f.millis > 0; is Kept -> f.mime == "image/webp" && Build.VERSION.SDK_INT >= 28 }
    /** How long one round of it is; of a file nobody knows it before. */
    val millis get() = when (this) { is Ours -> o.millis; is Others -> f.millis; is Kept -> 0 }
    /** What it is found by, taken apart once. */
    val known by lazy { StickerWords.Known(find + if (this is Ours) Yarnfolk.PACKS.firstOrNull { it.id == o.pack }?.let { it.find + it.name }.orEmpty() else emptyList(), faces) }
}

/** A row of patches under one name. [id] is "yes" and so on for our packs, "pack/…" for one brought in. */
internal class Lot(val id: String, val name: String, val all: List<Patch>, val by: String = "")

/** What lies in the shelf now, in its order. */
internal class Lots(val all: List<Lot>, val everything: List<Patch>, /** Packs of our website that are not on this phone. */ val away: List<FreePack> = emptyList()) {
    private val keys = everything.associateBy { it.key }
    private val ids = everything.filter { it.id.isNotEmpty() }.associateBy { it.id }
    operator fun get(key: String) = keys[key]
    fun known(id: String) = ids[id]
    /** The one that lies at a place of the grid, which is called by its lot and its key. */
    fun at(place: Any) = place.toString().let { t -> keys[t.substring(maxOf(t.lastIndexOf("/own:"), t.lastIndexOf("/free:"), t.lastIndexOf("/file:")) + 1)] }
    /** Where it belongs; not the lots that only gather. */
    fun packOf(p: Patch) = all.firstOrNull { l -> l.id != LATELY && l.id != LIKED && l.all.any { it.key == p.key } }

    /** The best first; those used lately before the others that fit as well. [least]: how good it must be. */
    fun find(asked: String, least: Int = 1): List<Patch> {
        val q = StickerWords.Asked(asked); val lately = all.firstOrNull { it.id == LATELY }?.all.orEmpty().mapTo(HashSet()) { it.key }
        return everything.mapNotNull { p -> p.known.fits(q).takeIf { it >= least }?.let { p to it * 2 + if (p.key in lately) 1 else 0 } }.sortedByDescending { it.second }.map { it.first }
    }
    /** The packs still on the website that hold something for [asked], and how many each has. Hands in five shades count once. */
    fun further(asked: String): List<Pair<FreePack, Int>> { val q = StickerWords.Asked(asked); return away.filter { !it.id.startsWith("hands-") }.mapNotNull { p -> p.all.count { StickerWords.Known(it.find + it.means, listOf(it.face)).fits(q) >= WHOLE }.takeIf { it > 0 }?.let { p to it } }.sortedByDescending { it.second }.take(3) }
    companion object {
        const val LATELY = "lately"; const val MINE = "mine"; const val LIKED = "liked"; const val FLUENT = "fluent"; const val NOTO = "noto"
        fun pack(id: String) = "pack/$id"; fun free(id: String) = "noto/$id"
        fun of(own: List<Own>, fluent: List<Free>, noto: List<Free>, rows: List<FileRow>, used: List<String>, liked: List<String>, packs: List<Stickers.Pack>, free: List<FreePack> = emptyList(), here: Set<String> = emptySet()): Lots {
            val ours = own.map { Patch.Ours(it) }; val still = fluent.map { Patch.Others(it) }; val moving = noto.map { Patch.Others(it) }; val loaded = free.filter { it.id in here }.map { p -> Lot(free(p.id), p.name, p.all.map { Patch.Others(it) }, "Google") }
            val files = rows.associateBy { it.name }; val brought = packs.map { p -> Lot(pack(p.id), p.title, p.items.mapNotNull { i -> files[i.hash]?.let { Patch.Kept(it, i.emoji, p.title) } }, p.author) }
            val inPack = packs.flatMapTo(HashSet()) { p -> p.items.map { it.hash } }; val mine = rows.filter { it.name !in inPack }.map { Patch.Kept(it, emptyList(), "") }
            val everything = mine + ours + moving + loaded.flatMap { it.all } + still + brought.flatMap { it.all }; val by = everything.associateBy { it.key }
            val groups = ours.groupBy { it.o.pack }
            return Lots((listOf(Lot(LATELY, "Used lately", used.mapNotNull { by[it] }.take(12)), Lot(MINE, "My own", mine), Lot(LIKED, "Favourites", liked.mapNotNull { by[it] })) +
                Yarnfolk.PACKS.map { Lot(it.id, it.name, groups[it.id].orEmpty()) } + Lot(NOTO, "Noto Emoji", moving, "Google") + loaded + Lot(FLUENT, "Fluent Emoji", still, "Microsoft") + brought).filter { it.all.isNotEmpty() }, everything, free.filter { it.id !in here })
        }
    }
}

/** The shelf as it is, kept up to date. Null until it was read. */
@Composable
internal fun rememberLots(): Lots? {
    val a = LocalActs.current; val c = LocalContext.current; val e = a.engine; val sets = a.graph.freeSets
    val lots by produceState<Lots?>(null, e) {
        val own = Yarnfolk.all(c); sets.look()
        combine(a.dao.shelfFlow(), e.stickers.used, e.stickers.liked, e.stickers.packs, sets.here) { rows, used, liked, packs, here -> withContext(Dispatchers.Default) { Lots.of(own, sets.fluent, sets.noto, rows.filter { it.state == FileState.READY }, used, liked, packs, sets.packs, here) } }.collect { value = it }
    }
    return lots
}

/** The small pictures of the shelf: made beside the screen, two at a time, and only for what is seen. */
internal object Smalls {
    private val kept = object : LruCache<String, ImageBitmap>(12 shl 20) { override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 }
    private val hands = Semaphore(2)
    fun known(p: Patch, side: Int): ImageBitmap? = kept.get("${p.key}/$side")
    suspend fun get(c: Context, a: Acts, p: Patch, side: Int): ImageBitmap? = known(p, side) ?: hands.withPermit { withContext(Dispatchers.Default) {
        runCatching {
            when (p) {
                is Patch.Ours -> Yarnfolk.drawn(c, p.o).bitmap(side)
                is Patch.Others -> a.graph.freeSets.let { if (p.moves) it.moving(p.f).bitmap(side) else decode({ it.still(p.f).inputStream() }, side) }
                is Patch.Kept -> decode({ a.engine.media.open(p.f) }, side)
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()?.asImageBitmap()?.also { it.prepareToDraw(); kept.put("${p.key}/$side", it) }
    } }
}

/** One sticker as it lies there. While it [plays] it moves [round] once, or without an end; else it is its first picture. */
@Composable
internal fun PatchPicture(p: Patch, modifier: Modifier, plays: Boolean = false, round: Boolean = true, side: Int = with(LocalDensity.current) { 104.dp.roundToPx() }.coerceAtMost(288)) {
    val c = LocalContext.current; val a = LocalActs.current
    val small by produceState(Smalls.known(p, side), p.key, side) { if (value == null) value = Smalls.get(c, a, p, side) }
    if (p !is Patch.Kept) {
        var now by remember(p.key) { mutableStateOf<ImageBitmap?>(null) }
        // Every moment is painted beside the screen: its edges are smooth on every phone, and the page itself has next to nothing to do.
        LaunchedEffect(p.key, plays, round, side) {
            now = null; if (!plays || !p.moves) return@LaunchedEffect
            val x = a.graph.painted(p) ?: return@LaunchedEffect; val sheets = withContext(Dispatchers.Default) { TwoSheets(side) }; val seen = Array(2) { sheets[it].asImageBitmap() }
            val from = withInfiniteAnimationFrameMillis { it }; var last = from - FRAME; var on = true
            while (on) {
                val at = withInfiniteAnimationFrameMillis { it }; if (at - last < FRAME) continue
                last = at; val r = (at - from) / x.millis.toFloat(); on = !round || r < 1f
                now = seen[withContext(Dispatchers.Default) { sheets.next(x, if (round) r.coerceAtMost(1f) else r % 1f) }]
            }
        }
        return Box(modifier) { (now ?: small)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
    }
    val film by produceState<Drawable?>(null, p.key, plays) { value = if (plays && p.moves && Build.VERSION.SDK_INT >= 28) withContext(Dispatchers.IO) { runCatching { movingPicture(a.engine.media.open(p.f).use { it.readBytes() }) }.getOrNull() }.takeIf { it is AnimatedImageDrawable } else null }
    Box(modifier) {
        val x = film
        if (x != null) AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }, Modifier.fillMaxSize(), update = { v -> v.setImageDrawable(x); if (Build.VERSION.SDK_INT >= 28) (x as? AnimatedImageDrawable)?.start() })
        else small?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}
/** Fifteen pictures a second are enough for a small one that moves softly, and leave a slow phone its breath. */
private const val FRAME = 66L

/** What paints [p], or null for a file and for one that cannot be read. */
private suspend fun app.relay.Graph.painted(p: Patch): Painted? = try { when (p) { is Patch.Ours -> Yarnfolk.drawn(app, p.o); is Patch.Others -> if (p.moves) freeSets.moving(p.f) else null; is Patch.Kept -> null } } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { null }

/** Sends what lies in the shelf. One of the library is made an ordinary picture file first, so everybody sees it, whatever version they have. */
internal suspend fun Acts.sendPatch(chat: String, p: Patch, reply: Message?) {
    val f = when (p) {
        is Patch.Kept -> { chats.sendSticker(chat, p.f, reply); engine.stickers.use(p.key); return }
        is Patch.Ours -> Yarnfolk.file(graph.app, p.o)
        is Patch.Others -> if (p.moves) Yarnfolk.file(graph.app, p.id) { graph.freeSets.moving(p.f) } else withContext(Dispatchers.IO) { graph.freeSets.still(p.f) }
    }.let { b -> val l = app.relay.core.Webp.look(b); engine.media.prepare(FileKind.STICKER, "image/webp", width = l.width, height = l.height) { it.write(b) } }
    chats.send(chat, "", listOf(f.copy(name = StickerName.of(p.id, p.means))), reply)
    engine.stickers.use(p.key)
}

/** What a screen reader says of a sticker in a chat. */
internal fun stickerSays(f: FileRow) = StickerName.read(f.name)?.means?.takeIf { it.isNotEmpty() }?.let { "Sticker: $it" } ?: "Sticker"

/** A name for the file when it leaves the app: never the one it has on the way. */
internal fun plainName(f: FileRow): String {
    if (f.kind != FileKind.STICKER) return f.name.ifEmpty { "file" }
    val means = StickerName.read(f.name)?.means.orEmpty().filter { it.isLetterOrDigit() || it == ' ' }.trim()
    return (if (means.isEmpty()) "sticker" else "sticker $means") + if (f.mime == "image/png") ".png" else ".webp"
}

/** Stickers: made here, of our own packs, of the free sets and brought in. [at]: the pack it opens at; [onAt] says that it was shown. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun StickerShelf(chat: String, reply: () -> Message?, modifier: Modifier, at: String? = null, onAt: () -> Unit = {}, onSent: () -> Unit) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = Ui.c; val tap = haptics(); val still = Ui.still
    val lots = rememberLots(); val dye = dyeOf(chat).solid; val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    var asks by rememberSaveable { mutableStateOf(false) }; var words by rememberSaveable { mutableStateOf("") }
    var held by remember { mutableStateOf<Patch?>(null) }; var going by remember { mutableStateOf<String?>(null) }; var drop by remember { mutableStateOf<Lot?>(null) }
    val found by produceState<List<Patch>?>(null, words, lots, asks) { value = if (!asks || words.isBlank()) null else { delay(80); withContext(Dispatchers.Default) { lots?.find(words) } } }
    val more by produceState(emptyList<Pair<FreePack, Int>>(), words, lots, asks) { value = if (!asks || words.isBlank()) emptyList() else { delay(80); withContext(Dispatchers.Default) { lots?.further(words).orEmpty() } } }
    BackHandler(asks) { asks = false; words = "" }
    fun send(p: Patch) {
        if (going != null) return // it is being made: a second touch would send it twice
        going = p.key; tap.play(Tap.SEND); val r = reply()
        a.run { try { sendPatch(chat, p, r) } finally { going = null } }; onSent()
    }
    LaunchedEffect(found) { if (found != null) grid.scrollToItem(0) } // the best find stands first, however far down the shelf was
    // Where every lot begins in the grid, for the row of signs.
    val heads = remember(lots) { val m = ArrayList<Pair<String, Int>>(); var i = 2; lots?.all?.forEach { l -> m += l.id to i; i += 1 + l.all.size }; m }
    val now by remember(heads) { derivedStateOf { heads.lastOrNull { it.second <= grid.firstVisibleItemIndex }?.first } }
    LaunchedEffect(at, heads) { if (at != null) heads.firstOrNull { it.first == at }?.let { asks = false; grid.scrollToItem(it.second); onAt() } }

    // Three of those that are seen move, then the next three; nothing moves while the shelf is moved, or for whoever wants it calm.
    var plays by remember { mutableStateOf(emptySet<Any>()) }
    LaunchedEffect(lots, still) {
        if (still || lots == null) { plays = emptySet(); return@LaunchedEffect }
        var last = -1
        while (true) {
            if (grid.isScrollInProgress) { plays = emptySet(); androidx.compose.runtime.snapshotFlow { grid.isScrollInProgress }.first { !it }; delay(350) }
            val seen = grid.layoutInfo.let { l -> l.visibleItemsInfo.filter { it.offset.y >= l.viewportStartOffset && it.offset.y + it.size.height <= l.viewportEndOffset && (it.contentType as? String) == MOVES } }
            if (seen.isEmpty()) { delay(400); continue }
            val next = (seen.filter { it.index > last } + seen).distinctBy { it.index }.take(3); last = next.last().index; plays = next.mapTo(HashSet()) { it.key }
            val long = next.maxOf { x -> lots.at(x.key)?.millis ?: 0 }.coerceIn(2_400, 8_000) / 100
            var n = 0; while (n++ < long && !grid.isScrollInProgress) delay(100)
        }
    }

    @Composable fun one(p: Patch, key: Any) {
        val mine = p is Patch.Kept
        val edge by produceState<Float?>(null, p.key) { if (mine) value = Smalls.get(a.graph.app, a, p, 96)?.let { b -> withContext(Dispatchers.Default) { runCatching { upper(b.asAndroidBitmap()) }.getOrNull() } } }
        Box(Modifier.aspectRatio(1f).clip(Shape.m).combinedClickable(onClickLabel = "Send", onLongClickLabel = "More", onLongClick = { tap.play(Tap.LONG); held = p }) { send(p) }.semantics { contentDescription = p.says }.drawWithContent {
            drawContent()
            val e = edge ?: return@drawWithContent // one's own are held by a stitch
            val room = 5.dp.toPx(); val r = 7.dp.toPx(); val lean = 2.dp.toPx(); val x = size.width / 2; val y = maxOf(room + e * (size.height - 2 * room) + 3.dp.toPx(), r + 1.dp.toPx())
            drawLine(Color.Black.copy(alpha = 0.28f), Offset(x - lean + 1.dp.toPx(), y - r + 1.5.dp.toPx()), Offset(x + lean + 1.dp.toPx(), y + r + 1.5.dp.toPx()), 3.2.dp.toPx(), StrokeCap.Round)
            drawLine(dye, Offset(x - lean, y - r), Offset(x + lean, y + r), 3.2.dp.toPx(), StrokeCap.Round)
        }.padding(if (mine) 5.dp else 2.dp), Alignment.Center) {
            PatchPicture(p, Modifier.fillMaxSize(), key in plays)
            if (going == p.key) Spinner(28.dp, c.text)
        }
    }

    Column(modifier.cloth(linen())) {
        if (asks) {
            val focus = remember { FocusRequester() }; LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(words, { words = it.take(40) }, "", Modifier.weight(1f).focusRequester(focus), hint = "A word or an emoji", start = { Glyph(R.drawable.ic_search, tint = c.text2) })
                IconBtn(R.drawable.ic_close, "End the search") { asks = false; words = "" }
            }
        }
        // Never at the lower edge: there Android takes a finger that moves sideways for its own way to the next app, and the row stood still.
        if (!asks) LotRow(lots, now, { asks = true }, { nav.go(Page.Bring()) }, { nav.go(Page.Packs()) }) { id -> scope.launch { heads.firstOrNull { it.first == id }?.let { grid.scrollToItem(it.second) } } }
        val list = found
        LazyVerticalGrid(GridCells.Adaptive(84.dp), Modifier.fillMaxWidth().weight(1f), grid, PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val all: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan) = { GridItemSpan(maxLineSpan) }
            if (list != null) {
                items(list, { "found/${it.key}" }, contentType = { if (it.moves) MOVES else "still" }) { one(it, "found/${it.key}") }
                if (list.isEmpty() && more.isEmpty()) item("nothing", all) { Say("Nothing is found for this word. Try another one, in English, Tamil or Hindi, also in Latin letters: laugh, sirippu, hasi.", Type.body, Modifier.padding(8.dp), c.text) }
                items(more, { "more/${it.first.id}" }, { all() }) { (p, n) -> Column(Modifier.clip(Shape.m).background(c.surface).clickable(role = Role.Button) { nav.go(Page.Packs(p.id)) }.padding(14.dp).fillMaxWidth()) { Say(p.name, Type.titleSmall, color = c.text); Say("$n more ${if (n == 1) "fits" else "fit"} in this pack, which is not on this phone yet", Type.bodySmall, color = c.text2) } }
                return@LazyVerticalGrid
            }
            item("make", all) { MakeRow(chat, onSent) }
            item("space", all) { Box(Modifier) }
            lots?.all?.forEach { l ->
                item("head/${l.id}", all) { LotHead(l) { drop = l } }
                items(l.all, { "${l.id}/${it.key}" }, contentType = { if (it.moves) MOVES else "still" }) { one(it, "${l.id}/${it.key}") }
            }
            if (lots != null) item("packs", all) { Column(Modifier.padding(top = 8.dp).clip(Shape.m).background(c.surface).clickable(role = Role.Button) { nav.go(Page.Packs()) }.padding(14.dp).fillMaxWidth()) { Say("More packs", Type.titleSmall, color = c.text); Say(if (lots.away.isEmpty()) "All of them are on this phone" else "${lots.away.sumOf { it.all.size }} more that move, to load from our website", Type.bodySmall, color = c.text2) } }
            if (lots != null) item("bring", all) { Column(Modifier.padding(top = 8.dp).clip(Shape.m).background(c.surface).clickable(role = Role.Button) { nav.go(Page.Bring()) }.padding(14.dp).fillMaxWidth()) { Say("Bring in stickers", Type.titleSmall, color = c.text); Say("From a sticker file, pictures or a folder on this phone", Type.bodySmall, color = c.text2) } }
        }
    }
    held?.let { p -> PatchSheet(p, lots, { held = null }, { held = null; send(p) }) { id -> held = null; asks = false; words = ""; scope.launch { heads.firstOrNull { it.first == id }?.let { grid.scrollToItem(it.second) } } } }
    drop?.let { l -> val free = l.id.startsWith("noto/"); Ask("Remove ${l.name}?", if (free) "You can load it again at any time." else "${plural(l.all.size, "sticker")} go from this phone. Chats where you sent them keep them.", "Remove", onNo = { drop = null }) { drop = null; a.run { if (free) graph.freeSets.drop(l.id.removePrefix("noto/")) else engine.stickers.dropPack(l.id.removePrefix("pack/")) } } }
}
/** The kind of a place in the grid that holds something that can move. */
private const val MOVES = "moves"

/** How high the shelf is: more on a tall page, less while the keyboard writes what is looked for. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun shelfHigh(): androidx.compose.ui.unit.Dp {
    val page = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    return if (WindowInsets.isImeVisible) 216.dp.coerceAtMost(page * 0.36f) else if (page >= 700.dp) 348.dp else 280.dp.coerceAtMost(page * 0.6f)
}

/** The two that nobody else has: a sheet with a drawing on it, and a photo that is being cut out. */
@Composable
private fun MakeRow(chat: String, onSent: () -> Unit) {
    val nav = LocalNav.current; val c = Ui.c; val a = LocalActs.current
    val photo = rememberGallery(1) { all -> all.firstOrNull()?.let { u -> a.run { val f = cutFrom(u) ?: return@run say("This picture is empty, so it cannot be a sticker."); chats.keepSticker(engine.media.copy(f)); chats.send(chat, "", listOf(f)); engine.stickers.use(Stickers.Key.file(f.hash)) }; onSent() } }
    val thread = Ui.dye.solid; val big = LocalDensity.current.fontScale > 1.45f
    @Composable fun way(name: String, m: Modifier, go: () -> Unit, scene: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) =
        Row(m.heightIn(min = 72.dp).clip(Shape.m).background(c.surface).dashed(if (c.dark) c.text else c.text2, 16.dp).clickable(role = Role.Button, onClick = go).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Canvas(Modifier.size(48.dp)) { scene() }
            Whole(name, Type.titleSmall, Modifier.weight(1f), c.text, 0.6f, lines = 2)
        }
    val draw: @Composable (Modifier) -> Unit = { m -> way("Draw one", m, { nav.go(Page.Sketch(chat)) }) { sketchScene(thread, c.text) } }
    val from: @Composable (Modifier) -> Unit = { m -> way("From a photo", m, { photo.open() }) { photoScene(thread, c.text, c.surface3, c.surface) } }
    if (big) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { draw(Modifier.fillMaxWidth()); from(Modifier.fillMaxWidth()) }
    else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { draw(Modifier.weight(1f)); from(Modifier.weight(1f)) }
}

/** The photo as a sticker, as "Send as sticker" makes it. */
private suspend fun Acts.cutFrom(u: Uri): FileRow? {
    val b = withContext(Dispatchers.IO) { decode({ graph.app.contentResolver.openInputStream(u) ?: throw java.io.IOException("closed") }, 640) } ?: return null
    return Cut.sticker(engine, Cut.rounded(b))
}

/** A laughing face, half drawn, with the needle that draws it. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.sketchScene(thread: Color, ink: Color) {
    val u = size.width / 48; fun p(x: Float, y: Float) = Offset(x * u, y * u)
    val w = androidx.compose.ui.graphics.drawscope.Stroke(3.2f * u, cap = StrokeCap.Round)
    drawArc(thread, -60f, 285f, false, p(5f, 9f), androidx.compose.ui.geometry.Size(34 * u, 34 * u), style = w)
    drawCircle(ink, 2.2f * u, p(16f, 22f)); drawCircle(ink, 2.2f * u, p(28f, 22f))
    drawArc(ink, 20f, 140f, false, p(14f, 21f), androidx.compose.ui.geometry.Size(16 * u, 14 * u), style = androidx.compose.ui.graphics.drawscope.Stroke(2.6f * u, cap = StrokeCap.Round))
    drawLine(ink, p(31f, 12.5f), p(45f, 3f), 3.4f * u, StrokeCap.Round); drawCircle(thread, 1.3f * u, p(43f, 4.4f))
}

/** A photo with a hill and a sun, and the round piece that is cut out of it. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.photoScene(thread: Color, ink: Color, ground: Color, paper: Color) {
    val u = size.width / 48; fun p(x: Float, y: Float) = Offset(x * u, y * u)
    val s = androidx.compose.ui.geometry.Size(38 * u, 32 * u); val r = androidx.compose.ui.geometry.CornerRadius(6 * u)
    drawRoundRect(ground, p(3f, 9f), s, r); drawRoundRect(ink, p(3f, 9f), s, r, androidx.compose.ui.graphics.drawscope.Stroke(2.4f * u))
    drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(5 * u, 37 * u); lineTo(16 * u, 24 * u); lineTo(23 * u, 31 * u); lineTo(29 * u, 26 * u); lineTo(39 * u, 37 * u) }, ink, style = androidx.compose.ui.graphics.drawscope.Stroke(2.4f * u, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    drawCircle(paper, 10.5f * u, p(35f, 15f)); drawCircle(thread, 10.5f * u, p(35f, 15f), style = androidx.compose.ui.graphics.drawscope.Stroke(2.6f * u, cap = StrokeCap.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4 * u, 4.2f * u))))
    drawCircle(ink, 1.7f * u, p(32f, 13.5f)); drawCircle(ink, 1.7f * u, p(38f, 13.5f)); drawArc(ink, 20f, 140f, false, p(31f, 13f), androidx.compose.ui.geometry.Size(8 * u, 7 * u), style = androidx.compose.ui.graphics.drawscope.Stroke(2f * u, cap = StrokeCap.Round))
}

@Composable
private fun LotHead(l: Lot, onDrop: () -> Unit) {
    val c = Ui.c; val pack = l.id.startsWith("pack/"); val away = pack || l.id.startsWith("noto/")
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Say(l.name, Type.titleSmall, Modifier.semantics { heading() }, c.text, 2)
            if (l.by.isNotEmpty()) Say(if (pack) l.by else "Free pictures by ${l.by}", Type.caption, color = c.text2, lines = 1)
        }
        if (away) IconBtn(R.drawable.ic_delete, "Remove the pack ${l.name}", tint = c.text2, size = 20.dp, onClick = onDrop)
    }
}

/** The signs of all lots in one row over the stickers; the first is the search. */
@Composable
private fun LotRow(lots: Lots?, now: String?, onSearch: () -> Unit, onBring: () -> Unit, onPacks: () -> Unit, onGo: (String) -> Unit) {
    val c = Ui.c; val row = rememberLazyListState(); val all = lots?.all.orEmpty()
    LaunchedEffect(all.firstOrNull()?.id) { if (now == null && !row.isScrollInProgress) row.scrollToItem(0) } // what was used lately comes in at the front: without this it lay hidden to the left
    LaunchedEffect(now) { val i = all.indexOfFirst { it.id == now }; if (i >= 0 && row.layoutInfo.visibleItemsInfo.let { v -> v.none { it.index == i } || v.last().index == i }) row.scrollToItem(maxOf(0, i - 2)) }
    Row(Modifier.fillMaxWidth().background(c.surface), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(R.drawable.ic_search, "Search stickers", onClick = onSearch)
        LazyRow(Modifier.weight(1f), row) {
            itemsIndexed(all, { _, l -> l.id }) { _, l ->
                val on = l.id == now
                Box(Modifier.size(48.dp).clickable(role = Role.Tab) { onGo(l.id) }.semantics { contentDescription = l.name; selected = on }.padding(4.dp).clip(Shape.s).background(if (on) c.surface3 else Color.Transparent), Alignment.Center) {
                    when (l.id) {
                        Lots.LATELY -> Glyph(R.drawable.ic_history, tint = c.text); Lots.MINE -> Glyph(R.drawable.ic_draw, tint = c.text); Lots.LIKED -> Glyph(R.drawable.ic_favorite, tint = c.text)
                        else -> l.all.firstOrNull()?.let { PatchPicture(it, Modifier.size(34.dp)) } ?: Glyph(R.drawable.ic_download, tint = c.text)
                    }
                }
            }
            if (lots != null) item("packs") { IconBtn(R.drawable.ic_download, "More packs", onClick = onPacks) }
        }
        IconBtn(R.drawable.ic_add, "Bring in stickers", onClick = onBring)
    }
}

/** A sticker held for longer: large, and what can be done with it. */
@Composable
private fun PatchSheet(p: Patch, lots: Lots?, onClose: () -> Unit, onSend: () -> Unit, onPack: (String) -> Unit) {
    val a = LocalActs.current; val liked by a.engine.stickers.liked.collectAsStateWithLifecycle(emptyList()); var sure by remember { mutableStateOf(false) }
    val lot = lots?.packOf(p); val on = p.key in liked
    Sheet(onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PatchPicture(p, Modifier.size(208.dp).semantics { contentDescription = p.says }, !Ui.still, round = false, side = with(LocalDensity.current) { 208.dp.roundToPx() }.coerceAtMost(512))
            if (p.means.isNotEmpty()) Say(p.means.replaceFirstChar { it.uppercase() }, Type.title, Modifier.padding(top = 6.dp))
            if (lot != null) Say(if (lot.by.isEmpty()) lot.name else "${lot.name} · ${lot.by}", Type.bodySmall, color = Ui.c.text2)
        }
        Button("Send", Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), onClick = onSend)
        Item(if (on) "Take out of the favourites" else "Add to the favourites", icon = if (on) R.drawable.ic_favorite_fill else R.drawable.ic_favorite) { a.run { engine.stickers.like(p.key, !on) }; onClose() }
        if (lot != null && lot.id != Lots.MINE) Item("Show the pack", lot.name, R.drawable.ic_sticker) { onPack(lot.id) }
        if (p is Patch.Kept) Item("Remove", icon = R.drawable.ic_delete, danger = true) { sure = true }
    }
    if (sure && p is Patch.Kept) Ask("Remove this sticker?", "It stays in chats where you sent it.", "Remove", onNo = { sure = false }) { sure = false; onClose(); a.run { engine.stickers.drop(p.f) } }
}

/** One quiet row above the field while a short word stands there that a sticker could say. [onSend] takes the word out of the field. */
@Composable
internal fun StickerHints(text: androidx.compose.foundation.text.input.TextFieldState, onSend: (Patch) -> Unit) {
    val a = LocalActs.current; val now by remember(text) { derivedStateOf { StickerWords.hint(text.text.toString()) } }; val word = now ?: return
    val lots = rememberLots() ?: return
    val fit by produceState(emptyList<Patch>(), word, lots) { delay(250); value = withContext(Dispatchers.Default) { lots.find(word, WHOLE).take(8) } }
    if (fit.isEmpty()) return
    val send by rememberUpdatedState(onSend)
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(fit, { _, p -> p.key }) { _, p -> Box(Modifier.size(56.dp).clip(Shape.s).clickable(onClickLabel = "Send", role = Role.Button) { send(p) }.semantics { contentDescription = p.says }.padding(3.dp)) { PatchPicture(p, Modifier.fillMaxSize()) } }
        }
        IconBtn(R.drawable.ic_close, "No stickers while writing", tint = Ui.c.text2, size = 18.dp) { a.run { engine.save { it.copy(stickerHints = false) }; say("Off. Settings, Chats, turns it on again.", "Undo") { a.run { engine.save { it.copy(stickerHints = true) } } } } }
    }
}
/** A whole word, or one that sounds the same: the beginning of a word is not enough while somebody writes. */
private const val WHOLE = 4

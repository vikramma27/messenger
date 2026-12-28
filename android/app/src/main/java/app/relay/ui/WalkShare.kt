package app.relay.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.DayPart
import app.relay.core.Extra
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Message
import app.relay.core.Span
import app.relay.core.WalkCard
import app.relay.core.WalkPlan
import app.relay.core.json
import app.relay.work.ShareProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate

/** A sticker of the person's own on the card, by its number on the shelf. */
private class Stuck(val id: Long, x: Float, y: Float, wide: Float) { var x by mutableStateOf(x); var y by mutableStateOf(y); var wide by mutableStateOf(wide) }
private const val MOST_STICKERS = 3
private const val MOST_WORDS = 80

/**
 * Makes a card of the walk. What stands on it is chosen here, thing by thing, and the preview is the picture itself: it is drawn by the same code that
 * makes the file. Nothing leaves the phone before one of the three buttons at the foot is pressed.
 */
@Composable
fun WalkMakePage(from: Page.WalkMake) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current; val e = a.engine; val measure = rememberTextMeasurer(64)
    var span by rememberSaveable { mutableIntStateOf(from.span) }; var part by rememberSaveable { mutableIntStateOf(from.part) }; var day by rememberSaveable { mutableStateOf(from.day) }
    var look by rememberSaveable { mutableIntStateOf(0) }; var dye by rememberSaveable { mutableIntStateOf(WALK_DYE) }; var joke by rememberSaveable { mutableIntStateOf(0) }; var words by rememberSaveable { mutableStateOf("") }
    var put by rememberSaveable { mutableStateOf(listOf(Put.STEPS.ordinal, Put.WAY.ordinal, Put.HOURS.ordinal)) }; var photo by rememberSaveable { mutableStateOf<Uri?>(null) }; var camera by rememberSaveable { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    val stuck = rememberSaveable(saver = listSaver({ l -> l.flatMap { listOf(it.id.toDouble(), it.x.toDouble(), it.y.toDouble(), it.wide.toDouble()) } }, { l -> mutableStateListOf<Stuck>().apply { l.chunked(4).forEach { add(Stuck(it[0].toLong(), it[1].toFloat(), it[2].toFloat(), it[3].toFloat())) } } })) { mutableStateListOf<Stuck>() }
    val plan by remember { e.walks.plan }.collectAsStateWithLifecycle(null); val slot = rememberSlot(null); val s = Span.entries[span]; val p = DayPart.entries[part]; val begin = s.begin(LocalDate.ofEpochDay(day), firstOfWeek())
    val x = rememberStroll(s, p, begin, slot, plan ?: WalkPlan())
    val back by produceState<ImageBitmap?>(null, photo) { value = photo?.let { u -> runCatching { Attach.bitmap(c, u, CARD_HIGH).asImageBitmap() }.getOrElse { photo = null; a.say("This picture cannot be opened."); null } } }
    val shelf by remember { a.dao.shelfFlow() }.collectAsStateWithLifecycle(emptyList())
    val seen = rememberStickers(shelf.filter { f -> stuck.any { it.id == f.id } })
    val chosen = Put.entries.filter { it.ordinal in put }.toSet(); val card = x?.let { cardOf(look, it, chosen) }; val ready = card != null && !x.empty && chosen.isNotEmpty()
    // By day and by night the same: the other person has another phone.
    val art = card?.let { CardArt(it, Day.dyes[dye], back, words, stuck.mapNotNull { w -> seen[w.id]?.let { Placed(w.id, it, w.x, w.y, w.wide) } }, joke) }
    val gallery = rememberGallery(1, onCamera = { camera = true }) { photo = it.first() }

    suspend fun made(): ByteArray { val now = art!!; return withContext(Dispatchers.Default) { ByteArrayOutputStream().also { o -> now.picture(measure).asAndroidBitmap().compress(Bitmap.CompressFormat.JPEG, 93, o) }.toByteArray() } }
    suspend fun file(): Uri { val b = made(); return withContext(Dispatchers.IO) { Uri.fromFile(Taken.fresh(c, video = false, vault = false).also { it.writeBytes(b) }) } }
    fun go(what: suspend () -> Unit) { if (busy || !ready || (photo != null && back == null)) return; busy = true; a.run { try { what() } finally { busy = false } } }

    val preview = @Composable { m: Modifier -> CardView(art, measure, stuck, m) }
    val foot = @Composable { Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp).safeBottom(), Arrangement.spacedBy(8.dp)) {
        if (!ready && x != null) Say(if (x.empty) "Nothing is known of this time. Choose another one." else "Choose at least one thing for the card.", Type.bodySmall, color = Ui.c.text2)
        Button("Send to a chat", Modifier.fillMaxWidth(), enabled = ready, busy = busy, icon = R.drawable.ic_forward) { val w = card; go { nav.go(Page.Share(Outside.keep("", listOf(file()), walk = w))) } }
        Pair2({ m -> Button("My status", m, Btn.TONAL, enabled = ready && !busy, icon = R.drawable.ic_status, tight = true) { go { StatusDraft.picked = listOf(file()); nav.go(Page.NewStatus(false)) } } },
            { m -> Button("Another app", m, Btn.TONAL, enabled = ready && !busy, icon = R.drawable.ic_share, tight = true) { go { val b = made(); ShareProvider.send(c, listOf(Triple("walk.jpg", "image/jpeg") { ByteArrayInputStream(b) })) } } })
    } }
    val choices = @Composable {
        Looks(look, card, dye, measure) { look = it }
        if (look == 1 || look == 2 || look == 4 || look == 5) Button(if (look == 2) "Another honour" else "Another line", Modifier.padding(horizontal = 16.dp), Btn.TONAL, small = true, icon = R.drawable.ic_casino) { joke++ }
        Section("What goes on it")
        Card { Put.entries.forEachIndexed { i, q -> if (i > 0) Line(); val on = q.ordinal in put; Toggle(q.word(s), x?.let { if (it.empty) null else worth(q, it) }, on) { put = if (it) put + q.ordinal else put - q.ordinal } } }
        Say("Only what is switched on here is sent, in the picture and beside it.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        Section("Which time")
        Segment(Span.entries.map { it.word }, span, Modifier.padding(horizontal = 16.dp)) { span = it }
        PartChips(p) { part = it.ordinal }
        Say("${cardWords(s, p, begin)}. ${hoursWords(c, p)}", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        Section("Behind it")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            Chip("Cloth", on = photo == null) { photo = null }; Chip("A photo", on = photo != null, icon = R.drawable.ic_image) { gallery.open() }; Chip("Camera", icon = R.drawable.ic_photo_camera) { camera = true }
        }
        Column(Modifier.padding(horizontal = 16.dp)) { Swatches(dye) { dye = it } }
        Section("Words and stickers")
        Field(words, { words = it.replace('\n', ' ').take(MOST_WORDS) }, "Your words", Modifier.padding(horizontal = 16.dp), hint = "Sewn on at the foot", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        if (shelf.isEmpty()) Say("Stickers you keep in a chat can be put on here, too.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { shelf.take(40).forEachIndexed { i, f ->
                val on = stuck.any { it.id == f.id }
                Box(Modifier.size(64.dp).clip(Shape.m).then(if (on) Modifier.border(2.dp, Ui.dye.solid, Shape.m) else Modifier).clickable(role = Role.Checkbox, onClickLabel = if (on) "Take it off" else "Put it on") {
                    if (on) stuck.removeAll { it.id == f.id } else if (stuck.size < MOST_STICKERS) stuck += Stuck(f.id, 0.76f - 0.24f * stuck.size, 0.5f, 0.3f) else a.say("$MOST_STICKERS stickers fit on a card.")
                }.semantics { contentDescription = "Sticker ${i + 1}" + if (on) ", on the card" else "" }.padding(4.dp)) { Picture(f, Modifier.fillMaxSize(), androidx.compose.ui.layout.ContentScale.Fit, 160) }
            } }
            if (stuck.isNotEmpty()) Say("Push them on the card with a finger, make them larger with two.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        }
        Spacer(Modifier.height(16.dp))
    }
    Dyed(Ui.c.dyes[WALK_DYE]) { Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("A card of your walk", onBack = { nav.back() })
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val high = maxHeight
            if (maxWidth > maxHeight || maxWidth >= 700.dp) Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(0.8f).fillMaxHeight().padding(16.dp), Alignment.Center) { preview(Modifier.aspectRatio(0.8f)) }
                Column(Modifier.weight(1f).fillMaxHeight()) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) { choices() }; foot() }
            } else Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Alignment.Center) { preview(Modifier.height((high * 0.56f).coerceIn(200.dp, 480.dp)).aspectRatio(0.8f, matchHeightConstraintsFirst = true)) }
                    choices()
                }
                foot()
            }
        }
    } }
    if (camera) Shutter({ camera = false }) { u -> camera = false; photo = u }
}

/** What a thing on the card would say. */
private fun worth(q: Put, x: app.relay.core.Stroll): String = when (q) { Put.STEPS -> many(x.sum.steps); Put.WAY -> "About ${wayWords(x.sum.meters.toLong())}"; Put.ENERGY -> "About ${many(x.sum.kcal.toLong())} kcal"; Put.TIME -> "About ${timeWords(x.sum.minutes)}"; Put.HOURS -> "As a band, without numbers" }

/** The pictures of the stickers that are on the card. */
@Composable
private fun rememberStickers(all: List<FileRow>): Map<Long, ImageBitmap> {
    val e = LocalActs.current.engine; val got by produceState(emptyMap<Long, ImageBitmap>(), all.map { it.id }) {
        value = withContext(Dispatchers.IO) { all.mapNotNull { f -> value[f.id]?.let { f.id to it } ?: runCatching { e.media.open(f).use { s -> s.readBytes() }.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()?.let { f.id to it } }.getOrNull() }.toMap() }
    }
    return got
}

/** The card as it will be. Its stickers follow the finger. */
@Composable
private fun CardView(art: CardArt?, m: TextMeasurer, stuck: List<Stuck>, modifier: Modifier) {
    val all by rememberUpdatedState(stuck); val now by rememberUpdatedState(art); val tap = haptics()
    val heard = art?.let { "Preview. ${heardOf(it.card)}" + (if (it.words.isBlank()) "" else ". Your words: ${it.words}") + (if (it.stickers.isEmpty()) "" else ". With ${plural(it.stickers.size, "sticker")}") }.orEmpty()
    Spacer(modifier.clip(Shape.m).semantics { contentDescription = heard }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false); val x = d.position.x / size.width; val y = d.position.y / size.height
            val s = all.lastOrNull { s -> val p = now?.stickers?.find { it.id == s.id } ?: return@lastOrNull false; val half = s.wide / 2; val high = half * p.image.height / p.image.width * 0.8f; kotlin.math.abs(x - s.x) < half && kotlin.math.abs(y - s.y) < high } ?: return@awaitEachGesture
            d.consume(); tap.play(Tap.PICK)
            do { val e = awaitPointerEvent(); val pan = e.calculatePan(); s.x = (s.x + pan.x / size.width).coerceIn(0.05f, 0.95f); s.y = (s.y + pan.y / size.height).coerceIn(0.05f, 0.95f); s.wide = (s.wide * e.calculateZoom()).coerceIn(0.12f, 0.7f); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
        }
    }.drawBehind { now?.let { card(it, m) } })
}

/** The looks, each as a small card of the very walk that is shown. */
@Composable
private fun Looks(at: Int, card: WalkCard?, dye: Int, m: TextMeasurer, onPick: (Int) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).selectableGroup(), Arrangement.spacedBy(10.dp)) {
    WALK_LOOKS.forEachIndexed { i, name ->
        Column(Modifier.widthIn(min = 76.dp).clip(Shape.m).selectable(i == at, role = Role.RadioButton) { onPick(i) }.padding(4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            val rim = if (i == at) Ui.dye.solid else Ui.c.line
            Spacer(Modifier.size(68.dp, 85.dp).clip(Shape.s).border(if (i == at) 3.dp else 1.dp, rim, Shape.s).drawWithCache { val art = card?.let { CardArt(it.copy(look = i), Day.dyes[dye]) }; onDrawBehind { art?.let { card(it, m) } } })
            Say(name, if (i == at) Type.captionBold else Type.caption, lines = 1)
        }
    }
}

// ---- a card that has come

/** The numbers beside a picture, if it is a card of somebody's walk. */
internal fun walkOf(m: Message): WalkCard? = if (m.extra.isEmpty()) null else runCatching { json.decodeFromString(Extra.serializer(), m.extra).walk }.getOrNull()

/** Those that were woven in already since the app was opened: scrolling back shows them as they are. */
private val woven = java.util.Collections.synchronizedSet(HashSet<String>())

/** The first time a card is on the screen, it is woven in row by row, as its maker saw the day being woven. Its picture is not changed by that. */
@Composable
internal fun Modifier.wovenIn(guid: String, card: WalkCard?, ready: Boolean): Modifier {
    if (card == null) return this
    val still = Ui.still; val dye = Ui.dye.solid; val share = remember(guid) { Animatable(if (still || guid in woven) 1f else 0f) }
    LaunchedEffect(guid, ready) { if (ready && share.value < 1f) { woven += guid; share.animateTo(1f, tween(1_500, 150, LinearEasing)) } }
    return if (share.value >= 1f || !ready) this else loomed(share::value, dye)
}

/** A card of somebody's walk, large: the picture, and the numbers that were sent with it, which count up. Nothing else is known of the walk, and the page does not pretend it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WalkSeenPage(chat: String, guid: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val still = Ui.still
    val got by produceState<Triple<Message, FileRow, String>?>(null, guid) { value = a.engine.tx { message(guid)?.takeIf { !it.deleted && it.chat == chat }?.let { m -> files(guid).firstOrNull()?.let { f -> Triple(m, f, if (m.mine) "" else contact(m.sender)?.shown.orEmpty()) } } }; if (value == null) nav.done(Page.WalkSeen(chat, guid)) }
    val (m, f, who) = got ?: return; val w = remember(m) { walkOf(m) } ?: return
    val dye = dyeOf(m.sender); val cloth = rememberCloth(); val share = remember { Animatable(if (still) 1f else 0f) }; LaunchedEffect(Unit) { if (share.value < 1f) share.animateTo(1f, tween(1_400, 200, LinearEasing)) }
    Dyed(dye) { PlaceStage(if (m.mine) "Your walk" else if (who.isEmpty()) "A walk" else "The walk of $who", dye, Figure.Icon(R.drawable.ic_steps), cloth = cloth, onBack = { nav.back() }, note = titleOf(w)) {
        Threaded(cloth, dye.solid, gap = 16.dp) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Alignment.Center) { Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(if (f.width > 0 && f.height > 0) (f.width.toFloat() / f.height).coerceIn(0.5f, 2f) else 0.8f).clip(Shape.l).clickable(onClickLabel = "Open the picture") { nav.go(Page.Viewer(f.id, chat)) }.semantics { contentDescription = heardOf(w) }) { Picture(f, Modifier.fillMaxSize(), side = 1080) } }
            val numbers = numbersOf(w); val u = share.value.let { 1f - (1f - it) * (1f - it) }
            if (numbers.isNotEmpty()) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(28.dp), Arrangement.spacedBy(12.dp)) {
                listOfNotNull(w.steps?.let { it to { n: Long -> many(n) to "steps" } }, w.meters?.let { it to { n: Long -> wayWords(n) to "about, on the way" } }, w.minutes?.let { it to { n: Long -> timeWords(n) to "about, on foot" } }, w.kcal?.let { it to { n: Long -> "${many(n)} kcal" to "about" } }).forEach { (n, say) ->
                    val end = say(n); Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "${end.first} ${end.second}" }) { Say(say((n * u).toLong()).first, Type.day, color = dye.solid); Say(end.second, Type.caption, color = Ui.c.text2) }
                }
            }
            if (w.bars.isNotEmpty()) {
                val loose = Ui.c.lineStrong; val pale = androidx.compose.ui.graphics.lerp(dye.solid, Ui.c.bg, 0.36f); val s = Span.entries[w.span]
                Spacer(Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(150.dp).semantics { contentDescription = "The ${when (s) { Span.DAY -> "hours"; Span.YEAR -> "months"; else -> "days" }} as a band" }.drawWithCache { val band = WalkBand(w.bars, size, density); onDrawBehind { band.draw(this, dye.solid, loose, share.value, second = pale) } })
            }
            Say("This is all that was sent.", Type.caption, Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp), Ui.c.text3)
        }
    } }
}

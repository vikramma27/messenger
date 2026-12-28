package app.relay.ui

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import android.provider.Settings.EXTRA_CHANNEL_ID
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.ChatKind
import app.relay.core.Settings
import app.relay.graph
import app.relay.work.Heard
import app.relay.work.Notifier
import app.relay.work.Tone
import app.relay.work.Voice
import app.relay.work.Volume
import app.relay.work.tone
import app.relay.work.withTone
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private val KINDS = listOf(Notifier.MESSAGES to "Messages", Notifier.GROUPS to "Groups", Notifier.CALLS to "Calls")

/** Plays a sound once so that the person can choose; [t] runs along with it, in seconds, and is below zero while nothing plays. */
@Stable
class Listen(private val c: Context) {
    var tone by mutableStateOf<String?>(null); private set
    var t by mutableFloatStateOf(-1f); internal set
    private var player: MediaPlayer? = null

    private var most = 12f

    /** False if the sound cannot be read. It is heard as it will be when it matters: at the volume the phone has for it, and at the person's own part of that. */
    fun play(what: String, ring: Boolean): Boolean { stop(); return start(Tone.uri(c, what, ring) ?: return true, if (ring) Heard.RING else Heard.MESSAGES, what, 12f) }

    /** A short example of one of the kinds under Volume. */
    fun sample(kind: Heard) {
        stop(); val s = c.graph.engine.settings.value
        fun own(name: String) = Uri.parse("android.resource://${c.packageName}/raw/$name")
        val uri = when (kind) { Heard.MESSAGES -> c.graph.notifier.sound(Notifier.MESSAGES, s) ?: c.graph.notifier.sound(Notifier.GROUPS, s); Heard.RING -> Tone.uri(c, s.ringTone, true); Heard.VOICES -> own("dialing"); Heard.EFFECTS -> own("turn") }
        if (uri != null) start(uri, kind, kind.name, 3f)
    }

    private fun start(uri: Uri, kind: Heard, name: String, seconds: Float): Boolean {
        val part = Volume.part(kind.of(c.graph.engine.settings.value)); val audio = c.getSystemService(AudioManager::class.java)
        val how = AudioAttributes.Builder().setUsage(when (kind) { Heard.MESSAGES -> AudioAttributes.USAGE_NOTIFICATION; Heard.RING -> AudioAttributes.USAGE_NOTIFICATION_RINGTONE; Heard.VOICES -> AudioAttributes.USAGE_VOICE_COMMUNICATION; Heard.EFFECTS -> AudioAttributes.USAGE_GAME }).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val p = runCatching { MediaPlayer.create(c, uri, null, how, audio.generateAudioSessionId()) }.getOrNull() ?: return false
        // Outside of a call its sound would come out of the part that is held to the ear.
        if (kind == Heard.VOICES && Build.VERSION.SDK_INT >= 28) audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).find { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { p.preferredDevice = it }
        p.setOnCompletionListener { if (player === it) stop() }
        p.setVolume(part, part)
        player = p; tone = name; most = seconds; p.start()
        return true
    }
    /** The clock of the page; ringtones of the phone can be whole songs. */
    internal fun at(seconds: Float) { t = seconds; if (seconds > most) stop() }

    fun stop() { player?.release(); player = null; tone = null; t = -1f }
}

/** [SoundsPage] for one chat: "chat:" and the chat's id. */
const val CHAT_SOUND = "chat:"

/** A [Listen] that stops when the page goes, and runs its clock while a sound plays. */
@Composable
internal fun rememberListen(): Listen {
    val c = LocalContext.current
    val listen = remember { Listen(c) }
    LifecycleResumeEffect(listen) { onPauseOrDispose { listen.stop() } }
    LaunchedEffect(listen.tone) {
        if (listen.tone == null) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) withFrameNanos { listen.at((it - start) / 1e9f) }
    }
    return listen
}

/** Our own list of the phone's sounds; [use] gets what was picked. */
@Composable
private fun rememberPicker(listen: Listen, ring: Boolean, use: (String) -> Unit): (String) -> Unit {
    var now by rememberSaveable { mutableStateOf<String?>(null) }
    now?.let { x -> TuneSheet(x, ring, listen, { now = null }, use) }
    return { listen.stop(); now = it }
}

private fun channelSettings(c: Context, channel: String) = runCatching { c.startActivity(Intent(ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, c.packageName).putExtra(EXTRA_CHANNEL_ID, channel)) }

@Composable
fun SoundsPage(kind: String) {
    if (kind.startsWith(CHAT_SOUND)) return ChatSounds(kind.removePrefix(CHAT_SOUND))
    val nav = LocalNav.current
    val a = LocalActs.current
    val c = LocalContext.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    var at by rememberSaveable { mutableIntStateOf(KINDS.indexOfFirst { it.first == kind }.coerceAtLeast(0)) }
    val what = KINDS[at].first
    val ring = what == Notifier.CALLS
    val listen = rememberListen()
    val (_, seen) = rememberAccess()
    val changed = remember(seen, s, what) { c.graph.notifier.changed(what, s) }
    fun use(tone: String) { a.run { engine.save { it.withTone(what, tone) } } }
    val pick = rememberPicker(listen, ring, { use(it) })
    Column(Modifier.fillMaxSize()) {
        TopBar("Sounds", { nav.back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).safeBottom(), horizontalAlignment = Alignment.CenterHorizontally) {
            SoundsBody(s, at, listen, changed, { listen.stop(); at = it }, { use(it) }, onPick = { pick(s.tone(what)) }, onSystem = { channelSettings(c, Notifier.channel(what, s)) })
        }
    }
}

/** The sound of one chat: one of our voices, the phone's, silence, or the same as all chats. A new sound gets a channel of its own. */
@Composable
private fun ChatSounds(chat: String) {
    val nav = LocalNav.current
    val a = LocalActs.current
    val c = LocalContext.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val x by remember(chat) { a.dao.chatFlow(chat) }.collectAsStateWithLifecycle(null)
    val listen = rememberListen()
    val item = x
    val group = item?.chat?.kind == ChatKind.GROUP
    val what = if (group) Notifier.GROUPS else Notifier.MESSAGES
    val own = item?.chat?.tone.orEmpty()
    fun use(tone: String) { a.run { chats.change(chat) { it.copy(tone = tone, toneRound = it.toneRound + 1) }; if (tone.isEmpty()) graph.notifier.dropOwn(chat) } }
    val pick = rememberPicker(listen, false, { use(it) })
    Column(Modifier.fillMaxSize()) {
        TopBar("Sound", { nav.back() }, note = item?.title)
        if (item == null) return@Column Skeleton()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).safeBottom(), horizontalAlignment = Alignment.CenterHorizontally) {
            Card(Modifier.padding(top = 8.dp, bottom = 4.dp)) { Choice("The same as all ${if (group) "groups" else "chats"}", Tone.title(c, s.tone(what), false), own.isEmpty()) { listen.stop(); use("") } }
            SoundsBody(s, KINDS.indexOfFirst { it.first == what }, listen, false, {}, { use(it) }, onPick = { pick(own) }, now = own.ifEmpty { "-" }, tabs = false,
                onSystem = { channelSettings(c, c.graph.notifier.channelOf(item.chat, s)) })
        }
    }
}

/** [changed]: the person has given this kind another sound, or none, in Android's own settings. */
@Composable
fun ColumnScope.SoundsBody(s: Settings, at: Int, listen: Listen, changed: Boolean, onTab: (Int) -> Unit, onUse: (String) -> Unit, onPick: () -> Unit, onSystem: () -> Unit,
    /** What is in use; for one chat it may be none of the choices. */ now: String = s.tone(KINDS[at].first), tabs: Boolean = true) {
    val c = LocalContext.current
    val (what, name) = KINDS[at]
    val ring = what == Notifier.CALLS
    if (tabs) Segment(KINDS.map { it.second }, at, Modifier.widthIn(max = 520.dp).padding(horizontal = 16.dp, vertical = 8.dp), onTab)
    val kind = if (ring) Heard.RING else Heard.MESSAGES
    SideKeys(kind)
    Column(Modifier.widthIn(max = 520.dp).padding(horizontal = 20.dp)) {
        Hushed(kind, Modifier.padding(vertical = 6.dp))
        if (kind.of(s) == 0) Say("At 0 under Volume: you hear nothing of it here either.", Type.bodySmall, Modifier.padding(vertical = 6.dp))
    }
    if (changed) Box(Modifier.padding(horizontal = 16.dp)) { NoticeCard("$name have another sound or importance in Android's settings. It counts until you use a voice here.", "Look") { onSystem() } }
    val pager = rememberPagerState(Voice.entries.indexOf(Tone.voice(now)).coerceAtLeast(0)) { Voice.entries.size }
    LaunchedEffect(at, now) { Tone.voice(now)?.let { if (it.ordinal != pager.currentPage) pager.scrollToPage(it.ordinal) } }
    LaunchedEffect(at) { // a voice introduces itself when it comes to the middle, unless the phone is meant to be silent
        snapshotFlow { pager.settledPage }.drop(1).collect { if (c.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL) listen.play(Voice.entries[it].key, ring) }
    }
    LaunchedEffect(pager) { snapshotFlow { pager.isScrollInProgress }.collect { if (it) listen.stop() } }
    Voices(pager, now, ring, listen)
    val mid = Voice.entries[pager.currentPage]
    Dots(pager)
    Button(if (now == mid.key) "${mid.title} is in use" else "Use ${mid.title}", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), enabled = now != mid.key, icon = if (now == mid.key) R.drawable.ic_check else null) { onUse(mid.key) }
    Section("Or from this phone", Modifier.fillMaxWidth())
    Card {
        Choice(Tone.title(c, Tone.PHONE, ring), if (ring) "Rings like every other call on this phone." else "The same sound as other apps.", now == Tone.PHONE) { onUse(Tone.PHONE); listen.play(Tone.PHONE, ring) }; Line()
        val own = now.startsWith("content:")
        Choice("Pick a sound", if (own) Tone.title(c, now, ring) else "The sounds of this phone, your own files too.", own) { onPick() }; Line()
        Choice("Silent", if (ring) "Calls still shake the phone and fill the screen." else "The notification still shows.", now == Tone.SILENT) { listen.stop(); onUse(Tone.SILENT) }
    }
    Card(Modifier.padding(top = 16.dp)) { Item(if (ring) "Importance, set in Android" else "Vibration and importance, set in Android", null, R.drawable.ic_notifications, end = { Glyph(R.drawable.ic_open_in_new, size = 18.dp, tint = Ui.c.text3) }) { onSystem() } }
}

/** The carousel: each voice is a cloth with its instrument, which moves with the sound. */
@Composable
private fun Voices(pager: PagerState, now: String, ring: Boolean, listen: Listen) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val wide = minOf(248.dp, maxWidth - 72.dp)
    val scope = rememberCoroutineScope()
    val still = Ui.still
    HorizontalPager(pager, Modifier.fillMaxWidth(), PaddingValues(horizontal = (maxWidth - wide) / 2, vertical = 10.dp), PageSize.Fixed(wide), beyondViewportPageCount = 1, pageSpacing = 4.dp) { i ->
        val v = Voice.entries[i]
        val dye = Ui.c.dyes[v.dye]
        val on = now == v.key
        fun tap() { if (pager.currentPage != i) scope.launch { if (still) pager.scrollToPage(i) else pager.animateScrollToPage(i) } else if (listen.tone == v.key) listen.stop() else listen.play(v.key, ring) }
        Column(
            Modifier.fillMaxWidth().graphicsLayer {
                val off = (pager.currentPage - i + pager.currentPageOffsetFraction).coerceIn(-1.5f, 1.5f); val far = abs(off)
                scaleX = 1f - 0.12f * far; scaleY = scaleX; alpha = 1f - 0.3f * far.coerceAtMost(1f)
                if (!still) { rotationY = 24f * off; cameraDistance = 14f * density; transformOrigin = TransformOrigin(if (off > 0) 1f else 0f, 0.5f) }
            }.clip(Shape.xl).cloth(dye.cloth).clickable(onClickLabel = null) { tap() }.clearAndSetSemantics {
                role = Role.Button; selected = on
                contentDescription = "${v.title}. ${v.about}. Voice ${i + 1} of ${Voice.entries.size}"
                onClick(if (pager.currentPage == i) "Listen" else "Show") { tap(); true }
            }.padding(20.dp),
            Arrangement.spacedBy(2.dp),
        ) {
            val beats = remember(v, ring) { Beats(v.beats(ring)) }
            Canvas(Modifier.fillMaxWidth().height(172.dp)) { instrument(v, dye.onCloth, dye.cloth, beats, if (listen.tone == v.key && !still) listen.t else -1f) }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Say(v.title, Type.title, Modifier.weight(1f), dye.onCloth, 1)
                Glyph(if (listen.tone == v.key) R.drawable.ic_pause else if (on) R.drawable.ic_check_circle else R.drawable.ic_play_arrow, tint = dye.onCloth)
            }
            Say(v.about, Type.caption, color = dye.onCloth, lines = 2)
        }
    }
}

@Composable
private fun Dots(pager: PagerState) {
    val on = Ui.c.text; val off = Ui.c.lineStrong
    Canvas(Modifier.padding(top = 2.dp).size((Voice.entries.size * 14).dp, 10.dp)) {
        val at = pager.currentPage + pager.currentPageOffsetFraction
        val y = size.height / 2; fun x(i: Float) = (7.dp.toPx()) + i * 14.dp.toPx()
        drawLine(off, Offset(x(0f), y), Offset(x(Voice.entries.size - 1f), y), 1.dp.toPx())
        repeat(Voice.entries.size) { drawCircle(off, 2.5.dp.toPx(), Offset(x(it.toFloat()), y)) }
        drawCircle(on, 4.5.dp.toPx(), Offset(x(at), y))
    }
}

/** The strength of a sound over time, and the moments at which something is struck. */
internal class Beats(private val all: FloatArray) {
    val hits = all.indices.filter { i -> all[i] > 0.3f && all[i] - (if (i > 0) all[i - 1] else 0f) > 0.12f }.map { it / 25f }.toFloatArray()
    fun at(t: Float): Float { if (t < 0) return 0f; val x = t * 25; val i = x.toInt(); if (i >= all.size - 1) return 0f; return all[i] + (all[i + 1] - all[i]) * (x - i) }
}

/** Calls [draw] for everything struck in the last [long] seconds: its number and its age from 0 to 1. */
private inline fun Beats.recent(t: Float, long: Float, draw: (Int, Float) -> Unit) { if (t >= 0) for (i in hits.indices) { val age = (t - hits[i]) / long; if (age in 0f..1f) draw(i, age) } }

/** The picture of a voice at the moment [t] of its sound; standing still while t is below zero. */
internal fun DrawScope.instrument(v: Voice, ink: Color, ground: Color, beats: Beats, t: Float) {
    val k = size.minDimension / 172f; val mid = Offset(size.width / 2, size.height / 2)
    val level = beats.at(t); val line = Stroke(3f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val soft = ink.copy(alpha = 0.42f)
    fun p(x: Float, y: Float) = Offset(mid.x + x * k, mid.y + y * k) // the picture is 172 high, with its middle at 0, 0
    when (v) {
        Voice.LOOM -> { // strings that swing one after the other, tied by knots that rise like a tune
            val path = Path()
            for (i in 0..6) {
                val x = (i - 3) * 26f; var swing = 0f
                beats.recent(t, 0.9f) { n, age -> if (n % 7 == i) swing += 9f * exp(-3.5f * age) * cos(2 * PI.toFloat() * (6 + i) * age) }
                path.reset(); path.moveTo(p(x, -84f).x, p(x, -84f).y)
                for (j in 1..20) { val u = j / 20f; val o = p(x + swing * sin(PI.toFloat() * u), -84f + 168f * u); path.lineTo(o.x, o.y) }
                drawPath(path, if (i % 2 == 0) ink else soft, style = Stroke((2.2f + 0.25f * (6 - i)) * k, cap = StrokeCap.Round))
                val y = floatArrayOf(44f, 18f, 30f, -8f, 8f, -34f, -52f)[i]
                knot(p(x + swing * sin(PI.toFloat() * (y + 84f) / 168f), y), ink, ground, 6f * k, open = i % 2 == 1, ring = 2.6f * k)
            }
        }
        Voice.WAGTAIL -> { // it stands on a thread; the tail wags with every call
            var wag = 0f; beats.recent(t, 0.38f) { _, age -> wag += (1 - age) * sin(2 * PI.toFloat() * 2 * age) }
            drawLine(soft, p(-110f, 52f), p(110f, 52f), 2.5f * k, StrokeCap.Round)
            rotate(-15f * wag, p(-16f, 10f)) { drawLine(ink, p(-16f, 10f), p(-84f, 26f), 7f * k, StrokeCap.Round); drawLine(ground, p(-34f, 14.4f), p(-80f, 25.2f), 1.6f * k, StrokeCap.Round) }
            val body = Path().apply { val a = p(-26f, 12f); moveTo(a.x, a.y); val b = p(24f, -40f); val c1 = p(-12f, -16f); val c2 = p(4f, -32f); cubicTo(c1.x, c1.y, c2.x, c2.y, b.x, b.y); val d = p(48f, -14f); val c3 = p(48f, -40f); cubicTo(c3.x, c3.y, d.x, d.y - 6f * k, d.x, d.y); val e = p(6f, 28f); val c4 = p(46f, 14f); val c5 = p(26f, 28f); cubicTo(c4.x, c4.y, c5.x, c5.y, e.x, e.y); val c6 = p(-10f, 28f); val c7 = p(-20f, 22f); cubicTo(c6.x, c6.y, c7.x, c7.y, a.x, a.y); close() }
            drawPath(body, ink)
            drawCircle(ink, 17f * k, p(30f, -32f)); drawCircle(ground, 2.8f * k, p(35f, -36f))
            drawLine(ink, p(46f, -32f), p(60f, -30f - 3f * level), 4f * k, StrokeCap.Round); drawLine(ink, p(46f, -30f), p(58f, -28f + 5f * level), 3f * k, StrokeCap.Round)
            drawPath(Path().apply { val a = p(-6f, 0f); moveTo(a.x, a.y); val b = p(26f, 2f); val c1 = p(4f, 14f); quadraticTo(c1.x, c1.y, b.x, b.y) }, ground, style = Stroke(2.6f * k, cap = StrokeCap.Round))
            for (x in floatArrayOf(6f, 18f)) { drawLine(ink, p(x, 24f), p(x + 3f, 52f), 2.6f * k, StrokeCap.Round); drawLine(ink, p(x + 3f, 52f), p(x + 11f, 52f), 2.6f * k, StrokeCap.Round) }
            beats.recent(t, 0.5f) { _, age -> val r = (14f + 34f * age) * k; val o = p(62f, -30f); drawArc(ink.copy(alpha = 1 - age), -38f, 76f, false, Offset(o.x - r, o.y - r), Size(2 * r, 2 * r), style = line) }
        }
        Voice.BAMBOO -> { // a row of pipes; the breath goes from one to the next
            val lit = beats.hits.count { it <= t } - 1
            for (i in 0..5) {
                val x = (i - 2.5f) * 27f; val tall = 128f - 15f * i; val top = -52f; val a = p(x - 10f, top); val box = Size(20f * k, tall * k); val r = CornerRadius(9f * k)
                val now = lit >= 0 && lit * 2 % 6 == i
                if (now) drawRoundRect(ink.copy(alpha = 0.25f + 0.6f * level), a, box, r)
                drawRoundRect(ink, a, box, r, line)
                drawLine(soft, p(x - 9f, top + tall * 0.42f), p(x + 9f, top + tall * 0.42f), 2.4f * k)
                if (now) for (j in 0..2) { val h = (t * 1.6f + j / 3f) % 1f; val y = top - 6f - 24f * h; val w = 3f * sin(2 * PI.toFloat() * (h * 1.5f + j)); drawCircle(ink.copy(alpha = (1 - h) * level), 2.6f * k, p(x + w, y)) }
            }
            val y1 = -18f; drawLine(ink, p(-84f, y1), p(84f, y1), 5f * k, StrokeCap.Round); drawLine(ground, p(-82f, y1), p(82f, y1), 1.4f * k, StrokeCap.Round)
        }
        Voice.RAIN -> { // each drop falls, and its ring runs out over the water
            fun ring(x: Float, y: Float, r: Float, a: Float) { val o = p(x - r, y - r * 0.36f); drawOval(ink.copy(alpha = a), o, Size(2 * r * k, 0.72f * r * k), style = Stroke(2.8f * k)) }
            fun place(i: Int) = ((i * 67) % 130 - 65f) to ((i * 41) % 56 + 6f)
            if (t < 0) { ring(-34f, 20f, 20f, 1f); ring(-34f, 20f, 40f, 0.45f); ring(44f, 48f, 14f, 1f); ring(44f, 48f, 30f, 0.5f); for ((x, y) in listOf(-34f to -20f, 44f to -46f, 8f to -62f)) drawLine(ink, p(x, y - 18f), p(x, y), 3.4f * k, StrokeCap.Round) }
            else {
                beats.recent(t, 1.3f) { i, age -> val (x, y) = place(i); ring(x, y, 6f + 56f * age, (1 - age) * (1 - age)); if (age > 0.16f) ring(x, y, 56f * (age - 0.16f), 0.6f * (1 - age)) }
                beats.recent(t + 0.2f, 0.2f) { i, age -> val (x, y) = place(i); val end = -86f + (y + 86f) * age; drawLine(ink, p(x, maxOf(-86f, end - 22f)), p(x, end), 3.4f * k, StrokeCap.Round) }
            }
        }
        Voice.POT -> { // the belly gives a little under each hand
            val b = 5f * level
            val pot = Path().apply { fun to(ax: Float, ay: Float, bx: Float, by: Float, x: Float, y: Float) { val a = p(ax, ay); val c = p(bx, by); val e = p(x, y); cubicTo(a.x, a.y, c.x, c.y, e.x, e.y) }; val s = p(-26f, -34f); moveTo(s.x, s.y); to(-84f - b, -18f, -76f - b, 62f, -24f, 64f); val q = p(24f, 64f); lineTo(q.x, q.y); to(76f + b, 62f, 84f + b, -18f, 26f, -34f); close() }
            drawPath(pot, ink)
            drawLine(ink, p(-24f, -40f), p(24f, -40f), 9f * k, StrokeCap.Round); drawLine(ink, p(-34f, -52f), p(34f, -52f), 7f * k, StrokeCap.Round)
            for (j in 0..2) { val y = -6f + 20f * j; val w = (floatArrayOf(58f, 62f, 54f)[j]) + b * 0.6f; val path = Path(); for (n in 0..24) { val u = n / 24f; val o = p(-w + 2 * w * u, y + (if (j == 1) 5f * (if (n % 2 == 0) 1 else -1) else 6f * sin(PI.toFloat() * u))); if (n == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }; drawPath(path, ground, style = Stroke(2.4f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            beats.recent(t, 0.45f) { i, age -> val side = if (i % 2 == 0) -1f else 1f; val r = (18f + 26f * age) * k; val o = p(side * 74f, 8f); drawArc(ink.copy(alpha = 1 - age), if (side < 0) 140f else -40f, 80f, false, Offset(o.x - r, o.y - r), Size(2 * r, 2 * r), style = line) }
            if (t < 0) for (x in floatArrayOf(-14f, 0f, 14f)) drawLine(soft, p(x, -66f), p(x * 1.25f, -78f), 3f * k, StrokeCap.Round)
        }
        Voice.TINES -> { // little tongues of steel on a bridge
            for (i in 0..6) {
                val x = (i - 3) * 24f; val tall = floatArrayOf(66f, 84f, 100f, 116f, 106f, 90f, 72f)[i]; var bend = 0f; var glow = 0f
                beats.recent(t, 0.8f) { n, age -> if (n * 3 % 7 == i) { bend += 5f * exp(-4f * age) * cos(2 * PI.toFloat() * 9 * age); glow = maxOf(glow, 1 - age) } }
                val a = p(x, -46f); val b = p(x + bend, -46f + tall)
                drawLine(if (i % 2 == 0) ink else ink.copy(alpha = 0.62f), a, b, 9f * k, StrokeCap.Round)
                drawCircle(ink, (7f + 1.5f * glow) * k, b); if (glow > 0) drawCircle(ink.copy(alpha = 0.4f * glow), (9f + 16f * (1 - glow)) * k, b, style = Stroke(2.4f * k))
            }
            drawLine(ink, p(-88f, -46f), p(88f, -46f), 12f * k, StrokeCap.Round); drawLine(ground, p(-82f, -46f), p(82f, -46f), 2f * k, StrokeCap.Round); drawLine(soft, p(-80f, -66f), p(80f, -66f), 4f * k, StrokeCap.Round)
        }
        Voice.GLASS -> { // three bowls; the rim that is struck sends rings up
            val bowls = listOf(Triple(-52f, 36f, 32f), Triple(50f, 40f, 27f), Triple(0f, 24f, 44f))
            bowls.forEachIndexed { i, (x, y, r) ->
                val o = p(x - r, y - r); val box = Size(2 * r * k, 2 * r * k)
                drawArc(ground, 0f, 180f, true, o, box); drawArc(ink.copy(alpha = 0.16f + 0.3f * (if (beats.hits.count { it <= t } % 3 == i) level else 0f)), 0f, 180f, true, o, box)
                drawArc(ink, 0f, 180f, false, o, box, style = line); drawLine(ink, p(x - r, y), p(x + r, y), 3f * k, StrokeCap.Round); drawLine(ink, p(x - 9f, y + r), p(x + 9f, y + r), 5f * k, StrokeCap.Round)
                fun arc(d: Float, al: Float) { val rr = r * 0.55f + d; val q = p(x - rr, y - 8f - rr); drawArc(ink.copy(alpha = al), -140f, 100f, false, q, Size(2 * rr * k, 2 * rr * k), style = Stroke(2.4f * k, cap = StrokeCap.Round)) }
                if (t < 0) { if (i == 2) { arc(8f, 0.8f); arc(24f, 0.4f) } } else beats.recent(t, 1.4f) { n, age -> if ((n + 1) % 3 == i) { arc(8f + 44f * age, 1 - age); arc(44f * age, 0.5f * (1 - age)) } }
            }
        }
        Voice.HUSH -> { // a moon behind still air
            for (j in 3 downTo 1) drawCircle(ink.copy(alpha = 0.10f + 0.06f * level), (34f + j * 13f + level * j * 5f) * k, p(0f, -10f))
            drawCircle(ink, 34f * k, p(0f, -10f)); drawCircle(ground, 30f * k, p(13f - 4f * level, -17f))
            for (j in 0..2) { val path = Path(); val y = 48f + 13f * j; val w = 78f - 16f * j; for (n in 0..30) { val u = n / 30f; val o = p(-w + 2 * w * u, y + (1.5f + 4f * level) * sin(2 * PI.toFloat() * (2 * u + (if (t < 0) 0f else t * 0.4f) + j * 0.3f))); if (n == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }; drawPath(path, if (j == 0) ink else soft, style = line) }
        }
    }
}

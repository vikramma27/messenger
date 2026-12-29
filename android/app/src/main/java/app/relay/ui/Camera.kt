package app.relay.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.calls.Stage
import app.relay.work.ShareProvider
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Takes a photo or a video for a chat with the camera app of this phone, then shows the last look before it goes. */
@Composable
fun CameraPage(chat: String, again: String? = null, memory: app.relay.core.Memory? = null) {
    val nav = LocalNav.current
    var taken by rememberSaveable { mutableStateOf(again?.let(Uri::parse)?.takeIf { File(it.path.orEmpty()).length() > 0 }) } // kept while the lock is shown, and when Android makes the page anew
    val u = taken
    if (u == null) Shutter({ nav.back() }) { taken = it }
    else SendPage(chat, listOf(u), false, "", null, memory = memory, onClose = { drop(u); if (again != null) nav.back() else taken = null }) { nav.back() } // the message is still being made from the file, and drops it then
}

/**
 * Not a file of this app itself: another app must not make it send, show or copy its own private files. The part before an "@" only
 * names a user of the phone, and Android leaves it aside, so it does not make an address a stranger's.
 */
internal fun foreign(u: Uri, own: String) = u.scheme == "content" && u.authority?.substringAfterLast('@')?.startsWith(own) != true

/**
 * Where the camera app puts what it takes: a private folder of this app, never the gallery. Readable only until it was sent or
 * thrown away; the file names cannot be guessed, and the camera app may write to exactly one.
 */
object Taken {
    private const val DAY = 24 * 3_600_000L
    private val NAME = Regex("(v-)?[0-9a-f-]{36}\\.(jpg|mp4)")
    private fun dir(c: Context) = File(c.noBackupFilesDir, "camera")

    /** [vault]: it waits for the vault if that has locked itself meanwhile. */
    fun fresh(c: Context, video: Boolean, vault: Boolean) = File(dir(c).apply { mkdirs() }, (if (vault) "v-" else "") + UUID.randomUUID() + if (video) ".mp4" else ".jpg")
    fun at(c: Context, name: String): File? = if (NAME.matches(name)) File(dir(c), name) else null

    /** What was taken for the vault and could not go in, because it had locked itself or Android ended the app. */
    fun waiting(c: Context): List<Uri> = dir(c).listFiles().orEmpty().filter { it.name.startsWith("v-") && it.length() > 0 }.sortedBy { it.lastModified() }.map(Uri::fromFile)

    private fun prefs(c: Context) = c.getSharedPreferences("camera", Context.MODE_PRIVATE)
    /** Photo or video, as chosen the last time: it opens first. */
    fun last(c: Context) = prefs(c).getBoolean("video", false)
    fun choose(c: Context, video: Boolean) = prefs(c).edit().putBoolean("video", video).apply()

    private val held = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** False when this file is on its way into the vault already. */
    fun claim(u: Uri) = held.add(u.lastPathSegment.orEmpty())
    fun release(u: Uri) { held.remove(u.lastPathSegment.orEmpty()) }

    /** Nothing readable stays: what nobody sent within a day goes, and what an older version of the app has left. */
    fun tidy(c: Context, now: Long = System.currentTimeMillis()) {
        dir(c).listFiles().orEmpty().filter { now - it.lastModified() > DAY && (!it.name.startsWith("v-") || it.length() == 0L) }.forEach { it.delete() }
        File(c.cacheDir, "camera").deleteRecursively()
    }
}

/** A work profile, the phone's administrator or parental controls may turn the camera off. */
internal fun forbidden(c: Context) = runCatching { (c.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager).getCameraDisabled(null) }.getOrDefault(false)

/** Removes a file that was taken for this app. Anything else, such as a picture of the gallery, stays as it is. */
internal fun drop(u: Uri) { if (u.scheme == "file") File(u.path!!).delete() }

/** The question to the phone's camera app: put a photo, or a video, into [to]. */
internal fun shot(c: Context, to: File, video: Boolean, longest: Long): Intent {
    val u = ShareProvider.slot(c, to.name)
    return Intent(if (video) MediaStore.ACTION_VIDEO_CAPTURE else MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, u).apply {
        clipData = ClipData.newRawUri("", u)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if (video) putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1)
        if (video && longest > 0) putExtra(MediaStore.EXTRA_DURATION_LIMIT, (longest / 1000).toInt())
    }
}

/**
 * Photo or video: Android opens a camera app for one of the two. What it takes comes back through [onTaken]. [longest] ends a video by
 * itself, where the camera app follows it. With [vault] the file is for the vault, which may have locked itself when it arrives.
 */
@Composable
fun Shutter(onClose: () -> Unit, longest: Long = 0, vault: Boolean = false, onTaken: (Uri) -> Unit) {
    val c = LocalContext.current
    val a = LocalActs.current
    val access = remember { Access(c) }
    var file by rememberSaveable { mutableStateOf<String?>(null) } // Android may end this app while the camera is open
    var film by rememberSaveable { mutableStateOf(false) }
    var refused by remember { mutableStateOf(false) }
    val back = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val f = file?.let { Taken.at(c, it) }; file = null
        val done = r.resultCode == Activity.RESULT_OK && f != null
        a.graph.lock.returned(done)
        if (f == null) return@rememberLauncherForActivityResult
        runCatching { c.revokeUriPermission(ShareProvider.slot(c, f.name), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        if (!done) { f.delete(); return@rememberLauncherForActivityResult }
        if (f.length() > 0) return@rememberLauncherForActivityResult onTaken(Uri.fromFile(f))
        // Some camera apps keep the picture themselves and only tell where it is.
        val other = r.data?.data?.takeIf { foreign(it, c.packageName) }
        a.run {
            withContext(Dispatchers.IO) { if (other != null) runCatching { c.contentResolver.openInputStream(other)?.use { i -> f.outputStream().use { i.copyTo(it, 1 shl 16) } } } }
            if (f.length() > 0) onTaken(Uri.fromFile(f)) else { f.delete(); say("The camera app gave nothing back. Try again, or choose it from the gallery.") }
        }
    }
    fun go(video: Boolean) {
        if (file != null) return // tapped twice: the camera is opening already
        if (forbidden(c)) { a.say("The camera is turned off on this phone, for example by a work profile or parental controls."); return }
        Taken.choose(c, video)
        val call = a.graph.calls.now.value
        if (call != null && call.stage != Stage.OVER && call.camera) { a.say("Your call is using the camera. Stop your video in the call first."); return }
        Taken.tidy(c)
        val f = Taken.fresh(c, video, vault)
        file = f.name
        a.graph.lock.trip(); if (vault) a.graph.vaultStays = true
        try { back.launch(shot(c, f, video, longest)) } catch (x: RuntimeException) {
            file = null; a.graph.lock.stayed(); a.graph.vaultStays = false
            a.say(if (x is android.content.ActivityNotFoundException) "There is no camera app on this phone that this app can open." else "The camera app could not be opened. Try again.")
        }
    }
    // An app that uses the camera itself, as this one does in video calls, may open the camera app only with this permission.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refused = !it; if (it) go(film) }
    fun take(video: Boolean) { film = video; if (access.has(Manifest.permission.CAMERA)) go(video) else ask.launch(Manifest.permission.CAMERA) }

    // As quick as a camera button should be: the camera that was chosen last opens at once. Coming back without a picture, the
    // choice is here. Only once per page: not again after the lock, a turn of the phone, or Android making the page anew.
    var asked by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (!asked) { asked = true; take(Taken.last(c)) } }
    BackHandler(onBack = onClose)
    Halves({
        IconBtn(R.drawable.ic_close, "Close", Modifier.padding(4.dp), onClick = onClose)
        Whole("Take it with your phone's camera", Type.headline, Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() }, lines = 2)
        if (refused) Box(Modifier.padding(horizontal = 16.dp)) { NoticeCard("Android is not allowing the camera. You can change that in the app's settings.", "Open settings") { access.openDetails() } }
    }, { Half("Photo", false, 0) { take(false) } }, { Half("Video", true, 1) { take(true) } }) {
        if (vault) Say("Some camera apps also keep a copy in the gallery. Look there if nobody shall find it.", Type.caption, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), Ui.c.text2, align = TextAlign.Center)
    }
}

/** The two large buttons share what [head] and [foot] leave of the page. They are never lower than a thumb needs: under the largest letters the page scrolls instead. */
@Composable
private fun Halves(head: @Composable ColumnScope.() -> Unit, one: @Composable () -> Unit, two: @Composable () -> Unit, foot: @Composable ColumnScope.() -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
    val high = maxHeight
    Layout({ Column(content = head); one(); two(); Column(content = foot) }, Modifier.verticalScroll(rememberScrollState())) { all, k ->
        val w = k.maxWidth; val edge = 16.dp.roundToPx(); val whole = Constraints(minWidth = w, maxWidth = w)
        val top = all[0].measure(whole); val end = all[3].measure(whole)
        val each = ((high.roundToPx() - top.height - end.height - 3 * edge) / 2).coerceAtLeast(96.dp.roundToPx()); val own = Constraints.fixed((w - 2 * edge).coerceAtLeast(0), each)
        val a = all[1].measure(own); val b = all[2].measure(own)
        layout(w, top.height + end.height + 3 * edge + 2 * each) { top.place(0, 0); a.place(edge, top.height + edge); b.place(edge, top.height + 2 * edge + each); end.place(0, top.height + 3 * edge + 2 * each) }
    }
}

/**
 * Half of the page is the button: easy to hit with the thumb, also with large text. An eyelet is sewn into its cloth, open like a lens. A low cloth has a
 * smaller one, and where the two do not fit one above the other, the word stands beside it.
 */
@Composable
private fun Half(name: String, runs: Boolean, dye: Int, onClick: () -> Unit) {
    val ink = Ui.c.dyes[dye].onCloth
    BoxWithConstraints(Modifier.clip(Shape.xl).cloth(Ui.c.dyes[dye].cloth).clickable(role = Role.Button, onClick = onClick), Alignment.Center) {
        val far = maxWidth; val tall = maxHeight; val side = minOf(tall - with(LocalDensity.current) { Type.headline.lineHeight.toDp() } - 44.dp, 76.dp)
        if (side >= 40.dp) Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.size(side).eyelet(ink, runs, far / 2)); Whole(name, Type.headline, color = ink)
        } else Row(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
            Whole(name, Type.headline, Modifier.weight(1f, false), ink, 0.5f); Spacer(Modifier.size(minOf(tall - 24.dp, 48.dp)).eyelet(ink, runs, far))
        }
    }
}

/** An eyelet, close stitches round a hole, with a cord round it. For a photo the cord is a closed ring. [runs]: for a video it goes on and on, to the edge of the cloth, [far] from the middle. */
private fun Modifier.eyelet(ink: Color, runs: Boolean, far: Dp) = drawWithCache {
    val m = Offset(size.width / 2, size.height / 2); val r = size.minDimension / 2; val w = r * 0.1f; val q = r - w
    val close = Path().apply { for (i in 0 until CLOSE_BY) { val t = i * 2 * PI.toFloat() / CLOSE_BY; val d = Offset(cos(t), sin(t)); moveTo(m.x + d.x * r * 0.5f, m.y + d.y * r * 0.5f); lineTo(m.x + d.x * r * 0.74f, m.y + d.y * r * 0.74f) } }
    val cord = Path().apply {
        if (!runs) addOval(Rect(m, q))
        else { arcTo(Rect(m, q), 440f, -350f, true); val x = maxOf(far.toPx(), 2 * r) + w; cubicTo(m.x + r * 0.9f, m.y + q, m.x + x * 0.6f, m.y + r * 0.1f, m.x + x, m.y + r * 0.45f) }
    }
    val round = Stroke(w, cap = StrokeCap.Round); val thick = Stroke(w * 1.3f, cap = StrokeCap.Round); val twist = Stroke(w * 1.3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.35f, w * 1.1f))); val dark = Color.Black.copy(alpha = 0.24f)
    onDrawBehind {
        drawCircle(Color.Black.copy(alpha = 0.45f), r * 0.52f, m)
        drawArc(ink.copy(alpha = 0.6f), 195f, 65f, false, Offset(m.x - r * 0.3f, m.y - r * 0.3f), Size(r * 0.6f, r * 0.6f), style = round) // the light in it
        translate(0f, 1.6.dp.toPx()) { drawPath(close, dark, style = round); drawPath(cord, dark, style = thick) }
        drawPath(close, ink, style = round); drawPath(cord, ink, style = thick); drawPath(cord, dark, style = twist)
    }
}
private const val CLOSE_BY = 28

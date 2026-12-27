package app.relay.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.draw.drawWithContent
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.LoadState
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.foundation.layout.heightIn
import app.relay.R
import app.relay.core.Trouble
import app.relay.core.Vault
import app.relay.core.VaultFolder
import app.relay.core.VaultItem
import app.relay.core.VaultKind
import app.relay.work.ShareProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Opens the vault, or the app with its own code, with a fingerprint or face. What it hands out is sealed with a key in the security
 * chip that works only right after a successful scan, and stops working when a new finger is added to the phone: somebody who knows
 * the phone's PIN cannot add a finger and walk in.
 */
class Finger(private val c: Context, private val name: String, private val instead: String) {
    private val file = File(c.noBackupFilesDir, name)
    val on get() = file.exists()
    val possible get() = BiometricManager.from(c).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    private fun key(make: Boolean): SecretKey {
        val s = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!make) return s.getKey(name, null) as SecretKey
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true).build())
        }.generateKey()
    }

    private fun ask(a: FragmentActivity, cipher: Cipher, title: String, no: String, onOk: (Cipher) -> Unit) = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { r.cryptoObject?.cipher?.let(onOk) }
    }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setNegativeButtonText(no).setAllowedAuthenticators(BIOMETRIC_STRONG).build(), BiometricPrompt.CryptoObject(cipher))

    fun enable(a: FragmentActivity, slot: Int, k: ByteArray, title: String, no: String = "Cancel", onDone: () -> Unit) {
        val x = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key(true)) }
        ask(a, x, title, no) { file.writeBytes(byteArrayOf(slot.toByte()) + it.iv + it.doFinal(k)); onDone() }
    }

    /** False when the phone's fingers changed: then only the PIN opens it. */
    fun open(a: FragmentActivity, title: String, onKey: (Int, ByteArray) -> Unit): Boolean = try {
        val b = file.readBytes()
        val x = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, b, 1, 12)) }
        ask(a, x, title, instead) { onKey(b[0].toInt(), it.doFinal(b, 13, b.size - 13)) }
        true
    } catch (_: Exception) { off(); false }

    fun off() { file.delete(); runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(name) } }

    private companion object { const val MODE = "AES/GCM/NoPadding" }
}

/** The ways to Android's own pickers. They live outside the opened vault: it can lock itself while the person is still choosing, and the answer has to arrive somewhere. */
private class Trips { var picked: ((List<Uri>) -> Unit)? = null; var made: ((Uri, Boolean) -> Unit)? = null; var pick: (Array<String>) -> Unit = {}; var save: (String) -> Unit = {} }

@Composable
fun VaultPage() {
    val a = LocalActs.current
    val c = LocalContext.current
    val nav = LocalNav.current
    val v = a.graph.vault
    val trips = remember { Trips() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { a.graph.vaultStays = false; if (it.isNotEmpty()) trips.picked?.invoke(it) ?: a.say(LOCKED_MEANWHILE) }
    val save = rememberPlace(trip = false, away = { a.graph.vaultStays = true }, back = { a.graph.vaultStays = false }) { u, down -> trips.made?.invoke(u, down) ?: run { unmake(c, u); a.say(LOCKED_MEANWHILE) } }
    trips.pick = { a.graph.vaultStays = true; pick.launch(it) }; trips.save = save
    val state by v.state.collectAsStateWithLifecycle()
    var opened by remember { mutableStateOf(false) }
    Private()
    val feel = haptics()
    LaunchedEffect(state) { if (state == Vault.State.OPEN) { if (!opened) feel.play(Tap.LOCK); opened = true } }
    val still = Ui.still
    // Opening: the seam is cut, and two heavy cloths fall away from the inside. Locking: the inside sinks away and they hang there again.
    val was = remember { arrayOf(state) }; var parts by remember { mutableStateOf(false) }
    if (was[0] != state) { was[0] = state; parts = state == Vault.State.OPEN }
    androidx.compose.animation.AnimatedContent(state, Modifier.fillMaxSize(), {
        val opening = targetState == Vault.State.OPEN
        if (still) androidx.compose.animation.fadeIn(tween(Film.STILL)) togetherWith androidx.compose.animation.fadeOut(tween(Film.STILL))
        else if (opening) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None // the two cloths fall away over it
        else (androidx.compose.animation.fadeIn(tween(Film.BACK)) + androidx.compose.animation.scaleIn(tween(Film.BACK, easing = Film.enter), 1.06f)) togetherWith
            (androidx.compose.animation.scaleOut(tween(Film.UNPICK, easing = Film.leave), 0.94f) + androidx.compose.animation.fadeOut(tween(Film.UNPICK)))
    }, label = "vault") { now ->
        when (now) {
            Vault.State.NONE -> NewVault(v) { nav.back() }
            Vault.State.LOCKED -> Keypad(v, auto = !opened) { nav.back() }
            Vault.State.OPEN -> Inside(v, trips)
        }
    }
    if (parts) Parting(Ui.c.dyes[0]) { parts = false }
}

@Composable
private fun NewVault(v: Vault, onBack: () -> Unit) {
    val a = LocalActs.current
    var first by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    // The knot gives way on a low phone, so that the button under the words is in sight.
    val knot = (emptyHigh(5_000.dp) + 208.dp - 472.dp - 200.dp * (androidx.compose.ui.platform.LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)).coerceIn(96.dp, 200.dp)
    if (!ready) return Column(Modifier.fillMaxSize()) {
        TopBar("Vault", onBack)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(24.dp).safeBottom(), Arrangement.spacedBy(14.dp)) {
            KnotSign(Ui.c.dyes[0].solid, Modifier.fillMaxWidth().height(knot), 8.dp)
            Say("A place of its own", Type.headline)
            Say("Photos, documents and notes in the vault have their own PIN and their own encryption. The key exists only while the vault is open, and only on this phone.", Type.body, color = Ui.c.text2)
            Say("Nobody can reset the PIN. If you forget it, what is inside is lost. It is not part of the backup.", Type.body, color = Ui.c.text2)
            Spacer(Modifier.height(8.dp))
            Button("Choose a PIN", Modifier.fillMaxWidth()) { ready = true }
        }
    }
    PinPad(if (first == null) "Choose a PIN" else "The same PIN again", "6 digits or more are safest.", busy, { if (first != null) first = null else ready = false }, min = 4) { pin, wrong ->
        when (first) { null -> first = pin; pin -> { busy = true; a.run { try { v.create(pin) } finally { busy = false } } }; else -> { first = null; wrong("The two PINs differ. Start again.") } }
    }
}

@Composable
private fun Keypad(v: Vault, auto: Boolean, onBack: () -> Unit) {
    val a = LocalActs.current
    val host = LocalHost.current
    val finger = remember { vaultFinger(a.graph.app) }
    var busy by remember { mutableStateOf(false) }
    var has by remember { mutableStateOf(finger.on && finger.possible) }
    fun scan() { if (host != null && !finger.open(host, "Open the vault") { slot, key -> a.run { v.unlock(slot, key) } }) { has = false; a.say("Your fingerprints changed. Use the PIN, then turn the fingerprint on again.") } }
    LaunchedEffect(Unit) { if (auto && has) scan() }
    PinPad("Vault", "Tie the knot with your PIN", busy, onBack, 4, if (has) ::scan else null, "Locks again the moment you leave. Forgot the PIN? The vault cannot be opened without it.") { pin, wrong ->
        busy = true
        a.run { try { val r = v.unlock(pin); if (r is Vault.Answer.Wrong) wrong(if (r.waitMillis > 0) "wait ${r.waitMillis}" else "Wrong PIN") } finally { busy = false } }
    }
}

/** The vault's own finger. */
private fun vaultFinger(c: Context) = Finger(c, "vault.finger", "Use the PIN")

/** Something sewn onto the cloth, so that words can be read over the seam. */
@Composable
internal fun Modifier.patch(): Modifier { val c = Ui.c; return clip(Shape.l).background(c.surface).drawWithContent {
    drawContent(); val e = 5.dp.toPx()
    drawRoundRect(c.lineStrong, androidx.compose.ui.geometry.Offset(e, e), androidx.compose.ui.geometry.Size(size.width - 2 * e, size.height - 2 * e), androidx.compose.ui.geometry.CornerRadius(17.dp.toPx()),
        androidx.compose.ui.graphics.drawscope.Stroke(1.8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))))
} }

/** A keypad on two heavy cloths that are laced together. It does not say how long the right PIN is. "wait n" as the error starts a countdown of n milliseconds. */
@Composable
fun PinPad(title: String, line: String, busy: Boolean, onBack: (() -> Unit)?, min: Int, onFinger: (() -> Unit)? = null, foot: String? = null, word: String = "PIN", note: String? = "Hidden from recent apps", max: Int = 16, help: Pair<String, () -> Unit>? = null, dye: Int = 0, onPin: (String, (String) -> Unit) -> Unit) {
    var pin by remember(title) { mutableStateOf("") }
    var bad by remember { mutableStateOf<String?>(null) }
    var until by remember { mutableLongStateOf(0) }
    var left by remember { mutableLongStateOf(0) }
    val shake = remember { Animatable(0f) }; val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val feel = haptics()
    val still = Ui.still
    LaunchedEffect(until) { while (until > 0) { left = until - System.currentTimeMillis(); if (left <= 0) { until = 0; bad = null }; delay(250) } }
    BackHandler(onBack != null) { onBack?.invoke() }
    fun wrong(t: String) {
        pin = ""
        feel.play(Tap.ERROR)
        if (t.startsWith("wait ")) { until = System.currentTimeMillis() + t.substring(5).toLong(); bad = "Wrong $word" } else bad = t
        if (!still) scope.launch { repeat(3) { shake.animateTo(8f, tween(50)); shake.animateTo(-8f, tween(50)) }; shake.animateTo(0f, tween(40)) }
        if (!still) scope.launch { pull.animateTo(1f, tween(70)); pull.animateTo(0f, androidx.compose.animation.core.spring(0.16f, 520f)) }
    }
    val wait = until > 0 && left > 0
    val cloth = Ui.c.dyes[dye]
    LightBars()
    OnCloth(cloth) { androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().laced(cloth) { pull.value }.statusBarsPadding().navigationBarsPadding()) {
    // The knot stands in the row of the cross, so that also a phone of 780 dp has room for it; the line at the foot is seen without scrolling.
    val here = androidx.compose.ui.platform.LocalDensity.current; val large = (here.fontScale - 1f).coerceAtLeast(0f); val words = androidx.compose.ui.text.rememberTextMeasurer()
    fun high(t: String, s: androidx.compose.ui.text.TextStyle, edge: Dp) = with(here) { words.measure(t, s.forText(t), constraints = androidx.compose.ui.unit.Constraints(maxWidth = (maxWidth - edge).roundToPx().coerceAtLeast(1))).size.height.toDp() }
    val card = 78.dp + high(title, Type.headline, 64.dp) + high(line, Type.bodySmall, 80.dp) // a long title has two lines
    val knot = (maxHeight - card - ((if (foot != null) 550 else if (note != null) 484 else 438) + 90 * large).dp).coerceIn(0.dp, 210.dp)
    val seen = knot >= 84.dp
    // On a low phone the keys give way, so that the button under them is in sight: nobody looks for it below the edge.
    val each = if (seen) 88.dp else (maxHeight - card - (148 + 30 * large).dp) / 4
    val side = if (each >= 88.dp) 76.dp else (each - 8.dp).coerceIn(52.dp, 76.dp)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp), Alignment.TopCenter) {
            if (seen) TiedKnot(pin.length, bad != null, Modifier.testTag("knot").padding(top = 6.dp).size(knot))
            if (onBack != null) IconBtn(R.drawable.ic_close, "Close", Modifier.align(Alignment.TopStart).padding(4.dp), onClick = onBack)
        }
        if (!seen) Spacer(Modifier.height(12.dp))
        Column(Modifier.padding(horizontal = 16.dp).widthIn(min = 260.dp).patch().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Say(title, Type.headline, Modifier.padding(top = 8.dp, start = 16.dp, end = 16.dp), align = TextAlign.Center)
        Say(if (wait) "Try again in ${length(left + 999)}" else bad ?: line, Type.bodySmall, Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp).semantics { liveRegion = LiveRegionMode.Polite }, if (bad != null || wait) Ui.c.danger else Ui.c.text2, align = TextAlign.Center)
        Row(Modifier.height(56.dp).offset(x = shake.value.dp).semantics(mergeDescendants = true) { contentDescription = "${pin.length} digits entered" }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (busy) Spinner() else repeat(maxOf(6, pin.length).coerceAtMost(16)) { i -> Box(Modifier.size(12.dp).clip(Shape.full).then(if (i < pin.length) Modifier.background(Ui.c.ink) else Modifier.border(1.5.dp, Ui.c.lineStrong, Shape.full))) }
        } }
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "finger", "0", "back")
        keys.chunked(3).forEach { row -> Row(Modifier.padding(vertical = if (each >= 88.dp) 6.dp else 4.dp), Arrangement.spacedBy(28.dp)) { row.forEach { k ->
            when (k) {
                "finger" -> Box(Modifier.size(side), Alignment.Center) { if (onFinger != null) IconBtn(R.drawable.ic_fingerprint, "Fingerprint", size = 32.dp, tint = Ui.c.ink, onClick = onFinger) }
                "back" -> Box(Modifier.size(side), Alignment.Center) { if (pin.isNotEmpty()) IconBtn(R.drawable.ic_backspace, "Delete the last digit", size = 26.dp) { pin = pin.dropLast(1) } }
                else -> Box(Modifier.size(side).clip(Shape.full).background(Ui.c.surface).border(1.dp, Ui.c.line, Shape.full).clickable(enabled = !busy && !wait) { if (pin.length < max) { pin += k; if (until == 0L) bad = null; feel.play(Tap.PICK) } }, Alignment.Center) { Say(k, Type.keypad, color = if (wait) Ui.c.text3 else Ui.c.text) }
            }
        } } }
        Button("Continue", Modifier.widthIn(max = 480.dp).padding(start = 24.dp, end = 24.dp, top = 12.dp), enabled = pin.length >= min && !busy && !wait) { onPin(pin, ::wrong) }
        if (help != null) Button(help.first, kind = Btn.TEXT, small = true, enabled = !busy, onClick = help.second)
        if (foot != null || note != null) Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).patch().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            if (foot != null) Say(foot, Type.caption, color = Ui.c.text2, align = TextAlign.Center)
            if (note != null) Say(note, Type.caption, color = Ui.c.text2, align = TextAlign.Center)
        }
        Spacer(Modifier.height(12.dp))
    } } }
}

/** Every digit ties one sixth of the knot. A wrong PIN lets it fall open again. */
@Composable
private fun TiedKnot(digits: Int, wrong: Boolean, modifier: Modifier) {
    val c = Ui.c
    val far by androidx.compose.animation.core.animateFloatAsState(digits.coerceAtMost(6).toFloat(), Motion.soft(), label = "knot")
    val color = c.ink // the light thread of the cloth it lies on
    val line = c.lineStrong
    // The knot is worked out once for its size; each frame only draws it.
    androidx.compose.foundation.layout.Spacer(modifier.drawWithCache {
        val s = size.minDimension / 7.2f; val w = 7.dp.toPx()
        val parts = Knot.closed(size.width / 2, size.height / 2 + 0.3f * s, s, w, 48)
        val dots = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx())))
        onDrawBehind {
            parts.flatten().forEach { drawPath(it, if (wrong && digits == 0) color else line, style = dots) }
            val n = (far * 8).toInt()
            parts.take(n).flatten().forEach { cord(it, color, w, false) }
            if (n in 1..47) parts[n - 1].lastOrNull()?.let { p -> val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(p, false) }; if (m.length > 0f) drawCircle(color, w, m.getPosition(m.length)) }
        }
    })
}

private const val IDLE = 60_000L

@Composable
private fun Inside(v: Vault, trips: Trips) {
    val a = LocalActs.current
    val c = LocalContext.current
    val nav = LocalNav.current
    val space = v.space ?: return
    var kind by remember { mutableIntStateOf(-1) }
    var folder by remember { mutableStateOf<VaultFolder?>(null) }
    var text by remember { mutableStateOf<String?>(null) }
    val top = folder == null && kind == -1 && text == null // things in folders are found through their folder
    val source = remember(kind, folder?.id, text) { InvalidatingPagingSourceFactory { space.dao.paged(folder?.id ?: 0, top, kind, text.orEmpty()) } }
    LaunchedEffect(source) { space.dao.changes().collect { source.invalidate() } } // also a change that came during the first read
    val list = remember(source) { Pager(PagingConfig(60, enablePlaceholders = false, initialLoadSize = 60), pagingSourceFactory = source).flow }.collectAsLazyPagingItems()
    val folders by remember { space.dao.folders() }.collectAsStateWithLifecycle(emptyList())
    var open by remember { mutableStateOf<VaultItem?>(null) }
    var note by remember { mutableStateOf<VaultItem?>(null) }
    var add by remember { mutableStateOf(false) }
    var shoot by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var renameFolder by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var acts by remember { mutableStateOf<VaultItem?>(null) }
    var gone by remember { mutableStateOf<VaultItem?>(null) }
    var move by remember { mutableStateOf<VaultItem?>(null) }
    var rename by remember { mutableStateOf<VaultItem?>(null) }
    var out by remember { mutableStateOf<VaultItem?>(null) }
    var originals by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var busy by remember { mutableStateOf("") }
    var touched by remember { mutableIntStateOf(0) }
    fun close() { a.graph.scope.launch { v.close() } }
    LaunchedEffect(touched, busy) { if (busy.isEmpty()) { delay(IDLE); v.close() } }

    fun bring(all: List<Uri>, own: Boolean) {
        val uris = if (own) all.filter(Taken::claim) else all
        if (uris.isEmpty()) return
        busy = "Encrypting…"
        a.run {
            // Each for itself: one that cannot be read holds up none of the others, and what is in never goes in a second time.
            val into = ArrayList<Uri>(); var why: Exception? = null
            try {
                for ((i, u) in uris.withIndex()) {
                    if (uris.size > 1) busy = "Encrypting ${i + 1} of ${uris.size}"
                    try { bringIn(c, v, u, folder?.id ?: 0); into += u; if (own) drop(u) }
                    catch (x: CancellationException) { throw x }
                    catch (x: Exception) { why = x; if (v.space == null || Trouble.of(x) == Trouble.FULL) break }
                }
            } finally { busy = ""; if (own) uris.forEach(Taken::release) }
            if (!own) originals = withContext(Dispatchers.IO) { into.filter { mayDelete(c, it) } }
            why?.let { if (v.space == null) say(LOCKED_HALFWAY) else fault(it, if (uris.size > 1) "${uris.size - into.size} of ${uris.size} could not go in. " else "") }
        }
    }
    fun write(u: Uri, down: Boolean) {
        val x = out; out = null
        if (x == null || v.space == null) { unmake(c, u); a.say(LOCKED_MEANWHILE) } // locked and opened again, or the page was made anew meanwhile
        else { busy = "Writing the copy…"; a.run({ placed("A readable copy is saved", down).let { if (down) a.saved(c, it, u) else a.say(it) } }) { try { local { whole(c, u) { o -> if (x.path != null) v.open(x).use { it.copyTo(o) } else o.write((x.title + "\n\n" + x.body).trim().encodeToByteArray()) } } } finally { busy = "" } } }
    }
    DisposableEffect(trips) {
        val picked = { all: List<Uri> -> if (v.space != null) bring(all, false) else a.say(LOCKED_MEANWHILE) }; val made = ::write
        trips.picked = picked; trips.made = made
        onDispose { if (trips.picked === picked) { trips.picked = null; trips.made = null } }
    }
    fun choose(vararg types: String) = trips.pick(arrayOf(*types))

    // Closed while the camera was open: the photo waits, and goes in the next time the vault is opened.
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Taken.waiting(c) }.let { if (it.isNotEmpty()) bring(it, true) } }
    if (shoot) return Shutter({ shoot = false }, vault = true) { shoot = false; a.graph.vaultStays = false; if (v.space != null) bring(listOf(it), true) else a.say("The vault has locked itself. What you took goes in when you open it.") }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); touched++ } } }) {
        val shown = open?.let { o -> key(o.id) { remember { space.dao.itemFlow(o.id) }.collectAsStateWithLifecycle(o).value } }
        if (note != null) { NoteEditor(v, note!!, { touched++ }) { note = null } }
        else if (shown != null) VaultViewer(v, shown, { touched++ }, { acts = shown }) { open = null }
        else {
            BackHandler { if (text != null) text = null else if (folder != null) folder = null else { close(); nav.back() } }
            // Behind the parted seam it is the same cloth that hangs over the open vault.
            Hall(folder?.name ?: "Vault", if (folder != null) R.drawable.ic_folder else R.drawable.ic_key, Ui.c.dyes[0], { if (folder != null) folder = null else { close(); nav.back() } }, actions = {
                    IconBtn(R.drawable.ic_search, "Search", tint = Ui.c.text) { text = if (text == null) "" else null }
                    IconBtn(R.drawable.ic_fingerprint, "Lock now", tint = Ui.c.text) { close() }
                    Menu(listOfNotNull(MenuItem("New folder", R.drawable.ic_create_new_folder) { newFolder = true }, folder?.let { MenuItem("Rename this folder", R.drawable.ic_edit) { renameFolder = true } }, folder?.let { f -> MenuItem("Remove this folder", R.drawable.ic_delete) { folder = null; a.run { space.dao.emptyFolder(f.id); space.dao.dropFolder(f.id) } } }, MenuItem("PIN and fingerprint", R.drawable.ic_settings) { settings = true }), tint = Ui.c.text)
            }) {
                Spacer(Modifier.height(HEM_ROOM - 8.dp))
                text?.let { t -> Field(t, { text = it }, "Search names and notes", Modifier.padding(horizontal = 16.dp), start = { Glyph(R.drawable.ic_search, size = 20.dp, tint = Ui.c.text3) }) }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                    listOf(-1 to "All", VaultKind.PHOTO to "Photos and videos", VaultKind.DOCUMENT to "Documents", VaultKind.NOTE to "Notes").forEach { (k, n) -> Chip(n, kind == k) { kind = k } }
                }
                if (busy.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Spinner(); Say(busy, Type.bodySmall) }
                val dirs = if (top) folders else emptyList(); val wideWords = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f; val strand = Ui.c.lineStrong
                if (list.itemCount == 0 && list.loadState.refresh is LoadState.Loading) Skeleton() else if (list.itemCount == 0 && dirs.isEmpty()) Empty(if (text.isNullOrBlank()) "Nothing here yet" else "Nothing found", if (text.isNullOrBlank()) "What you add is encrypted before it is written to this phone." else "Try a shorter word.", Modifier.weight(1f), scene = if (!text.isNullOrBlank()) Bare.LENS else when (kind) { VaultKind.PHOTO -> Bare.FRAMES; VaultKind.DOCUMENT, VaultKind.NOTE -> Bare.SHEETS; else -> Bare.LOCK })
                else {
                    LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        // The folders are pockets, two in a row; one with large letters.
                        items(dirs.chunked(if (wideWords) 1 else 2), { "f${it.first().id}" }, { GridItemSpan(maxLineSpan) }) { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { row.forEach { f -> Pocket(space, f, Modifier.weight(1f)) { folder = f } }; if (row.size == 1 && !wideWords) Spacer(Modifier.weight(1f)) }
                        }
                        items(list.itemCount, list.itemKey { it.id }, { i -> GridItemSpan(if (list.peek(i)?.picture == true) 1 else maxLineSpan) }) { i ->
                            val x = list[i] ?: return@items
                            if (!x.picture) Card(out = 0.dp) { Item(x.title.ifEmpty { x.body.lineSequence().firstOrNull().orEmpty().ifEmpty { "Note" } }, if (x.kind == VaultKind.NOTE) x.body.lineSequence().firstOrNull { it.isNotBlank() }?.take(80) else size(c, x.size), if (x.kind == VaultKind.NOTE) R.drawable.ic_sticky_note_2 else R.drawable.ic_description, onLong = { acts = x }, end = { if (x.pinned) Glyph(R.drawable.ic_push_pin_fill, size = 16.dp, tint = Ui.c.text3); Say(moment(c, x.changedAt), Type.meta, color = Ui.c.text2, lines = 1) }) { if (x.kind == VaultKind.NOTE) note = x else if (x.kind == VaultKind.DOCUMENT && isPdf(x.mime) && Pdf.possible) open = x else acts = x } }
                            else {
                                val b by produceState<ImageBitmap?>(null, x.id) { value = withContext(Dispatchers.Default) { tiny(x.thumb) } }
                                // Pictures lie between threads, as in the gallery.
                                Box(Modifier.aspectRatio(1f).drawBehind { for (y in listOf(-4.5.dp.toPx(), size.height + 4.5.dp.toPx())) drawLine(strand, Offset(-3.dp.toPx(), y), Offset(size.width + 3.dp.toPx(), y), 1.4.dp.toPx()) }.clip(Shape.s).background(Ui.c.surface2).combinedClickable(onLongClickLabel = "More", onLongClick = { acts = x }, onClickLabel = "Open") { open = x }.semantics { contentDescription = if (x.kind == VaultKind.VIDEO) "Video ${x.title}" else "Photo ${x.title}" }, Alignment.Center) {
                                    b?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                                    if (x.kind == VaultKind.VIDEO) Glyph(R.drawable.ic_play_arrow, tint = Color.White, size = 32.dp)
                                }
                            }
                        }
                    }
                }
            }
            Fab(R.drawable.ic_add, "Add", Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp)) { add = true }
        }
    }
    if (add) Sheet({ add = false }) {
        Item("Note", "Passwords, numbers, thoughts", R.drawable.ic_edit_note) { add = false; note = VaultItem(kind = VaultKind.NOTE, folder = folder?.id ?: 0, createdAt = System.currentTimeMillis(), changedAt = 0) }
        Item("Take a photo or video", "With your phone's camera", R.drawable.ic_photo_camera) { add = false; shoot = true }
        Item("Photos and videos from this phone", null, R.drawable.ic_photo_library) { add = false; choose("image/*", "video/*") }
        Item("Documents", null, R.drawable.ic_description) { add = false; choose("*/*") }
    }
    folder?.takeIf { renameFolder }?.let { f -> Words2("Name of the folder", f.name, 60, { renameFolder = false }) { t -> renameFolder = false; folder = f.copy(name = t); a.run { space.dao.update(f.copy(name = t)) } } }
    if (newFolder) Words2("Name of the folder", "", 60, { newFolder = false }) { t -> newFolder = false; a.run { space.dao.add(VaultFolder(name = t)) } }
    acts?.let { x -> Sheet({ acts = null }) {
        Say(x.title.ifEmpty { "Without a name" }, Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), lines = 1)
        if (x.kind == VaultKind.DOCUMENT) Item("Open with another app", "That app sees the readable file and may keep a copy.", R.drawable.ic_open_in_new) { acts = null; ShareProvider.view(c, x.title.ifEmpty { "document" }, x.mime, { a.graph.vaultStays = it }) { v.open(x) } }
        if (x.kind != VaultKind.NOTE) Item("Rename", null, R.drawable.ic_edit) { acts = null; rename = x }
        Item(if (x.pinned) "Unpin" else "Pin to the top", null, R.drawable.ic_push_pin) { acts = null; a.run { space.dao.update(x.copy(pinned = !x.pinned, changedAt = x.changedAt + 1)) } }
        if (folders.isNotEmpty()) Item("Move to a folder", null, R.drawable.ic_folder) { acts = null; move = x }
        Item("Save a readable copy", "Outside the vault it is not encrypted any more.", R.drawable.ic_upload) { acts = null; out = x; trips.save(x.title.ifEmpty { "note" } + if (x.kind == VaultKind.NOTE) ".txt" else "") }
        Item("Delete", null, R.drawable.ic_delete, danger = true) { acts = null; gone = x }
    } }
    move?.let { x -> Sheet({ move = null }) { Say("Move to", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)); (listOf(VaultFolder(0, "No folder")) + folders).forEach { f -> Choice(f.name, null, x.folder == f.id) { move = null; a.run { space.dao.update(x.copy(folder = f.id)) } } } } }
    rename?.let { x -> Words2("Name", x.title, 120, { rename = null }) { t -> rename = null; a.run { space.dao.update(x.copy(title = t, changedAt = System.currentTimeMillis())) } } }
    gone?.let { x -> Ask("Delete for good?", "It is removed from the vault and its key is destroyed. Nobody can bring it back.", "Delete", onNo = { gone = null }) { gone = null; open = null; a.run { v.delete(x) } } }
    if (originals.isNotEmpty()) Ask("Delete the originals too?", "The encrypted copies are safe in the vault. ${if (originals.size == 1) "The original is" else "${originals.size} originals are"} still readable on this phone.", "Delete the originals", no = "Keep them", onNo = { originals = emptyList() }) {
        val x = originals; originals = emptyList()
        a.run { val left = withContext(Dispatchers.IO) { x.count { u -> runCatching { DocumentsContract.deleteDocument(c.contentResolver, u) }.getOrDefault(false).not() } }; if (left > 0) say("Android did not allow deleting $left of them.") }
    }
    if (settings) VaultSettings(v) { settings = false }
}

private val VaultItem.picture get() = kind == VaultKind.PHOTO || kind == VaultKind.VIDEO

private fun mayDelete(c: Context, u: Uri) = runCatching { c.contentResolver.query(u, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { it.moveToFirst() && it.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0 } == true }.getOrDefault(false)

private suspend fun bringIn(c: Context, v: Vault, u: Uri, folder: Long) = withContext(Dispatchers.IO) {
    val p = Attach.look(c, u)
    var w = 0; var h = 0; var millis = 0L; var small: ByteArray? = null
    val kind = when { p.mime.startsWith("image/") -> VaultKind.PHOTO; p.mime.startsWith("video/") -> VaultKind.VIDEO; else -> VaultKind.DOCUMENT }
    if (kind == VaultKind.PHOTO) runCatching { Attach.bitmap(c, u, 320) }.getOrNull()?.let { w = it.width; h = it.height; small = Attach.thumb(it, 320) }
    if (kind == VaultKind.VIDEO) runCatching { MediaMetadataRetriever().use { m -> m.setDataSource(c, u); millis = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0; m.getFrameAtTime(0)?.let { w = it.width; h = it.height; small = Attach.thumb(it, 320) } } }
    local { v.addFile(kind, p.name, p.mime, folder, w, h, millis, small) { o -> (c.contentResolver.openInputStream(u) ?: throw java.io.FileNotFoundException("no file")).use { it.copyTo(o, 1 shl 16) } } }
}

/** The vault never speaks to the service: a file that breaks off here is not a bad network, and must not be called one. */
private inline fun <T> local(block: () -> T): T = try { block() } catch (x: IOException) { throw if (Trouble.of(x) == Trouble.NETWORK) IllegalStateException(x) else x }

@Composable
private fun VaultViewer(v: Vault, x: VaultItem, onTouch: () -> Unit, onMore: () -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val film = x.kind == VaultKind.VIDEO
    if (film) LaunchedEffect(Unit) { while (true) { delay(20_000); onTouch() } } // watching is not leaving
    val s = v.space ?: return Box(Modifier.fillMaxSize().background(Ui.c.bg))
    val more: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = { IconBtn(R.drawable.ic_more_vert, "More", tint = androidx.compose.material3.LocalContentColor.current, onClick = onMore) }
    if (x.kind == VaultKind.DOCUMENT) return PdfBook("v${x.id}", x.title.ifEmpty { "Document" }, { v.open(x) }, onClose, onMore, more)
    Lightbox(1, 0, key = { "v${x.id}" }, onClose = onClose, film = { film }, glow = { Glow.of(x.thumb) },
        head = { Say(x.title, Type.titleSmall, color = androidx.compose.material3.LocalContentColor.current, lines = 1) }, tools = { more() }) { _, front ->
        // Nothing of the vault is remembered outside it: no place to go on from, no small window over other apps.
        if (film) FilmPlayer("v${x.id}", { s.files.seek(x.path!!, x.key) }, x.width, x.height, front, this, window = false, title = x.title.ifEmpty { "Video" })
        else ZoomPicture("v${x.id}", { v.open(x) }, this)
    }
}

/** Saves by itself, a moment after the last key and when leaving. */
@Composable
private fun NoteEditor(v: Vault, x: VaultItem, onTouch: () -> Unit, onClose: () -> Unit) {
    val a = LocalActs.current
    var id by remember { mutableLongStateOf(x.id) }
    var title by remember { mutableStateOf(x.title) }
    var body by remember { mutableStateOf(x.body) }
    val lock = remember { kotlinx.coroutines.sync.Mutex() }
    suspend fun save() { lock.lock(); try {
        val d = v.space?.dao ?: return
        if (title.isBlank() && body.isBlank() && id == 0L || id != 0L && d.item(id)?.let { it.title == title && it.body == body } == true) return
        val now = System.currentTimeMillis()
        if (id == 0L) id = d.add(x.copy(title = title, body = body, changedAt = now)) else d.item(id)?.let { d.update(it.copy(title = title, body = body, changedAt = now)) }
    } finally { lock.unlock() } }
    // On a full phone nothing is written: it is said, and the page stays with the words in it until the person gives them up.
    var stuck by remember { mutableStateOf(false) }
    suspend fun kept(): Boolean = try { save(); true } catch (x: CancellationException) { throw x } catch (x: Exception) { a.fault(x, "The note is not saved. "); false }
    LaunchedEffect(title, body) { onTouch(); delay(600); kept() }
    fun leave() { a.graph.scope.launch { if (kept()) onClose() else stuck = true } }
    BackHandler(onBack = ::leave)
    if (stuck) Ask("Leave without saving?", "The note could not be saved. What you wrote since it was last saved would be lost.", "Leave", no = "Stay", onNo = { stuck = false }) { stuck = false; onClose() }
    PrivateKeys(true) {
        Column(Modifier.fillMaxSize().imePadding()) {
            TopBar("Note", ::leave)
            // The note is a patch as large as the page: it is sewn on once, and what is long scrolls inside of it.
            Column(Modifier.weight(1f).safeBottom().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp).fillMaxSize().clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).background(Ui.c.surface).sewn(Ui.dye.solid, 16.dp, true, false)
                .padding(7.dp).verticalScroll(rememberScrollState()).padding(horizontal = 13.dp, vertical = 11.dp), Arrangement.spacedBy(10.dp)) {
                Box { BasicTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth().semantics { contentDescription = "Title" }, textStyle = Type.title.written().copy(color = Ui.c.text), singleLine = true, cursorBrush = SolidColor(Ui.c.ink)); if (title.isEmpty()) Say("Title", Type.title, color = Ui.c.text3) }
                Box { BasicTextField(body, { body = it.take(100_000) }, Modifier.fillMaxWidth().semantics { contentDescription = "Note" }, textStyle = Type.body.written().copy(color = Ui.c.text), minLines = 12, cursorBrush = SolidColor(Ui.c.ink)); if (body.isEmpty()) Say("Write here", Type.body, color = Ui.c.text3) }
            }
        }
    }
}

@Composable
private fun VaultSettings(v: Vault, onClose: () -> Unit) {
    val a = LocalActs.current
    val host = LocalHost.current
    val finger = remember { vaultFinger(a.graph.app) }
    var on by remember { mutableStateOf(finger.on) }
    var pin by remember { mutableStateOf(false) }
    var second by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    Sheet(onClose) {
        Say("PIN and fingerprint", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        if (finger.possible) Toggle("Open with fingerprint", "Opens this vault. Stops working when a new finger is added to the phone.", on, icon = R.drawable.ic_fingerprint) { x -> if (x) { val k = v.key(); if (host != null && k != null) finger.enable(host, k.first, k.second, "Open the vault with your fingerprint") { on = true } } else { finger.off(); on = false } }
        Item("Change the PIN", null, R.drawable.ic_key) { pin = true }
        Item("Second PIN", "Opens a different, separate vault. Use it if someone makes you open the app. This hides; it is not stronger encryption.", R.drawable.ic_visibility_off) { second = true }
        Item("Delete the vault", "Everything in it, behind either PIN.", R.drawable.ic_delete, danger = true) { gone = true }
    }
    if (pin) PinSheet("Change the PIN", listOf("PIN you use now", "New PIN", "New PIN again"), { pin = false }) { x -> if (x[1] != x[2]) "The new PINs differ." else if (!v.changePin(x[0], x[1])) "The PIN you use now is not right." else { pin = false; a.say("The PIN is changed"); null } }
    if (second) PinSheet("Second PIN", listOf("Second PIN", "The same again"), { second = false }, "It opens an empty vault that you can fill with harmless things. Attention: if you have set a second PIN before, everything behind the other PIN is deleted now, whichever of the two you are using.") { x -> if (x[0] != x[1]) "The two PINs differ." else { v.setDecoy(x[0]); second = false; a.say("The second PIN is set"); null } }
    if (gone) Ask("Delete the vault?", "The keys are destroyed first. After that nobody can read what was inside, not even with special tools.", "Delete the vault", onNo = { gone = false }) { gone = false; onClose(); finger.off(); a.run { v.destroy() } }
}

@Composable
private fun PinSheet(title: String, names: List<String>, onClose: () -> Unit, note: String? = null, onDone: suspend (List<String>) -> String?) = Sheet(onClose) {
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf(names.map { "" }) }
    var bad by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say(title, Type.title)
        if (note != null) Say(note, Type.bodySmall, color = Ui.c.text2)
        names.forEachIndexed { i, n -> Field(all[i], { t -> bad = null; all = all.toMutableList().also { it[i] = t.filter(Char::isDigit).take(16) } }, n, keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword), visual = androidx.compose.ui.text.input.PasswordVisualTransformation()) }
        if (bad != null) Say(bad!!, Type.bodySmall, color = Ui.c.danger)
        Button("Save", Modifier.fillMaxWidth(), enabled = all.all { it.length >= 4 }, busy = busy) { busy = true; scope.launch { try { bad = onDone(all) } catch (x: CancellationException) { throw x } catch (x: Exception) { bad = if (x.message == "pin_taken") "Choose another PIN." else explain(x) } finally { busy = false } } }
    }
}

/** Nothing readable that is only half there stays outside: the empty or cut file goes again. */

private const val LOCKED_HALFWAY = "The vault locked itself meanwhile, so not everything went in. Open it and look what is there."
private const val LOCKED_MEANWHILE = "The vault locked itself meanwhile, so nothing was done. Open it and try again."

/** A folder as a pocket: sewn on three sides, open on top, and the edges of what is in it look out, up to three. An empty one lies flat. */
@Composable
private fun Pocket(space: Vault.Space, f: VaultFolder, modifier: Modifier, onClick: () -> Unit) {
    val dye = Ui.c.dyes[0]; val c = Ui.c
    // Only the first three are read, and how many follow them.
    val n by produceState<Int?>(null, f.id) { space.dao.changes().collect { runCatching { space.dao.paged(f.id, false, -1, "").load(androidx.paging.PagingSource.LoadParams.Refresh(null, 3, false)) }.onFailure { if (it is CancellationException) throw it }.getOrNull().let { p -> if (p is androidx.paging.PagingSource.LoadResult.Page<Int, VaultItem>) value = p.data.size + maxOf(p.itemsAfter, 0) } } } // a vault that locks itself meanwhile says nothing more
    val count = n ?: 0
    Column(modifier.clip(Shape.m).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).drawBehind {
        val lip = 20.dp.toPx(); val e = 1.dp.toPx(); val r = 14.dp.toPx(); val w = size.width; val h = size.height
        for (i in minOf(count, 3) - 1 downTo 0) { // the hindmost first
            val x = 16.dp.toPx() + i * 9.dp.toPx(); val y = 13.dp.toPx() - i * 5.dp.toPx(); val wide = w - 2 * x
            rotate(listOf(-1.6f, 2.2f, -3f)[i] * minOf(1f, 150.dp.toPx() / w), Offset(w / 2, h)) {
                drawRoundRect(c.surface3, Offset(x, y), Size(wide, h / 2), CornerRadius(5.dp.toPx())); drawRoundRect(c.text3, Offset(x, y), Size(wide, h / 2), CornerRadius(5.dp.toPx()), Stroke(e))
            }
        }
        val body = Path().apply { moveTo(0f, lip); if (count > 0) quadraticTo(w / 2, lip + 9.dp.toPx(), w, lip) else lineTo(w, lip); lineTo(w, h - r); quadraticTo(w, h, w - r, h); lineTo(r, h); quadraticTo(0f, h, 0f, h - r); close() }
        drawPath(body, dye.cloth)
        val i = 5.dp.toPx()
        val seam = Path().apply { moveTo(i, lip + i); lineTo(i, h - r); quadraticTo(i, h - i, r, h - i); lineTo(w - r, h - i); quadraticTo(w - i, h - i, w - i, h - r); lineTo(w - i, lip + i) }
        drawPath(seam, dye.onCloth.copy(alpha = 0.75f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.5.dp.toPx()))))
    }.heightIn(min = 112.dp).padding(start = 16.dp, end = 14.dp, top = 40.dp, bottom = 16.dp)) {
        Say(f.name, Type.titleSmall, color = dye.onCloth, lines = 2)
        Say(when (n) { null -> " "; 0 -> "Empty"; 1 -> "1 thing"; else -> "$n things" }, Type.bodySmall, color = dye.onCloth.copy(alpha = 0.85f))
    }
}

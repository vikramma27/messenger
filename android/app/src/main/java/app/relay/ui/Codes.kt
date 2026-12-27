package app.relay.ui

import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import android.Manifest
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.relay.R
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/** A QR code with round dots, always dark on white, because scanners need that in the dark theme as well. */
@Composable
fun Qr(text: String, modifier: Modifier, label: String) {
    val m = remember(text) { Encoder.encode(text, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix }
    Canvas(modifier.clip(Shape.l).background(Color.White).padding(14.dp).semantics { contentDescription = label }) {
        val n = m.width
        val u = size.minDimension / n
        val ink = Color(0xFF14121A)
        fun corner(x: Int, y: Int) {
            drawRoundRect(ink, Offset((x + 0.5f) * u, (y + 0.5f) * u), androidx.compose.ui.geometry.Size(6 * u, 6 * u), CornerRadius(1.8f * u), Stroke(u))
            drawRoundRect(ink, Offset((x + 2) * u, (y + 2) * u), androidx.compose.ui.geometry.Size(3 * u, 3 * u), CornerRadius(0.9f * u))
        }
        for (y in 0 until n) for (x in 0 until n) {
            if (x < 7 && y < 7 || x >= n - 7 && y < 7 || x < 7 && y >= n - 7) continue
            if (m.get(x, y).toInt() == 1) drawCircle(ink, u * 0.46f, Offset((x + 0.5f) * u, (y + 0.5f) * u))
        }
        corner(0, 0); corner(n - 7, 0); corner(0, n - 7)
    }
}

internal fun readQr(s: LuminanceSource): String? = listOf(s, s.invert()).firstNotNullOfOrNull { x -> runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(x)), mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")).text }.getOrNull() }

/** The camera, looking for a code. Pictures of codes can be opened too. [note] says what was wrong with the last one. */
@Composable
fun CodeScanner(reason: String, modifier: Modifier, active: Boolean, note: String?, onText: (String) -> Unit) {
    val c = LocalContext.current
    val access = remember { Access(c) }
    var ok by remember { mutableStateOf(access.has(Manifest.permission.CAMERA)) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok = it; refused = !it }
    var miss by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pick = rememberGallery { all ->
        val u = all.first()
        scope.launch {
            val t = withContext(Dispatchers.IO) { // a photo of 200 megapixels must neither stop the page nor fill the memory
                runCatching { decode({ c.contentResolver.openInputStream(u)!! }, 1600, CLOSE) }.getOrNull()?.let { val px = IntArray(it.width * it.height); it.getPixels(px, 0, it.width, 0, 0, it.width, it.height); readQr(RGBLuminanceSource(it.width, it.height, px)) }
            }
            miss = t == null; if (t != null) onText(t)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { ok = access.has(Manifest.permission.CAMERA) }
    Column(modifier.fillMaxWidth()) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp).clip(Shape.xl).background(Color.Black).testTag("camera"), Alignment.Center) {
            val low = maxHeight < 240.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 2f)
            if (ok) {
                Finder(active, onText)
                Rings(Modifier.fillMaxSize(), inner = 120.dp, count = 3, moving = active, color = Color.White.copy(alpha = 0.5f))
            } else OnBlack { Column(Modifier.padding(if (low) 16.dp else 32.dp), Arrangement.spacedBy(if (low) 10.dp else 16.dp), Alignment.CenterHorizontally) {
                if (!low) Glyph(R.drawable.ic_photo_camera, size = 36.dp, tint = Color.White)
                // The button has its place first and the words take the rest: on a small phone it was pushed out of the field.
                Whole(if (refused) "Android is not allowing the camera. You can change that in the app's settings, or open a picture of the code." else reason, Type.body.copy(textAlign = TextAlign.Center), Modifier.weight(1f, false), Color.White, 0.6f, 12)
                Button(if (refused) "Open settings" else "Use the camera") { if (refused) access.openDetails() else ask.launch(Manifest.permission.CAMERA) }
            } }
        }
        val said = note ?: if (miss) "There is no readable code in that picture." else null
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.Center, Alignment.CenterVertically) {
            if (said != null) Say(said, Type.bodySmall, Modifier.weight(1f), Ui.c.danger)
            Button("Open a picture", kind = Btn.TEXT, small = true, icon = R.drawable.ic_image) { miss = false; pick.open() }
        }
    }
}

/** The camera sees the same code many times in a second: it goes on once, and once more after a while, for what was tried with it may have failed. */
internal class OnceMore {
    private var last = ""; private var at = 0L
    fun takes(code: String, now: Long): Boolean { if (code == last && now - at < 4_000) return false; last = code; at = now; return true }
}

@Composable
private fun Finder(active: Boolean, onText: (String) -> Unit) {
    val c = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember { PreviewView(c).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val say by rememberUpdatedState(onText)
    val on by rememberUpdatedState(active)
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val worker = Executors.newSingleThreadExecutor()
        val provider = runCatching { ProcessCameraProvider.awaitInstance(c) }.getOrElse { failed = true; return@LaunchedEffect }
        try {
            val fresh = OnceMore()
            val look = ImageAnalysis.Builder().setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()).build()
            look.setAnalyzer(worker) { p -> p.use { if (on) read(it)?.let { t -> if (fresh.takes(t, android.os.SystemClock.elapsedRealtime())) view.post { say(t) } } } }
            provider.unbindAll()
            val back = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            provider.bindToLifecycle(owner, back, Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }, look)
            awaitCancellation()
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { failed = true } finally { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { provider.unbindAll() }; worker.shutdown() }
    }
    if (failed) Say("The camera cannot be used at the moment. Another app may be using it.", color = Color.White, align = TextAlign.Center, modifier = Modifier.padding(32.dp)) else AndroidView({ view }, Modifier.fillMaxSize())
}

private fun read(p: ImageProxy): String? {
    val y = p.planes[0]
    val b = ByteArray(y.buffer.remaining()).also { y.buffer.get(it) }
    if (b.size < y.rowStride * (p.height - 1) + p.width) return null
    return readQr(PlanarYUVLuminanceSource(b.copyOf(y.rowStride * p.height), y.rowStride, p.height, 0, 0, p.width, p.height, false))
}

package app.relay.ui

import android.Manifest
import android.annotation.SuppressLint
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.video.AudioConfig
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.relay.R
import java.io.File

/** Takes photos and videos for a chat. They never appear in the phone's gallery. */
@Composable
fun CameraPage(chat: String) {
    val nav = LocalNav.current
    var taken by remember { mutableStateOf<Uri?>(null) }
    val u = taken
    if (u == null) Shutter({ nav.back() }) { taken = it }
    else SendPage(chat, listOf(u), false, "", null, { drop(u); taken = null }) { drop(u); nav.back() }
}

/** Unencrypted only until it was sent or thrown away. */
internal fun drop(u: Uri) { if (u.scheme == "file") File(u.path!!).delete() }

@SuppressLint("MissingPermission")
@Composable
fun Shutter(onClose: () -> Unit, onTaken: (Uri) -> Unit) {
    val c = LocalContext.current
    val a = LocalActs.current
    val owner = LocalLifecycleOwner.current
    val feel = haptics()
    val access = remember { Access(c) }
    var ok by remember { mutableStateOf(access.has(Manifest.permission.CAMERA)) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok = it; refused = !it }
    LaunchedEffect(Unit) { if (!ok) ask.launch(Manifest.permission.CAMERA) }
    BackHandler(onBack = onClose)
    LightBars()
    if (!ok) return OnBlack { Column(Modifier.fillMaxSize().background(Color.Black).padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Glyph(R.drawable.ic_photo_camera, size = 40.dp, tint = Color.White)
        Say(if (refused) "Android is not allowing the camera. You can change that in the app's settings." else "The camera is needed to take photos and videos here.", Type.body, color = Color.White, align = TextAlign.Center)
        Button(if (refused) "Open settings" else "Use the camera") { if (refused) access.openDetails() else ask.launch(Manifest.permission.CAMERA) }
        Button("Back", kind = Btn.TEXT, onClick = onClose)
    } }

    var video by remember { mutableStateOf(false) }
    var flash by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_OFF) }
    var running by remember { mutableStateOf<Recording?>(null) }
    var millis by remember { mutableLongStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val lens = remember {
        LifecycleCameraController(c).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            videoCaptureQualitySelector = QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.HD))
        }
    }
    DisposableEffect(owner) { runCatching { lens.bindToLifecycle(owner) }.onFailure { a.say("The camera is in use by another app.") }; onDispose { running?.stop(); lens.unbind() } }
    fun file(ending: String) = File(File(c.cacheDir, "camera").apply { mkdirs() }, "${System.currentTimeMillis()}.$ending")
    val main = ContextCompat.getMainExecutor(c)

    fun photo() {
        busy = true
        feel.play(Tap.START)
        val f = file("jpg")
        lens.imageCaptureFlashMode = flash
        lens.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), main, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) { busy = false; onTaken(Uri.fromFile(f)) }
            override fun onError(x: ImageCaptureException) { busy = false; f.delete(); a.say("The photo could not be taken. Try again.") }
        })
    }
    fun film(sound: Boolean) {
        val f = file("mp4")
        feel.play(Tap.START)
        running = lens.startRecording(FileOutputOptions.Builder(f).setDurationLimitMillis(LONGEST).build(), if (sound) AudioConfig.create(true) else AudioConfig.AUDIO_DISABLED, main) { e ->
            millis = e.recordingStats.recordedDurationNanos / 1_000_000
            if (e is VideoRecordEvent.Finalize) {
                running = null
                if (e.hasError() && e.error != VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED) { f.delete(); a.say("The video could not be recorded. Try again.") } else onTaken(Uri.fromFile(f))
            }
        }
    }
    val askSound = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { film(it) }

    OnBlack { Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ PreviewView(it).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; controller = lens } }, Modifier.fillMaxSize().semantics { contentDescription = "Camera picture. Pinch to zoom." })
        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent))).statusBarsPadding().padding(4.dp).padding(bottom = 28.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_close, "Close", tint = Color.White, onClick = onClose)
            if (running != null) Row(Modifier.clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(8.dp).clip(Shape.full).background(Ui.c.danger)); Say(length(millis), Type.label, color = Color.White) }
            if (!video) IconBtn(if (flash == ImageCapture.FLASH_MODE_ON) R.drawable.ic_flash_on else R.drawable.ic_flash_off, if (flash == ImageCapture.FLASH_MODE_ON) "Flash is on" else "Flash is off", tint = Color.White) { flash = if (flash == ImageCapture.FLASH_MODE_ON) ImageCapture.FLASH_MODE_OFF else ImageCapture.FLASH_MODE_ON }
            else Box(Modifier.size(48.dp))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            if (running == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Photo", !video) { video = false; lens.setEnabledUseCases(CameraController.IMAGE_CAPTURE) }
                Chip("Video", video) { video = true; lens.setEnabledUseCases(CameraController.VIDEO_CAPTURE) }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                Box(Modifier.size(48.dp))
                val name = if (!video) "Take a photo" else if (running == null) "Start the video" else "Stop the video"
                Box(Modifier.size(76.dp).clip(Shape.full).border(4.dp, Color.White, Shape.full).clickable(enabled = !busy, onClickLabel = name) {
                    if (!video) photo() else running?.stop() ?: if (access.has(Manifest.permission.RECORD_AUDIO)) film(true) else askSound.launch(Manifest.permission.RECORD_AUDIO)
                }.semantics { contentDescription = name }.padding(if (running != null) 24.dp else 9.dp), Alignment.Center) {
                    if (busy) Spinner(color = Color.White) else Box(Modifier.fillMaxSize().clip(if (running != null) RoundedCornerShape(6.dp) else Shape.full).background(if (video) Ui.c.danger else Color.White))
                }
                if (running == null) IconBtn(R.drawable.ic_cameraswitch, "Switch camera", tint = Color.White) { val other = if (lens.cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA; if (runCatching { lens.hasCamera(other) }.getOrDefault(false)) lens.cameraSelector = other }
                else Box(Modifier.size(48.dp))
            }
        }
    } }
}

private const val LONGEST = 5 * 60_000L

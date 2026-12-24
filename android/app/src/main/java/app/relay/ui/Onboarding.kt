package app.relay.ui

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.BuildConfig
import app.relay.Graph
import app.relay.R
import app.relay.core.Accounts
import app.relay.core.Invite
import app.relay.core.Mark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class Step { OPENING, SCAN, MARK, RESTORE, LINK, READY }

/** Begin, make your mark, let it reach you. No phone number, no email, no password. */
@Composable
fun Onboarding(graph: Graph, link: String?, onLinkTaken: () -> Unit) {
    val e = graph.engine
    val self by e.me.collectAsStateWithLifecycle()
    val joined = self != null
    var step by rememberSaveable { mutableStateOf(if (joined) Step.READY else if (graph.begin == "link") Step.LINK.also { graph.begin = null } else Step.OPENING) }
    var invited by rememberSaveable { mutableStateOf<String?>(null) }
    val invite = remember(invited) { invited?.let { Invite.parse(it, BuildConfig.SCHEME) } }
    var foreign by remember { mutableStateOf(false) }
    fun take(text: String): Boolean {
        val i = Invite.parse(text, BuildConfig.SCHEME) ?: return false
        if (i.server.host != graph.home.host) { foreign = true; return true }
        invited = text; step = Step.MARK
        return true
    }
    LaunchedEffect(link) { if (link != null && !joined) { take(link); onLinkTaken() } }
    BackHandler(step != Step.OPENING && step != Step.READY) { step = Step.OPENING }
    AnimatedContent(step, Modifier.fillMaxSize(), { fadeIn(Motion.page()) togetherWith fadeOut(Motion.exit()) }, label = "step") { s ->
        when (s) {
            Step.OPENING -> Opening(invite) { step = it }
            Step.SCAN -> Scan({ step = Step.OPENING }, ::take)
            Step.MARK -> MarkStep(graph, invite, { step = Step.OPENING }) { step = Step.READY }
            Step.RESTORE -> RestoreStep(graph, { step = Step.OPENING }) { step = Step.READY }
            Step.LINK -> LinkStep(graph, { step = Step.OPENING }) { step = Step.READY }
            Step.READY -> ReadyStep { graph.scope.launch { e.save { it.copy(introDone = true) } } }
        }
    }
    if (foreign) Ask("This invitation is not for this app", "It names a service this app does not know. Ask the person for a new invitation.", "All right", danger = false, no = "Close", onNo = { foreign = false }) { foreign = false }
}

/** Where you are in the three steps: a thread that is tied once for each step done. */
@Composable
internal fun Steps(at: Int, color: Color, ground: Color, modifier: Modifier = Modifier) {
    val still = Ui.still
    val upTo by animateFloatAsState(at.toFloat(), if (still) snap() else Motion.soft(), label = "steps")
    Canvas(modifier.fillMaxWidth().height(24.dp).semantics { contentDescription = "Step ${at + 1} of 3" }) {
        val y = size.height / 2; val x = listOf(0.1f, 0.5f, 0.9f).map { it * size.width }
        val w = 3.dp.toPx(); val end = x[0] + (x[2] - x[0]) * upTo / 2
        drawLine(color, Offset(if (at == 1) 48.dp.toPx() else 0f, y), Offset(end, y), w, StrokeCap.Round) // the arrow back needs its place
        drawLine(color.copy(alpha = 0.55f), Offset(end, y), Offset(size.width, y), 2.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx())))
        x.forEachIndexed { i, at2 -> knot(Offset(at2, y), color, ground, (if (i == at) 7 else 5).dp.toPx(), open = i > at) }
    }
}

/** A knot that ties itself on woven cloth. Touch the cloth and it moves. */
@Composable
private fun Opening(invite: Invite?, go: (Step) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().background(Ui.c.bg)) {
    val dye = Ui.c.dyes[0]
    val still = Ui.still
    val tie = remember { Animatable(if (still) 1f else 0f) }
    val ripple = remember { Animatable(0f) }
    var origin by remember { mutableStateOf<Offset?>(null) }
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { if (!still) { tie.animateTo(1f, tween(1_500, 150, androidx.compose.animation.core.FastOutSlowInEasing)); ripple.snapTo(0.9f) } }
    LaunchedEffect(ripple.value > 0f) { if (ripple.value > 0f) { launch { ripple.animateTo(0f, tween(1_600)) }; val t0 = withFrameNanos { it }; while (ripple.value > 0f) phase.floatValue = (withFrameNanos { it } - t0) / 1e9f * 9f } }
    val scope = rememberCoroutineScope()
    val wide = maxWidth > 700.dp && maxWidth > maxHeight
    val tall = if (wide) maxHeight else (maxHeight - 400.dp).coerceIn(150.dp, 520.dp) + 32.dp
    val cream = Color(0xFFF8F6F1)
    Box((if (wide) Modifier.fillMaxHeight().fillMaxWidth(0.5f) else Modifier.fillMaxWidth().height(tall)).cloth(dye.cloth, ripple.value, origin) { phase.floatValue }.pointerInput(still) { detectTapGestures { if (!still) { origin = it; scope.launch { ripple.snapTo(1f) } } } }) {
        Canvas(Modifier.fillMaxSize()) {
            val s = minOf(size.width / 11.4f, (size.height - 110.dp.toPx()) / 7f); val w = s / 3
            val k = Knot.running(size.width / 2, size.height * (if (wide) 0.45f else 0.47f), s, w, -w, size.width + w)
            k.upTo(tie.value).forEach { cord(it, cream, w) }
        }
        Steps(0, cream, dye.cloth, Modifier.statusBarsPadding().padding(top = 10.dp))
    }
    val panel = if (wide) Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.5f) else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight - 120.dp).clip(Shape.sheet).background(Ui.c.bg)
    Column(panel.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp).padding(top = 26.dp, bottom = 10.dp), if (wide) Arrangement.Center else Arrangement.Top) {
        if (invite != null && invite.who.isNotEmpty()) Say("${invite.who} invited you", Type.label, Modifier.padding(bottom = 4.dp), dye.solid)
        Say(stringResource(R.string.app_name), Type.welcome, Modifier.semantics { heading() })
        Say("Conversations tied only to the people in them. No phone number, no email, no password.", Type.body, Modifier.padding(top = 8.dp, bottom = 20.dp), Ui.c.text2)
        Button("Begin") { go(Step.MARK) }
        Spacer(Modifier.height(10.dp))
        Button("I have an invitation", kind = Btn.OUTLINE) { go(Step.SCAN) }
        FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) {
            Button("Restore from a backup", kind = Btn.TEXT, small = true) { go(Step.RESTORE) }
            Button("Link to my other phone", kind = Btn.TEXT, small = true) { go(Step.LINK) }
        }
        Say("Your account is made on this phone and stays on it.", Type.caption, Modifier.fillMaxWidth().padding(vertical = 8.dp), Ui.c.text2, align = TextAlign.Center)
    }
}

/** The frame of every step after the first: back, title, content, and one button that stays in reach. */
@Composable
internal fun StepFrame(title: String, onBack: (() -> Unit)?, step: Int? = null, bottom: @Composable ColumnScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
    if (step == null) TopBar("", onBack) else Box(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp), Alignment.Center) { Steps(step, Ui.dye.solid, Ui.c.bg); if (onBack != null) IconBtn(R.drawable.ic_arrow_back, "Back", Modifier.align(Alignment.CenterStart).padding(start = 4.dp).background(Ui.c.bg, Shape.full), onClick = onBack) }
    Column(Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
        Say(title, Type.headline, Modifier.padding(bottom = 12.dp).semantics { heading() })
        content()
        Spacer(Modifier.height(16.dp))
    }
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 24.dp).safeBottom().padding(bottom = 12.dp), content = bottom)
}

// ---- an invitation

@Composable
private fun Scan(onBack: () -> Unit, take: (String) -> Boolean) {
    var paste by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    var bad by remember { mutableStateOf<String?>(null) }
    fun read(text: String) { bad = if (take(text)) null else "That is not an invitation. Ask for a new link or code." }
    if (paste) StepFrame("Paste the invitation", { paste = false; bad = null }, bottom = { Button("Continue", enabled = typed.isNotBlank()) { read(typed) } }) {
        Say("The link somebody sent you. It starts with ${BuildConfig.SCHEME}:// or https://", Type.body, Modifier.padding(bottom = 16.dp), Ui.c.text2)
        Field(typed, { typed = it; bad = null }, "Invitation link", note = bad, bad = bad != null, single = false, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
    } else Column(Modifier.fillMaxSize()) {
        TopBar("Your invitation", onBack)
        CodeScanner("To read the invitation code. The camera is used only while this screen is open.", Modifier.weight(1f), active = true, note = bad, onText = ::read)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).safeBottom(), Arrangement.Center) { Button("Paste the link", kind = Btn.TEXT) { paste = true } }
    }
}

@Composable
internal fun Fact(name: String, value: String, color: Color = Ui.c.text, @DrawableRes icon: Int? = null) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { }) {
    Say(name, Type.bodySmall, Modifier.widthIn(min = 84.dp), Ui.c.text3)
    if (icon != null) Glyph(icon, Modifier.padding(end = 8.dp), 20.dp, color)
    Say(value, Type.bodySmall, Modifier.weight(1f), color)
}

private val HANDLE = Regex("[a-z][a-z0-9_]{2,23}")

/** A handle nobody has to think about: from the name where it has plain letters, always with four digits. */
private fun handleFor(name: String): String {
    val plain = java.text.Normalizer.normalize(name.substringBefore(' '), java.text.Normalizer.Form.NFD).lowercase().filter { it in 'a'..'z' }.take(16)
    return (if (plain.length >= 2) plain else "friend") + (1000 + java.security.SecureRandom().nextInt(9000))
}

/** The whole sign-up: a drawing, a colour and a name. */
@Composable
private fun MarkStep(graph: Graph, invite: Invite?, onBack: () -> Unit, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var handle by rememberSaveable { mutableStateOf("") }
    var own by rememberSaveable { mutableStateOf(false) }
    var dye by rememberSaveable { mutableIntStateOf(java.security.SecureRandom().nextInt(8)) }
    var drawn by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf<Throwable?>(null) }
    val scope = rememberCoroutineScope()
    val taken = (bad as? app.relay.core.Refused)?.code == "handle_taken"
    LaunchedEffect(name) { if (!own) handle = if (name.isBlank()) "" else handleFor(name) }
    Dyed(Ui.c.dyes[dye]) {
        StepFrame("Make your mark", if (busy) null else onBack, 1, {
            if (bad != null && !taken) Say(explain(bad!!), Type.bodySmall, Modifier.padding(bottom = 10.dp), Ui.c.danger)
            Button(if (busy) "Making your account" else "Continue", enabled = name.isNotBlank() && HANDLE.matches(handle), busy = busy) {
                busy = true; bad = null
                scope.launch {
                    try { graph.engine.account.join(graph.home, handle, name, Mark.of(dye, Mark.lines("$dye|$drawn")), invite); onDone() }
                    catch (x: CancellationException) { throw x } catch (x: Exception) { bad = x; if ((x as? app.relay.core.Refused)?.code == "handle_taken" && !own) handle = handleFor(name) } finally { busy = false }
                }
            }
        }) {
            if (invite != null && invite.who.isNotEmpty()) Say("${invite.who} will be your first contact.", Type.label, Modifier.padding(bottom = 6.dp), Ui.dye.solid)
            Say("Draw anything. It is your picture until you choose a photo.", Type.body, Modifier.padding(bottom = 14.dp), Ui.c.text2)
            MarkPad(drawn, dye) { drawn = it }
            Swatches(dye) { dye = it }
            Field(name, { name = it.take(40) }, "Your name", keyboard = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Next))
            Spacer(Modifier.height(14.dp))
            Field(handle, { own = true; handle = it.lowercase().filter { c -> c in 'a'..'z' || c in '0'..'9' || c == '_' }.take(24); if (taken) bad = null }, "Handle", start = { Say("@", color = Ui.c.text2) }, keyboard = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Ascii),
                bad = taken, note = if (taken) "That handle is taken. Try another." else "Friends can find you by it. 3 to 24 letters, digits or underscores.")
        }
    }
}

/** The sheet to draw on. A drawing is kept as few points: small enough to travel with every profile. */
@Composable
internal fun MarkPad(drawn: String, dye: Int, onDrawn: (String) -> Unit) {
    val c = Ui.c
    val color = Ui.dye.solid
    val tap = haptics()
    val now = remember { mutableStateListOf<Offset>() }
    val lines = remember(drawn) { Mark.lines("0|$drawn") }
    val change by rememberUpdatedState(onDrawn)
    val have by rememberUpdatedState(lines)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Box(Modifier.weight(1f, false).widthIn(max = 236.dp).aspectRatio(1f).clip(Shape.xl).background(c.surface).border(1.2.dp, c.line, Shape.xl).semantics { contentDescription = "Drawing area. Your picture is drawn for you if you leave it empty." }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown(); first.consume()
                    if (have.size >= 6) return@awaitEachGesture
                    now.clear(); now += first.position; tap.play(Tap.PICK)
                    do { val e = awaitPointerEvent(); e.changes.first().let { if (it.pressed) { now += it.position; it.consume() } } } while (e.changes.any { it.pressed })
                    val room = 190 - have.sumOf { it.size }
                    val all = now.map { (it.x / size.width * 100).toInt().coerceIn(2, 98) to (it.y / size.height * 100).toInt().coerceIn(2, 98) }
                    val keep = minOf(64, room)
                    if (keep >= 2) { val step = maxOf(1f, (all.size - 1f) / (keep - 1)); change((have + listOf((0 until minOf(keep, all.size)).map { all[(it * step).toInt().coerceAtMost(all.lastIndex)] })).joinToString(";") { l -> l.joinToString(" ") { "${it.first},${it.second}" } }) }
                    now.clear()
                }
            }) {
            Canvas(Modifier.fillMaxSize()) {
                val gap = 22.dp.toPx(); var x = gap / 2; while (x < size.width) { var y = gap / 2; while (y < size.height) { drawCircle(c.lineStrong, 1.dp.toPx(), Offset(x, y), 0.45f); y += gap }; x += gap }
                if (lines.isNotEmpty()) sign(lines, color, 9.dp.toPx())
                if (now.size > 1) { val p = Path().apply { moveTo(now[0].x, now[0].y); for (i in 1 until now.size) { val a = now[i - 1]; val b = now[i]; quadraticTo(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2) } }; drawPath(p, color, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            }
            if (lines.isEmpty() && now.isEmpty()) Say("Draw here", Type.label, Modifier.align(Alignment.Center), c.text2)
        }
        Column(Modifier.widthIn(min = 72.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(64.dp).clip(Shape.full).background(Ui.dye.tint), Alignment.Center) { Canvas(Modifier.fillMaxSize(0.82f)) { if (lines.isEmpty()) drawCircle(color, size.minDimension * 0.3f, style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))) else sign(lines, color, size.minDimension * 0.105f) } }
            if (lines.isNotEmpty()) Button("Clear", kind = Btn.TONAL, small = true) { change("") }
        }
    }
}

/** The eight colours. Each has a name, so nobody has to tell them apart by eye. */
@Composable
internal fun Swatches(at: Int, label: String = "Thread colour", onPick: (Int) -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
    val c = Ui.c
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        c.dyes.forEachIndexed { i, d ->
            Box(Modifier.weight(1f).height(48.dp).selectable(i == at, role = Role.RadioButton) { onPick(i) }.semantics { contentDescription = d.name }.drawBehind { drawCircle(d.solid, (if (i == at) 14 else 17).dp.toPx()); if (i == at) drawCircle(d.solid, 20.dp.toPx(), style = Stroke(2.5.dp.toPx())) })
        }
    }
    Say("$label: ${c.dyes[at].name}", Type.label, color = c.text2)
}

// ---- restore and link

@Composable
private fun RestoreStep(graph: Graph, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    var file by rememberSaveable { mutableStateOf<Uri?>(null) }
    var key by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) { file = it; bad = null } }
    val whole = graph.engine.account.tidy(key) != null
    Private()
    BackHandler(busy) { }
    StepFrame("Restore from a backup", if (busy) null else onBack, bottom = {
        if (file == null) Button("Choose the backup file", icon = R.drawable.ic_folder) { pick.launch(arrayOf("*/*")) }
        else Button("Restore", enabled = whole, busy = busy) {
            busy = true; bad = null
            scope.launch {
                try {
                    (context.contentResolver.openInputStream(file!!) ?: throw java.io.FileNotFoundException()).use { graph.engine.account.restore(it, key) }
                    onDone()
                } catch (x: CancellationException) { throw x } catch (x: Exception) { bad = explain(x) } finally { busy = false }
            }
        }
    }) {
        Say("You need two things: the encrypted file, and the recovery key you wrote down when you turned backups on. Your account moves to this phone, and other phones are signed out.", Type.body, Modifier.padding(bottom = 20.dp), Ui.c.text2)
        if (file != null) {
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_check_circle, tint = Ui.c.success); Say("Backup file chosen", Type.titleSmall, Modifier.weight(1f)); if (!busy) Button("Change", kind = Btn.TEXT, small = true) { pick.launch(arrayOf("*/*")) } }
            Field(key, { key = it; bad = null }, "Recovery key", hint = "XXXXX-XXXXX-XXXXX-XXXXX-XXXXX-XXXXX", single = false, bad = bad != null, note = bad ?: "Six groups of five letters and digits. Spaces and dashes do not matter.",
                keyboard = KeyboardOptions(KeyboardCapitalization.Characters, false, KeyboardType.Password))
        }
        if (busy) Say("Restoring. Large backups can take a few minutes; keep the app open.", Type.bodySmall, Modifier.padding(top = 16.dp), Ui.c.text2)
    }
}

@Composable
private fun LinkStep(graph: Graph, onBack: () -> Unit, onDone: () -> Unit) {
    var check by remember { mutableStateOf<String?>(null) }
    var bad by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf<Accounts.LinkCode?>(null) }
    LaunchedEffect(code) {
        val c = code ?: return@LaunchedEffect
        try { graph.engine.account.link(c) { check = it }; onDone() } catch (x: kotlinx.coroutines.TimeoutCancellationException) { bad = "Nobody confirmed on the other phone in time. Show a new code there." } catch (x: CancellationException) { throw x } catch (x: Exception) { bad = explain(x) }
        code = null; check = null
    }
    if (check != null) StepFrame("Do both phones show this?", null) {
        Say("If the other phone shows the same six digits, tap \u201cThey match\u201d there. If not, tap \u201cStop\u201d.", Type.body, color = Ui.c.text2)
        Say(check!!.chunked(3).joinToString(" "), Type.number, Modifier.fillMaxWidth().padding(vertical = 36.dp), align = TextAlign.Center)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Spinner(); Say("Then your chats are copied here.", color = Ui.c.text2) }
    } else Column(Modifier.fillMaxSize()) {
        TopBar("Link to my other phone", onBack)
        Say("On your other phone, open Settings, then Devices, then Link a device. Point this camera at the code.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Ui.c.text2)
        CodeScanner("To read the code on your other phone. The camera is used only while this screen is open.", Modifier.weight(1f).safeBottom(), active = code == null, note = bad) { t ->
            bad = null
            Accounts.LinkCode.parse(t, BuildConfig.SCHEME)?.let { code = it } ?: run { bad = "That is not a device code." }
        }
    }
}

// ---- permissions

/** State of what the app needs to deliver messages and calls. Read again whenever the person comes back from a system page. */
class Access(private val c: Context) {
    val notifications get() = Build.VERSION.SDK_INT < 33 && c.getSystemService(NotificationManager::class.java).areNotificationsEnabled() || Build.VERSION.SDK_INT >= 33 && has(NOTIFY)
    val battery get() = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
    val fullScreen get() = Build.VERSION.SDK_INT < 34 || c.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    fun has(p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("BatteryLife") // a messenger without a push company needs exactly this; the person is asked with the reason
    fun askBattery() = open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    fun askExact() { if (Build.VERSION.SDK_INT >= 31) open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${c.packageName}")), details()) }
    fun askFullScreen() { if (Build.VERSION.SDK_INT >= 34) open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${c.packageName}")), details()) }
    fun openNotifications() = open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName), details())
    fun openDetails() = open(details())
    private fun details() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))
    private fun open(vararg all: Intent) { for (i in all) if (runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return }
}

@Composable
fun rememberAccess(): Pair<Access, Int> {
    val c = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    return remember(c) { Access(c) } to version
}

@Composable
private fun ReadyStep(onDone: () -> Unit) {
    val (access, seen) = rememberAccess()
    var asked by rememberSaveable { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked = true; round++ }
    val here = LocalContext.current
    val exact = remember(seen, round) { app.relay.work.Timers.exact(here) }
    val state = remember(seen, round) { Triple(access.notifications, access.battery, access.fullScreen) }
    val done = listOf(state.first, state.third, state.second, exact)
    StepFrame("Let it reach you", null, 2, { Button("Start", onClick = onDone) }) {
        Say("Each is asked once, with its reason. You can change all of them later in Settings.", Type.body, Modifier.padding(bottom = 8.dp), Ui.c.text2)
        Say("NOW", Type.labelSmall.copy(letterSpacing = 0.5.sp), Modifier.padding(start = 36.dp, top = 8.dp), Ui.c.text2)
        Hung(done[0], 0) { PermissionRow(R.drawable.ic_notifications, "Notifications", "So messages and calls reach you. No message text on the lock screen unless you choose.", done[0], asked) { if (Build.VERSION.SDK_INT >= 33 && !asked) ask.launch(NOTIFY) else access.openNotifications() } }
        Hung(done[1]) { PermissionRow(R.drawable.ic_call, "Calls on the lock screen", "Shows an incoming call full screen, like a phone call.", done[1], false) { access.askFullScreen() } }
        Hung(done[2]) { PermissionRow(R.drawable.ic_bolt, "Reliable delivery", "Keeps the app's own line open, without Google, so Android does not pause it.", done[2], false) { access.askBattery() } }
        Hung(done[3]) { PermissionRow(R.drawable.ic_schedule, "Exact times", "Sends scheduled messages and reminders to the minute.", done[3], false) { access.askExact() } }
        Say("WHEN YOU FIRST NEED THEM", Type.labelSmall.copy(letterSpacing = 0.5.sp), Modifier.padding(start = 36.dp, top = 14.dp), Ui.c.text2)
        Hung(null) { LaterRow(R.drawable.ic_mic, "Microphone and camera", "For a voice message, a photo or a call.", "Later") }
        Hung(null) { LaterRow(R.drawable.ic_location_on, "Location", "Only when you choose to share where you are.", "Later") }
        Hung(null) { LaterRow(R.drawable.ic_bluetooth, "Nearby devices", "For a Bluetooth headset during calls.", "Later") }
        Hung(null, 2) { LaterRow(R.drawable.ic_group, "Contacts and photos", "You pick one at a time. The app never reads the whole list.", "Not needed") }
    }
}

/** A row on the thread of the page. Tied: allowed. Open: waits for you. Small: comes later. [end] 0 is the first and 2 the last. */
@Composable
private fun Hung(tied: Boolean?, end: Int = 1, content: @Composable () -> Unit) {
    val color = Ui.dye.solid; val bg = Ui.c.bg
    val grow by animateFloatAsState(if (tied == true) 1f else 0f, Motion.tie(Ui.still), label = "tied")
    Box(Modifier.fillMaxWidth().drawBehind {
        val x = 10.dp.toPx(); val y = size.height / 2
        drawLine(color, Offset(x, if (end == 0) y else 0f), Offset(x, if (end == 2) y else size.height), (if (tied == null) 2.4f else 4f).dp.toPx(), StrokeCap.Round, if (tied == null) future() else null)
        when (tied) { null -> knot(Offset(x, y), color, bg, 4.dp.toPx()); true -> knot(Offset(x, y), color, bg, (6 + 2 * grow).dp.toPx()); false -> knot(Offset(x, y), color, bg, 7.dp.toPx(), open = true) }
    }.padding(start = 36.dp)) { content() }
}

@Composable
internal fun PermissionRow(@DrawableRes icon: Int, title: String, note: String, allowed: Boolean, refused: Boolean, onAllow: () -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Glyph(icon, tint = Ui.c.text)
    Column(Modifier.weight(1f)) { Say(title, Type.titleSmall); Say(note, Type.bodySmall, color = Ui.c.text2) }
    if (allowed) Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_check, size = 20.dp, tint = Ui.c.success); Say("Allowed", Type.label, color = Ui.c.success) }
    else Button(if (refused) "Settings" else "Allow", kind = Btn.TONAL, small = true, onClick = onAllow)
}

@Composable
private fun LaterRow(@DrawableRes icon: Int, title: String, note: String, word: String) = Row(Modifier.fillMaxWidth().padding(vertical = 9.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Glyph(icon, tint = Ui.c.text2)
    Column(Modifier.weight(1f)) { Say(title, Type.titleSmall); Say(note, Type.bodySmall, color = Ui.c.text2) }
    Say(word, Type.label, color = Ui.c.text2)
}

@Composable
internal fun Well(@DrawableRes icon: Int, color: Color = Ui.c.text2) = Box(Modifier.size(36.dp).clip(Shape.full).background(Ui.c.surface2), Alignment.Center) { Glyph(icon, size = 20.dp, tint = color) }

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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.relay.BuildConfig
import app.relay.Graph
import app.relay.R
import app.relay.core.Accounts
import app.relay.core.Invite
import app.relay.core.ServerInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class Step { OPENING, SCAN, NAME, RESTORE, LINK, READY }

/** Three ways in, then the permissions. No phone number, no email, no company account. */
@Composable
fun Onboarding(graph: Graph, link: String?, onLinkTaken: () -> Unit) {
    val e = graph.engine
    val joined = e.me.value != null
    var step by rememberSaveable { mutableStateOf(if (joined) Step.READY else Step.OPENING) }
    var invite by remember { mutableStateOf<Invite?>(null) }
    LaunchedEffect(link) { if (link != null && !joined) { Invite.parse(link, BuildConfig.SCHEME)?.let { invite = it; step = Step.SCAN }; onLinkTaken() } }
    BackHandler(step != Step.OPENING && step != Step.READY) { step = if (step == Step.NAME) Step.SCAN else Step.OPENING }
    AnimatedContent(step, Modifier.fillMaxSize(), { fadeIn(Motion.medium()) togetherWith fadeOut(Motion.exit()) }, label = "step") { s ->
        when (s) {
            Step.OPENING -> Opening { step = it }
            Step.SCAN -> Join(graph, invite, { invite = it }, { step = Step.OPENING }) { step = Step.NAME }
            Step.NAME -> invite?.let { NameStep(graph, it, { step = Step.SCAN }) { step = Step.READY } } ?: LaunchedEffect(Unit) { step = Step.SCAN }
            Step.RESTORE -> RestoreStep(graph, { step = Step.OPENING }) { step = Step.READY }
            Step.LINK -> LinkStep(graph, { step = Step.OPENING }) { step = Step.READY }
            Step.READY -> ReadyStep { graph.scope.launch { e.save { it.copy(introDone = true) } } }
        }
    }
}

/** Everything to read and touch sits at the bottom, near the thumb; the rings take what is left above it. */
@Composable
private fun Opening(go: (Step) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    RingField(Modifier.fillMaxWidth().height(((maxHeight - 430.dp) / 0.62f).coerceAtLeast(260.dp))) // gone at 62 % of its height, where the words begin
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), Alignment.TopCenter) {
        Column(Modifier.verticalScroll(rememberScrollState()).widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 24.dp).heightIn(min = maxHeight)) {
            Spacer(Modifier.height(140.dp))
            Spacer(Modifier.weight(1f))
            Glyph(R.drawable.mark, size = 44.dp, tint = Ui.c.primary)
            Say(stringResource(R.string.app_name), Type.display, Modifier.padding(top = 12.dp).semantics { heading() })
            Say("Messages that arrive only where they are meant to. A private circle on a server you trust.", Type.body, Modifier.padding(top = 8.dp, bottom = 24.dp), Ui.c.text2)
            Button("Join with an invitation") { go(Step.SCAN) }
            Spacer(Modifier.height(10.dp))
            Way("Restore from a backup", "Your encrypted backup file and its recovery key") { go(Step.RESTORE) }
            Spacer(Modifier.height(10.dp))
            Way("Link as a second device", "Scan a code shown on your phone or tablet") { go(Step.LINK) }
            Say("No phone number, email or Google account.", Type.caption, Modifier.fillMaxWidth().padding(vertical = 16.dp), Ui.c.text3, align = TextAlign.Center)
        }
    }
}

@Composable
private fun Way(title: String, note: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface).border(1.dp, Ui.c.line, Shape.l).clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) { Say(title, Type.titleSmall); Say(note, Type.bodySmall, color = Ui.c.text2) }
    Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text2)
}

/** Two people, two sources, rings that meet. They fade before they reach the words. */
@Composable
private fun RingField(modifier: Modifier) {
    val still = Ui.still
    val c = Ui.c.ring
    val bg = Ui.c.bg
    val p by rememberInfiniteTransition(label = "field").animateFloat(0f, 1f, infiniteRepeatable(tween(12_800, easing = LinearEasing), RepeatMode.Restart), label = "p")
    Canvas(modifier) {
        val sources = listOf(Triple(Offset(size.width * 0.27f, size.height * 0.40f), 5.dp.toPx(), 1f), Triple(Offset(size.width * 0.73f, size.height * 0.46f), 3.dp.toPx(), 0.7f))
        for ((at, dot, strength) in sources) {
            for (i in 0 until 8) {
                val x = ((if (still) 0f else p * 2) + i / 8f) % 1f
                drawCircle(c, 14.dp.toPx() + size.width * 0.62f * x, at, 0.55f * (1 - x) * strength, Stroke(1.3.dp.toPx()))
            }
            drawCircle(c, dot, at, strength)
        }
        drawRect(Brush.verticalGradient(0.30f to Color.Transparent, 0.62f to bg, startY = 0f, endY = size.height))
    }
}

/** The frame of every step after the first: back, title, content, and one button that stays in reach. */
@Composable
internal fun StepFrame(title: String, onBack: (() -> Unit)?, bottom: @Composable ColumnScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
    TopBar("", onBack)
    Column(Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
        Say(title, Type.headline, Modifier.padding(bottom = 12.dp).semantics { heading() })
        content()
        Spacer(Modifier.height(16.dp))
    }
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 24.dp).safeBottom().padding(bottom = 12.dp), content = bottom)
}

// ---- join

private sealed interface Look { data object Asking : Look; class Found(val info: ServerInfo) : Look; class Failed(val why: Throwable) : Look }

@Composable
private fun Join(graph: Graph, invite: Invite?, onInvite: (Invite?) -> Unit, onBack: () -> Unit, onContinue: () -> Unit) {
    var paste by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    var bad by remember { mutableStateOf<String?>(null) }
    var look by remember(invite) { mutableStateOf<Look>(Look.Asking) }
    var again by remember { mutableIntStateOf(0) }
    fun take(text: String): Boolean {
        val i = Invite.parse(text, BuildConfig.SCHEME)
        if (i == null) { bad = "That is not an invitation. Ask for a new link or code."; return false }
        bad = null
        onInvite(i)
        return true
    }
    LaunchedEffect(invite, again) {
        if (invite == null) return@LaunchedEffect
        look = Look.Asking
        look = try { Look.Found(graph.engine.account.look(invite.server)) } catch (x: CancellationException) { throw x } catch (x: Exception) { Look.Failed(x) }
    }
    if (paste) StepFrame("Paste the invitation", { paste = false; bad = null }, { Button("Continue", enabled = typed.isNotBlank()) { if (take(typed)) paste = false } }) {
        Say("The link somebody sent you. It starts with ${BuildConfig.SCHEME}:// or https://", Type.body, Modifier.padding(bottom = 16.dp), Ui.c.text2)
        Field(typed, { typed = it; bad = null }, "Invitation link", note = bad, bad = bad != null, single = false, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
    } else Column(Modifier.fillMaxSize()) {
        TopBar("Join with an invitation", onBack)
        CodeScanner("To read the invitation code. The camera is used only while this screen is open.", Modifier.weight(1f), active = invite == null, note = bad) { take(it) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).safeBottom(), Arrangement.Center) { Button("Paste the link", kind = Btn.TEXT) { paste = true } }
    }
    if (invite != null) Sheet({ onInvite(null) }) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Row(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Arrival(look) { Glyph(R.drawable.mark, size = 36.dp, tint = Ui.c.primary) }
                Say("Invitation found", Type.title)
            }
            if (invite.who.isNotEmpty()) Fact("From", invite.who)
            Fact("Server", invite.server.name.ifEmpty { invite.server.host } + if (invite.server.name.isNotEmpty()) "\n${invite.server.host}" else "")
            when (val l = look) {
                Look.Asking -> Row(Modifier.padding(vertical = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Spinner(); Say("Asking the server…", color = Ui.c.text2) }
                is Look.Found -> {
                    Fact("Identity", "The server proved it is the one named in this invitation.", Ui.c.success, R.drawable.ic_check)
                    Spacer(Modifier.height(16.dp))
                    Button("Continue", onClick = onContinue)
                    Button("Scan a different code", kind = Btn.TEXT, modifier = Modifier.align(Alignment.CenterHorizontally)) { onInvite(null) }
                }
                is Look.Failed -> {
                    val stranger = l.why is javax.net.ssl.SSLException
                    Fact("Identity", explain(l.why), Ui.c.danger, R.drawable.ic_error)
                    Spacer(Modifier.height(16.dp))
                    if (!stranger) Button("Try again") { again++ }
                    Button("Scan a different code", kind = if (stranger) Btn.PRIMARY else Btn.TEXT, modifier = Modifier.align(Alignment.CenterHorizontally)) { onInvite(null) }
                }
            }
        }
    }
}

@Composable
internal fun Fact(name: String, value: String, color: Color = Ui.c.text, @DrawableRes icon: Int? = null) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { }) {
    Say(name, Type.bodySmall, Modifier.widthIn(min = 84.dp), Ui.c.text3)
    if (icon != null) Glyph(icon, Modifier.padding(end = 8.dp), 20.dp, color)
    Say(value, Type.bodySmall, Modifier.weight(1f), color)
}

private val HANDLE = Regex("[a-z][a-z0-9_]{2,23}")

@Composable
private fun NameStep(graph: Graph, invite: Invite, onBack: () -> Unit, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var handle by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf<Throwable?>(null) }
    val scope = rememberCoroutineScope()
    val taken = (bad as? app.relay.core.Refused)?.code == "handle_taken"
    val fine = HANDLE.matches(handle)
    StepFrame("How should your circle see you?", onBack, {
        if (bad != null && !taken) Say(explain(bad!!), Type.bodySmall, Modifier.padding(bottom = 10.dp), Ui.c.danger)
        Button("Continue", enabled = name.isNotBlank() && fine, busy = busy) {
            busy = true; bad = null
            scope.launch { try { graph.engine.account.join(invite, handle, name); onDone() } catch (x: CancellationException) { throw x } catch (x: Exception) { bad = x } finally { busy = false } }
        }
    }) {
        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), Alignment.Center) { Avatar(handle.ifEmpty { "you" }, name, null, 96.dp) }
        Field(name, { name = it.take(60) }, "Your name", keyboard = KeyboardOptions(KeyboardCapitalization.Words))
        Spacer(Modifier.height(16.dp))
        Field(handle, { handle = it.lowercase().filter { c -> c in 'a'..'z' || c in '0'..'9' || c == '_' }.take(24); if (taken) bad = null }, "Handle", start = { Say("@", color = Ui.c.text3) }, keyboard = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Ascii),
            bad = taken, note = if (taken) "Taken on this server. Try another." else "3 to 24 letters, digits or underscores, starting with a letter. Only people you give it to can find you.")
        Say("Your circle sees this. The server cannot read your messages.", Type.bodySmall, Modifier.padding(top = 20.dp), Ui.c.text2)
    }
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
    StepFrame("Restore from a backup", if (busy) null else onBack, {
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
        TopBar("Link as a second device", onBack)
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
    val state = remember(seen, round) { Triple(access.notifications, access.battery, access.fullScreen) }
    StepFrame("Ready to receive", null, { Button("Continue", onClick = onDone) }) {
        Say("Each permission is asked once, with its reason. Change any of them later in Settings.", Type.body, Modifier.padding(bottom = 12.dp), Ui.c.text2)
        PermissionRow(R.drawable.ic_notifications, "Notifications", "So messages and calls reach you. No message text on the lock screen unless you choose.", state.first, asked) {
            if (Build.VERSION.SDK_INT >= 33 && !asked) ask.launch(NOTIFY) else access.openNotifications()
        }
        PermissionRow(R.drawable.ic_battery_full, "Reliable delivery", "Lets the app keep its own link to your server, without Google, so Android does not pause it.", state.second, false) { access.askBattery() }
        PermissionRow(R.drawable.ic_call, "Calls on the lock screen", "Shows an incoming call full screen, like a phone call.", state.third, false) { access.askFullScreen() }
        Section("Asked later, when you need them", Modifier.padding(start = 0.dp))
        LaterRow(R.drawable.ic_mic, "Microphone and camera", "The first time you record a voice note, take a photo or start a call.", "Later")
        LaterRow(R.drawable.ic_bluetooth, "Nearby devices", "To use a Bluetooth headset during calls.", "Later")
        LaterRow(R.drawable.ic_location_on, "Location", "Only when you choose to share where you are.", "Later")
        LaterRow(R.drawable.ic_group, "Contacts", "Never asked. People join your circle by invitation.", "Never")
    }
}

@Composable
internal fun PermissionRow(@DrawableRes icon: Int, title: String, note: String, allowed: Boolean, refused: Boolean, onAllow: () -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Well(icon)
    Column(Modifier.weight(1f)) { Say(title, Type.titleSmall); Say(note, Type.bodySmall, color = Ui.c.text2) }
    if (allowed) Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_check, size = 20.dp, tint = Ui.c.success); Say("Allowed", Type.label, color = Ui.c.success) }
    else Button(if (refused) "Open settings" else "Allow", kind = if (refused) Btn.TEXT else Btn.TONAL, small = true, onClick = onAllow)
}

@Composable
private fun LaterRow(@DrawableRes icon: Int, title: String, note: String, word: String) = Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Well(icon)
    Column(Modifier.weight(1f)) { Say(title, Type.titleSmall); Say(note, Type.bodySmall, color = Ui.c.text2) }
    Say(word, Type.label, color = Ui.c.text3)
}

@Composable
internal fun Well(@DrawableRes icon: Int, color: Color = Ui.c.text2) = Box(Modifier.size(36.dp).clip(Shape.full).background(Ui.c.surface2), Alignment.Center) { Glyph(icon, size = 20.dp, tint = color) }

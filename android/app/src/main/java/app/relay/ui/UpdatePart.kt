package app.relay.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.core.Settings
import app.relay.R
import app.relay.work.NewVersion
import app.relay.work.Updates
import app.relay.work.Updates.State
import app.relay.work.Updates.Why

/** Title and explanation of where the newest version stands. */
internal fun updateWords(s: State, now: String): Pair<String, String> = when (s) {
    State.Unknown -> "Version $now" to "Not looked for a newer one yet."
    State.Looking -> "Version $now" to "Looking for a newer one …"
    State.Newest -> "You have the newest version" to "Version $now."
    is State.Found -> "Version ${s.v.version} is there" to "You have $now."
    is State.Coming -> "Version ${s.v.version} is on its way" to "${(s.share * 100).toInt()} of 100. It goes on where it stopped if the network breaks off."
    is State.Ready -> "Version ${s.v.version} is ready" to "Installing takes a few seconds. The app closes for that; your chats and settings stay."
    is State.Going -> "Version ${s.v.version} is being installed" to "The app closes in a moment. Open it again afterwards."
    is State.Failed -> when (s.why) {
        Why.NETWORK -> "No connection to the releases" to "Try it again when you are online."
        Why.DAMAGED -> "The file did not arrive whole" to "It was thrown away. Nothing on your phone has changed."
        Why.SPACE -> "Not enough free space" to "Make some room on this phone and try again."
        Why.REFUSED -> "Not installed" to "You keep version $now, and everything stays as it is."
        Why.ANDROID -> "Android did not install it" to "You keep version $now. You can also take the file from the website and install it over the app."
    }
}
internal val State.version: NewVersion? get() = when (this) { is State.Found -> v; is State.Coming -> v; is State.Ready -> v; is State.Going -> v; is State.Failed -> v; else -> null }

/** In the settings: the app renews itself, and what of that it does without asking. */
@Composable
internal fun UpdatePart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current; val u = a.graph.updates
    val at by u.state.collectAsStateWithLifecycle()
    var may by remember { mutableStateOf(u.allowed()) }; var ask by remember { mutableStateOf(false) }
    val now = remember { c.packageManager.getPackageInfo(c.packageName, 0).versionName.orEmpty() }
    val leave = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { may = u.allowed(); if (may && u.state.value is State.Ready) a.run { graph.updates.install() } }
    LaunchedEffect(Unit) { if (s.updateCheck && at !is State.Coming && at !is State.Going) u.look() }
    fun go() = if (!u.allowed()) ask = true else a.run { graph.updates.install() }
    val (title, note) = updateWords(at, now); val v = at.version
    Card {
        Seam(when (val x = at) { is State.Coming -> x.share; is State.Ready, is State.Going, State.Newest -> 1f; else -> 0f }, title)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), Arrangement.spacedBy(10.dp)) {
            Say(title, Type.title); Say(note, Type.body, color = Ui.c.text2)
            if (v != null && v.news.isNotEmpty()) v.news.forEach { Say("·  $it", Type.bodySmall) }
            when (val x = at) {
                is State.Found -> Button("Get it (${size(c, x.v.size)})", Modifier.fillMaxWidth(), icon = R.drawable.ic_download) { a.run { graph.updates.load() } }
                is State.Ready -> Button("Install", Modifier.fillMaxWidth()) { go() }
                is State.Failed -> Button("Try again", Modifier.fillMaxWidth(), Btn.TONAL) { a.run { graph.updates.run { if (x.v == null) look() else if (x.why == Why.REFUSED || x.why == Why.ANDROID) { ended(x.why); look() } else load() } } }
                State.Newest, State.Unknown -> Button("Look now", Modifier.fillMaxWidth(), Btn.TONAL) { a.run { graph.updates.look() } }
                else -> Unit
            }
        }
    }
    Section("By itself")
    Card {
        Toggle("Look for new versions", "Every few hours. The app reads one public file at GitHub, where its releases lie. GitHub sees the internet address of your phone, as with every page, and nothing about you.", s.updateCheck, icon = R.drawable.ic_sync) { on -> set { it.copy(updateCheck = on) } }
        if (s.updateCheck) {
            Line(); Toggle("Download them", if (s.updateMobile) "Over any network" else "Over Wi-Fi", s.updateLoad, icon = R.drawable.ic_download) { on -> set { it.copy(updateLoad = on) } }
            if (s.updateLoad) { Line(); Toggle("Also over mobile data", null, s.updateMobile) { on -> set { it.copy(updateMobile = on) } } }
            Line(); Toggle("Install them", "While you do not use the app, never during a call or shortly before a wake-up. " + if (android.os.Build.VERSION.SDK_INT >= 31) "The first time Android asks you, later it does not." else "Your version of Android asks you each time.", s.updateInstall, icon = R.drawable.ic_check_circle) { on -> set { it.copy(updateInstall = on) } }
            if (s.updateInstall && !may) { Line(); Item("Android has to allow it once", "So that this app may install its own new versions", R.drawable.ic_error) { ask = true } }
        }
    }
    Section("What stays")
    Card {
        Item("An update keeps everything", "Chats, pictures, settings and what you have allowed. Android takes only a version that is signed like this one.", R.drawable.ic_shield_person); Line()
        Item("Removing the app deletes your chats", "Before you remove it, make a copy. After installing it again, the copy brings them back.", R.drawable.ic_backup) { nav.go(Page.Backup) }
    }
    if (ask) Ask("Allow it once", "Android opens its page for this app now. Switch on the only switch there and come back.", "Open the page", danger = false, onNo = { ask = false }) { ask = false; runCatching { leave.launch(Updates.allow(c)) }.onFailure { a.say("This phone has no such page. Take the file from the website instead.") } }
}

/** Two pieces of cloth, the version one has and the new one: the thread sews them together as the new one comes. */
@Composable
private fun Seam(share: Float, said: String) {
    val still = Ui.still; val k by animateFloatAsState(share, if (still) tween(0) else tween(700, easing = Film.glide), label = "seam"); val old = Ui.c.dyes[4]; val new = Ui.c.dyes[1]; val thread = Ui.c.text
    Canvas(Modifier.fillMaxWidth().height(116.dp).semantics { contentDescription = said }) {
        val gap = 34.dp.toPx() * (1f - k); val m = size.width / 2; val top = 20.dp.toPx(); val h = size.height - 2 * top; val w = m - 28.dp.toPx(); val r = CornerRadius(12.dp.toPx())
        drawRoundRect(old.cloth, Offset(m - gap / 2 - w, top), Size(w, h), r); drawRoundRect(new.cloth, Offset(m + gap / 2, top), Size(w, h), r)
        val n = 7; val reach = 9.dp.toPx() + gap / 2
        for (i in 0 until n) {
            val part = (k * n - i).coerceIn(0f, 1f); if (part <= 0f) continue
            val y = top + h * (i + 0.7f) / (n + 0.4f); val a = Offset(m - reach, y + 4.dp.toPx()); val b = Offset(m + reach, y - 4.dp.toPx())
            drawLine(thread, a, a + (b - a) * part, 2.4.dp.toPx(), StrokeCap.Round)
        }
    }
}

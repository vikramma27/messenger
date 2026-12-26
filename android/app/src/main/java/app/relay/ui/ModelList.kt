package app.relay.ui

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.ai.Catalogue
import app.relay.ai.Mind
import app.relay.ai.Model
import app.relay.ai.Nano
import app.relay.ai.Own
import app.relay.core.Settings
import kotlinx.coroutines.CancellationException

/** Every language model this phone can use: its own first, then those on Hugging Face that fit it. */
@Composable
fun ModelList(s: Settings) {
    val a = LocalActs.current
    val c = LocalContext.current
    val brain = a.graph.assistant
    val mind by brain.mind.collectAsStateWithLifecycle()
    val failed by brain.failed.collectAsStateWithLifecycle()
    val nanos by brain.nanos.collectAsStateWithLifecycle()
    var all by remember { mutableStateOf(brain.catalogue.known()) }
    var state by remember { mutableStateOf(Look.BUSY) }
    var round by remember { mutableIntStateOf(0) }
    var load by remember { mutableStateOf<Model?>(null) }
    var drop by remember { mutableStateOf<Model?>(null) }
    var more by remember { mutableStateOf(false) }
    LaunchedEffect(round) {
        state = Look.BUSY
        state = try { all = brain.catalogue.look(round > 0); Look.DONE } catch (x: CancellationException) { throw x } catch (_: Exception) { Look.OFFLINE }
    }
    // Android's own model may have changed while the person was in Google Play or in the settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (nanos?.none { it.status == Own.Status.Ready } == true) a.run { brain.lookAgain() } }

    val busy = mind as? Mind.Loading
    val name = (mind as? Mind.Ready)?.name
    failed?.let { Say(problem(it), Type.bodySmall, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(Shape.m).background(Ui.c.surface2).padding(14.dp), Ui.c.danger) }

    nanos?.takeIf { it.isNotEmpty() }?.let { own ->
        val some = own.filter { it.status !is Own.Status.No }
        Section("This phone's own model")
        if (some.isEmpty()) {
            val here = remember { runCatching { c.packageManager.getPackageInfo("com.google.android.aicore", 0) }.isSuccess }
            Card { Item("Gemini Nano", reason(here, own.map { (it.status as Own.Status.No).code }.firstOrNull { it != 0 } ?: 0), R.drawable.ic_phone, end = { Button("Look again", kind = Btn.TONAL, small = true) { a.run { brain.lookAgain() } } }) }
        }
        else Card { some.forEachIndexed { i, n -> if (i > 0) Line(); NanoRow(n, n.name == name, s.aiEngine == n.id, busy) } }
    }

    Section("Models for this phone, from Hugging Face")
    Say("They are downloaded once and then work without the internet. The site sees your internet address and which model you take, nothing else.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2)
    val best = remember(all) { Catalogue.best(all, brain.memory) }
    val here = remember(mind, all) { (brain.models.here() + all.filter { brain.models.has(it) }).distinctBy { it.id } }
    // Half downloaded and stopped: shown with a way to remove what is there.
    val begun = remember(mind, all) { (all + brain.models.begun()).distinctBy { it.id }.filter { m -> here.none { it.id == m.id } && busy?.id != m.id && brain.models.started(m) > 0 } }
    val (fits, big) = all.filter { m -> here.none { it.id == m.id } && begun.none { it.id == m.id } }.partition { it.memory <= brain.memory }
    if (here.size + begun.size + fits.size > 0) Card {
    here.forEachIndexed { i, it -> if (i > 0) Line(); ModelRow(it, it.name == name, true, it.id == best?.id, true, busy, { drop = it }) { a.run { brain.choose(it.id) } } }
    begun.forEachIndexed { i, m -> if (i + here.size > 0) Line(); ModelRow(m, false, false, m.id == best?.id, m.memory <= brain.memory, busy, { drop = m }, begun = true) { load = m } }
    fits.sortedByDescending { it.id == best?.id }.forEachIndexed { i, m -> if (i + here.size + begun.size > 0) Line(); ModelRow(m, false, false, m.id == best?.id, true, busy, {}) { load = m } }
    }
    when (state) {
        Look.BUSY -> Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Spinner(); Say("Looking for more on Hugging Face", Type.bodySmall, color = Ui.c.text2) }
        Look.OFFLINE -> Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Say("Hugging Face could not be reached, so there may be more models than these.", Type.bodySmall, Modifier.weight(1f), Ui.c.text2); Button("Try again", kind = Btn.TONAL, small = true) { round++ } }
        Look.DONE -> Unit
    }
    if (big.isNotEmpty()) {
        Chip(if (more) "Hide the larger ones" else "${big.size} more need a phone with more memory", more, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { more = !more }
        if (more) Card { big.forEachIndexed { i, it -> if (i > 0) Line(); ModelRow(it, false, false, false, false, busy, {}) { } } }
    }

    load?.let { m ->
        val wifi = remember { c.getSystemService(ConnectivityManager::class.java).let { n -> n.getNetworkCapabilities(n.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true } }
        Ask("Download ${size(c, m.size)}?", if (wifi) "You are on Wi-Fi. It goes on when you leave the app, and only over Wi-Fi." else "You are not on Wi-Fi. This would use ${size(c, m.size)} of your mobile data.", if (wifi) "Download" else "Use mobile data", danger = false, no = "Not now", onNo = { load = null },
            extra = if (wifi) null else ({ Button("Wait for Wi-Fi", kind = Btn.TONAL, small = true) { load = null; brain.fetch(m) } })) { load = null; brain.fetch(m, !wifi) }
    }
    drop?.let { m -> Ask("Remove ${m.name}?", "It frees ${size(c, if (brain.models.has(m)) m.size else brain.models.started(m))}. You can download it again later.", "Remove", onNo = { drop = null }) { drop = null; a.run { brain.drop(m) } } }
}

private enum class Look { BUSY, DONE, OFFLINE }

@Composable
private fun NanoRow(n: Nano, used: Boolean, chosen: Boolean, busy: Mind.Loading?) {
    val a = LocalActs.current
    val brain = a.graph.assistant
    val ready = n.status == Own.Status.Ready
    val note = when { used -> "In use. Built into this phone, takes no extra space."; ready -> "Ready. Built into this phone, takes no extra space."; else -> "Android can fetch it. All apps share it." }
    Row2(n.name, note, R.drawable.ic_phone, used, ready, chosen, busy?.takeIf { it.id == n.id }, busy == null, null) { if (ready) a.run { brain.choose(n.id) } else brain.fetch(n.id) }
}

@Composable
private fun ModelRow(m: Model, used: Boolean, here: Boolean, best: Boolean, fits: Boolean, busy: Mind.Loading?, onDrop: () -> Unit, begun: Boolean = false, onClick: () -> Unit) {
    val c = LocalContext.current
    val part = listOfNotNull(size(c, m.size), "needs ${m.memory} GB of memory".takeIf { !fits }, licence(m.licence)).joinToString(" · ")
    Row2(m.name, (if (begun) "Stopped part way. Get it to go on where it stopped. " else if (best) "Best for this phone. " else "") + m.about + "\n" + part, R.drawable.ic_assist, used, here, used, busy?.takeIf { it.id == m.id }, busy == null && fits, onDrop.takeIf { here || begun }, onClick)
}

/** One model: get it, watch it come, use it, remove it. */
@Composable
private fun Row2(title: String, note: String, @DrawableRes icon: Int, used: Boolean, here: Boolean, chosen: Boolean, busy: Mind.Loading?, free: Boolean, onDrop: (() -> Unit)?, onClick: () -> Unit) {
    val a = LocalActs.current
    val now = when { busy == null -> note; busy.waits -> "${(busy.share * 100).toInt()} % is here. The rest follows by itself when the right connection is there."; else -> "Downloading, ${(busy.share * 100).toInt()} %. You can leave the app." }
    Item(title, now, icon, enabled = free || here || busy != null || onDrop != null, end = {
        when {
            busy != null -> { ProgressRing(busy.share, 28.dp); IconBtn(R.drawable.ic_close, "Stop the download") { a.graph.assistant.stopFetching() } }
            here -> { if (used || chosen) Glyph(R.drawable.ic_check, tint = Ui.c.ink, label = "In use") else Button("Use", kind = Btn.TONAL, small = true, onClick = onClick); if (onDrop != null) IconBtn(R.drawable.ic_delete, "Remove $title", onClick = onDrop) }
            else -> { if (free) Button("Get it", kind = Btn.TONAL, small = true, onClick = onClick); if (onDrop != null) IconBtn(R.drawable.ic_delete, "Remove $title", onClick = onDrop) }
        }
    })
}

private fun licence(id: String) = when (id) { "" -> null; "apache-2.0" -> "Apache 2.0"; "mit" -> "MIT"; "gemma" -> "Gemma terms"; else -> id }

/** Why Android does not offer its own model, as far as it says. */
private fun reason(installed: Boolean, code: Int) = when {
    !installed -> "This phone's Android has no built-in model (the part called AICore is missing)."
    code == 606 -> "Android is still getting it ready. After a new phone was set up, or after an update, that can take some hours. Look again later."
    code == 604 || code == -101 -> "Android's AICore is too old. Update it in Google Play, and Android itself in the phone's settings."
    code == 0 -> "Android says that this phone does not offer it to apps now. An update of AICore in Google Play can change that."
    else -> "Android could not say whether it is there (number $code). Look again later."
}

internal fun problem(x: Exception) = when (x.message) {
    "no_space" -> "There is not enough free space on this phone."
    "damaged" -> "The download arrived damaged and was removed. Try again."
    "gone" -> "This model is no longer offered. Choose another one."
    else -> "The download stopped. Try again: it goes on where it stopped."
}

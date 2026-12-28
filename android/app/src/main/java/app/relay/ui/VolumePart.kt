package app.relay.ui

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.provider.Settings.ACTION_SOUND_SETTINGS
import android.provider.Settings.Panel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Settings
import app.relay.graph
import app.relay.work.Heard
import app.relay.work.Notifier
import app.relay.work.Tone
import kotlinx.coroutines.Job
import kotlin.math.roundToInt

private val Heard.title get() = when (this) { Heard.MESSAGES -> "Messages"; Heard.RING -> "Ringing"; Heard.VOICES -> "Voices in a call"; Heard.EFFECTS -> "Sound effects" }
private val Heard.sign get() = when (this) { Heard.MESSAGES -> R.drawable.ic_notifications; Heard.RING -> R.drawable.ic_call; Heard.VOICES -> R.drawable.ic_volume_up; Heard.EFFECTS -> R.drawable.ic_casino }
private fun Heard.about(silent: Boolean) = when (this) {
    Heard.MESSAGES -> if (silent) "Notifications show without a sound." else "New messages, missed calls, reminders and your turn in a game."
    Heard.RING -> if (silent) "Calls still shake the phone and fill the screen." else "When somebody calls you."
    Heard.VOICES -> if (silent) "You do not hear the others at all." else "How loud you hear the others."
    Heard.EFFECTS -> if (silent) "Chats and games make no sound." else "The small sounds in chats, in games and in the app."
}

/** Goes up whenever the phone changes one of its own volumes, its silent mode or Do not disturb, and when the person comes back from its settings. */
@Composable
internal fun rememberPhone(): Int {
    val c = LocalContext.current
    var n by remember { mutableIntStateOf(0) }
    DisposableEffect(c) {
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { n++ } }
        val what = IntentFilter().apply { listOf(AudioManager.RINGER_MODE_CHANGED_ACTION, "android.media.VOLUME_CHANGED_ACTION", NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED).forEach(::addAction) }
        // Only Android itself sends these.
        if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(r, what, Context.RECEIVER_NOT_EXPORTED) else c.registerReceiver(r, what)
        onDispose { runCatching { c.unregisterReceiver(r) } }
    }
    val (_, seen) = rememberAccess()
    return remember(seen, n) { ++TICK }
}
private var TICK = 0

/** While this page is open the keys at the side of the phone change the volume it is about, and not the one of music. */
@Composable
internal fun SideKeys(kind: Heard) {
    val host = LocalHost.current ?: return
    DisposableEffect(host, kind) { host.volumeControlStream = kind.stream; onDispose { host.volumeControlStream = AudioManager.USE_DEFAULT_STREAM_TYPE } }
}

/** Why the phone lets nothing of this be heard, in words of its own; nothing when it does. */
@Composable
internal fun Hushed(kind: Heard, modifier: Modifier = Modifier, phone: Int = rememberPhone()) {
    val c = LocalContext.current
    val why = remember(phone, kind) { kind.hushed(c) } ?: return
    Row(modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_volume_off, size = 20.dp, tint = Ui.c.warn)
        Say(why, Type.bodySmall, Modifier.weight(1f))
    }
}

/** Four threads, one for each kind of sound: how much of the phone's own volume this app takes. */
@Composable
internal fun VolumePart(s: Settings) {
    val a = LocalActs.current; val c = LocalContext.current
    val listen = rememberListen(); val phone = rememberPhone()
    var last by rememberSaveable { mutableStateOf(Heard.MESSAGES) }
    val jobs = remember { HashMap<Heard, Job>() }
    SideKeys(last)
    Say("Each is a part of your phone's own volume: at 100 it is as loud as the phone allows, at 0 it is silent. Vibration stays as it is.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    for (kind in Heard.entries) {
        val saved = kind.of(s)
        var now by remember(saved) { mutableFloatStateOf(saved.toFloat()) }
        val at = now.roundToInt()
        fun sample() {
            if (kind == Heard.VOICES && c.graph.calls.busy.value) return // they are heard right now
            listen.sample(kind)
        }
        fun done() {
            last = kind; jobs.remove(kind)?.cancel()
            val to = now.roundToInt()
            if (to == saved) return sample()
            jobs[kind] = a.run {
                val no = if (kind == Heard.MESSAGES) graph.notifier.loud(engine, to) else { engine.save { when (kind) { Heard.RING -> it.copy(ringLoud = to); Heard.VOICES -> it.copy(voiceLoud = to); else -> it.copy(effectLoud = to) } }; null }
                if (no == null) sample() else { now = saved.toFloat(); say(no) }
            }
        }
        Card { Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Glyph(if (at == 0) R.drawable.ic_volume_off else kind.sign, tint = Ui.c.text2)
                Say(kind.title, Type.titleSmall, Modifier.weight(1f))
                Say(if (at == 0) "Silent" else "$at", Type.titleSmall)
            }
            Strung(now, { last = kind; now = it }, kind.title, Modifier.padding(vertical = 2.dp), 0f..100f, 19, { if (it < 0.5f) "Silent" else "${it.roundToInt()} of 100" }, onDone = { done() }) // a reference to done would be taken for the one of the first picture: such references count as equal whatever they hold
            Say(kind.about(at == 0), Type.bodySmall, color = Ui.c.text2)
            if (kind == Heard.MESSAGES && s.messageTone == Tone.SILENT && s.groupTone == Tone.SILENT) Say("Under Sounds, Silent is chosen for messages and groups.", Type.bodySmall, Modifier.padding(top = 6.dp))
            if (kind == Heard.RING && s.ringTone == Tone.SILENT) Say("Under Sounds, Silent is chosen for calls.", Type.bodySmall, Modifier.padding(top = 6.dp))
            Hushed(kind, Modifier.padding(top = 8.dp), phone)
            if (kind == Heard.VOICES && Build.VERSION.SDK_INT < 28) Say("The example comes out of the part you hold to your ear.", Type.bodySmall, Modifier.padding(top = 6.dp), Ui.c.text2)
        } }
    }
    Card { Item("Your phone's own volumes", "Android keeps one for notifications, for ringing, for calls and for media. The keys at the side often change only the last one.", R.drawable.ic_settings, end = { Glyph(R.drawable.ic_open_in_new, size = 18.dp, tint = Ui.c.text3) }) {
        val go = { x: String -> runCatching { c.startActivity(Intent(x)) }.isSuccess }
        if (Build.VERSION.SDK_INT < 29 || !go(Panel.ACTION_VOLUME)) go(ACTION_SOUND_SETTINGS)
    } }
}

/** The way to the volume, with what was changed there. */
internal fun volumeLine(s: Settings): String = Heard.entries.filter { it.of(s) < 100 }.let { all ->
    if (all.isEmpty()) "Messages, ringing, calls and effects" else all.joinToString(", ") { "${it.title} ${it.of(s).let { n -> if (n == 0) "silent" else "$n" }}" }
}

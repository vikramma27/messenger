package app.relay.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.text.Collator

/** Something that is to go to another app. [out] hears true right before the person leaves with it, and false if they stay after all. */
class Passing(val what: Intent, val title: String, val out: (Boolean) -> Unit = {})

/** Asks in our own sheet which app is to have [i]; Android's window stays shut. */
fun Context.pass(i: Intent, title: String = "Share with", out: (Boolean) -> Unit = {}) { graph.passing.value = Passing(i, title, out) }

/** An app, or one of several doors of the same app, that takes what is passed on. */
internal class Taker(val door: ComponentName, val title: String, /** The app, where the door has a name of its own. */ val app: String, val icon: ImageBitmap?)

internal object Takers {
    private const val REMEMBERED = 6
    private fun prefs(c: Context) = c.getSharedPreferences("passing", Context.MODE_PRIVATE)
    private fun last(c: Context) = prefs(c).getString("last", null).orEmpty().split('\n').filter { it.isNotEmpty() }

    /** Who takes it: the ones used last come first, the others by name. This app itself is left out, and doors that would not open for it. */
    fun of(c: Context, i: Intent): List<Taker> {
        val pm = c.packageManager; val px = (48 * c.resources.displayMetrics.density).toInt(); val order = Collator.getInstance(); val last = last(c)
        @Suppress("DEPRECATION") val all = pm.queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo }
        return all.filter { it.packageName != c.packageName && it.exported && (it.permission == null || c.checkSelfPermission(it.permission) == PackageManager.PERMISSION_GRANTED) }.map { x ->
            val app = x.applicationInfo?.loadLabel(pm)?.toString().orEmpty(); val title = x.loadLabel(pm).toString().ifBlank { app.ifBlank { x.packageName } }
            Taker(ComponentName(x.packageName, x.name), title, if (app == title) "" else app, runCatching { x.loadIcon(pm).toBitmap(px, px).asImageBitmap() }.getOrNull())
        }.sortedWith { a, b -> order.compare(a.title, b.title) }.sortedBy { t -> last.indexOf(t.door.flattenToShortString()).let { if (it < 0) REMEMBERED else it } }
    }

    /** Remembered on this phone only, so that it comes first the next time. */
    fun used(c: Context, t: Taker) { val x = t.door.flattenToShortString(); val all = (listOf(x) + last(c).filter { it != x }).take(REMEMBERED); prefs(c).edit { putString("last", all.joinToString("\n")) } }
}

/** Whatever part of the app wants to pass something on, the question stands over the page in front. */
@Composable
internal fun Passes(passing: MutableStateFlow<Passing?>) {
    val x by passing.collectAsStateWithLifecycle()
    x?.let { p -> key(p) { Pass(p) { passing.compareAndSet(p, null) } } }
}

@Composable
private fun Pass(p: Passing, onClose: () -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    fun give(t: Taker) {
        p.out(true); onClose()
        try { c.startActivity(Intent(p.what).setComponent(t.door).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Takers.used(c, t) }
        catch (_: ActivityNotFoundException) { p.out(false); a.say("${t.title} is not there any more.") }
        catch (_: SecurityException) { p.out(false); a.say("${t.title} does not take this.") }
    }
    var all by remember { mutableStateOf<List<Taker>?>(null) }
    LaunchedEffect(Unit) {
        val x = withContext(Dispatchers.IO) { runCatching { Takers.of(c, p.what) }.getOrDefault(emptyList()) }
        val opens = p.what.action == Intent.ACTION_VIEW
        if (x.isEmpty()) { onClose(); a.say(if (opens) "No app on this phone opens this kind of file." else "No app on this phone takes this.") }
        else if (opens && x.size == 1) give(x[0]) // nothing to choose
        else all = x
    }
    val apps = all ?: return // a moment later; an empty sheet would only flicker
    val pluck = rememberPluck(); val still = Ui.still
    LaunchedEffect(Unit) { if (!still) { kotlinx.coroutines.delay(Film.PAGE.toLong() - 60); pluck.go() } }
    Sheet(onClose, own = true) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Say(p.title, Type.title, Modifier.weight(1f).semantics { heading() })
            IconBtn(R.drawable.ic_close, "Close", onClick = onClose)
        }
        BoxWithConstraints(Modifier.weight(1f, false)) {
            val n = (maxWidth / (92.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f))).toInt().coerceIn(2, 8)
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(top = 6.dp, bottom = 8.dp)) {
                itemsIndexed(apps.chunked(n)) { row, some -> Hung(some, n, row, pluck, { give(it) }) }
            }
        }
    }
}

/** A row of apps: each hangs by a knot from the thread that runs through all of them, and swings once when the sheet has come down. */
@Composable
private fun Hung(some: List<Taker>, n: Int, row: Int, pluck: Pluck, onGive: (Taker) -> Unit) {
    val ink = Ui.c.lineStrong; val ground = Ui.c.surface; val path = remember { Path() }
    Row(Modifier.fillMaxWidth().drawBehind {
        val w = size.width / n; val y = 7.dp.toPx(); val low = 6.dp.toPx()
        path.reset(); path.moveTo(0f, y); for (i in 0 until n) path.quadraticTo(w * (i + 0.5f), y + 2 * low, w * (i + 1), y)
        cord(path, ink, 2.dp.toPx(), false)
        for (i in some.indices) knot(Offset(w * (i + 0.5f), y + low), ink, ground, 3.5.dp.toPx(), ring = 1.5.dp.toPx())
    }, Arrangement.Start, Alignment.Top) {
        some.forEachIndexed { i, t ->
            Column(Modifier.weight(1f).clip(Shape.m).clickable(role = Role.Button) { onGive(t) }.padding(start = 4.dp, end = 4.dp, top = 17.dp, bottom = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Box(Modifier.graphicsLayer { transformOrigin = TransformOrigin(0.5f, -0.06f); rotationZ = (if ((i + row) % 2 == 0) 11f else -9f) * pluck.at(0.5f, 0f) }.size(60.dp).background(Ui.c.surface2, Shape.l), Alignment.Center) {
                    if (t.icon != null) Image(t.icon, null, Modifier.size(44.dp)) else Glyph(R.drawable.ic_open_in_new, tint = Ui.c.text2)
                }
                Say(t.title, Type.caption, color = Ui.c.text, lines = 3, align = TextAlign.Center)
                if (t.app.isNotEmpty()) Say(t.app, Type.caption, color = Ui.c.text2, lines = 2, align = TextAlign.Center)
            }
        }
        repeat(n - some.size) { Spacer(Modifier.weight(1f)) }
    }
}

package app.relay.ui

import android.Manifest
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Cities
import app.relay.core.Engine
import app.relay.core.NearBook
import app.relay.core.Nears
import app.relay.core.Sun
import app.relay.core.SunPlace
import app.relay.work.PlaceService
import app.relay.work.Timers
import java.time.LocalDate
import java.time.ZoneId

// Greetings that go with the sun: when it rises or sets at the place of this phone, or in a city that was chosen. Worked out here; the place never leaves the phone.

/** Where the phone is now, if the person chose that and Android knows it without being asked. A fix from a moment ago is enough, and costs nothing. */
internal suspend fun freshSun(c: Context, e: Engine) {
    val p = e.nears.place()?.takeIf { it.auto } ?: return
    val l = runCatching { PlaceService.last(c) }.getOrNull() ?: return
    if (kotlin.math.abs(l.latitude - p.lat) + kotlin.math.abs(l.longitude - p.lon) > 0.2) runCatching { e.nears.place(SunPlace(l.latitude, l.longitude, auto = true)) }
}

@Composable
internal fun rememberSun(used: Boolean): SunPlace? {
    val a = LocalActs.current; val c = LocalContext.current
    val p by remember { a.engine.nears.placeFlow() }.collectAsStateWithLifecycle(null)
    LaunchedEffect(used, p?.auto) { if (used && p?.auto == true) PlaceService.once(c)?.let { l -> a.engine.nears.place(SunPlace(l.latitude, l.longitude, auto = true)) } }
    return p
}

internal fun sunPlaceWords(p: SunPlace?) = when { p == null -> "No place yet"; p.auto -> "About where this phone is"; else -> p.name }

/** When a greeting goes out, with today's time; and what holds where the sun does not say it. */
@Composable
internal fun greetWhen(b: NearBook, morning: Boolean, p: SunPlace?): String {
    val c = LocalContext.current; val clock = minuteWords(c, if (morning) b.morning else b.night)
    if (!(if (morning) b.sunMorning else b.sunNight)) return clock
    val word = if (morning) "Sunrise" else "Sunset"
    if (p == null) return "$word. Choose a place; until then $clock"
    val today = LocalDate.now(); val zone = ZoneId.systemDefault(); val day = Sun.on(today, zone, p) ?: return "$word. That place is far from the clock of this phone, so it is $clock"
    return Sun.minute(morning, today.toEpochDay(), zone, p)?.let { "$word, today ${minuteWords(c, it)}" } ?: "$word. The sun ${if (day.up) "does not set" else "does not rise"} there today, so it is $clock"
}

/** At a time of the clock, or with the sun. */
@Composable
internal fun GreetWhen(chat: String, b: NearBook, morning: Boolean, p: SunPlace?, onClose: () -> Unit, onClock: () -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current; var where by rememberSaveable { mutableStateOf(false) }
    val on = if (morning) b.sunMorning else b.sunNight
    fun sun() { a.run({ onClose() }) { engine.nears.sun(chat, morning, true); Timers.plan(c, engine) } }
    if (where) return SunPlaceSheet({ where = false; onClose() }) { sun() }
    Sheet(onClose) {
        Say(if (morning) "Good morning at" else "Good night at", Type.title, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
        Card(Modifier.selectableGroup()) {
            Choice("A time of the clock", minuteWords(c, if (morning) b.morning else b.night), !on) { onClock() }; Line()
            Choice(if (morning) "Sunrise" else "Sunset", if (morning) "Another time each day, never before ${minuteWords(c, Nears.DAWN)}" else "Another time each day", on) { if (p == null) where = true else sun() }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** The place whose sun counts, for all greetings. */
@Composable
internal fun SunPlaceSheet(onClose: () -> Unit, onDone: () -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    fun here() { busy = true; a.run {
        try {
            val l = PlaceService.last(c) ?: PlaceService.once(c)
            if (l == null) say("The phone does not know where it is just now. Choose a city, or try again outside.") else { engine.nears.place(SunPlace(l.latitude, l.longitude, auto = true)); Timers.plan(c, engine); onDone() }
        } finally { busy = false }
    } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> if (yes) here() else a.say("That is fine: choose a city instead.") }
    val zone = remember { ZoneId.systemDefault().id }; val found = remember(text) { Cities.find(text, zone) }
    Sheet(onClose, own = true) {
        Say("Whose sun?", Type.title, Modifier.padding(horizontal = 20.dp))
        Say("The times are worked out on this phone. The place stays on your phones, only to about ten kilometres.", Type.bodySmall, Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp), Ui.c.text2)
        LazyColumn(Modifier.fillMaxWidth().weight(1f, false)) {
            item("here") { Item("About where this phone is", "Goes along when you travel", R.drawable.ic_location_on, enabled = !busy, end = { if (busy) Spinner() }) { if (PlaceService.allowed(c)) here() else ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) } }
            item("search") { Field(text, { text = it.take(40) }, "A city", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "Search") }
            items(found, { it.name + it.land }) { x -> Item(x.name, x.land) { a.run({ onDone() }) { engine.nears.place(SunPlace(x.lat, x.lon, x.name)); Timers.plan(c, engine) } } }
            if (found.isEmpty()) item("none") { Say("Not in the list. A larger city nearby is close enough: a hundred kilometres are a few minutes.", Type.bodySmall, Modifier.fillMaxWidth().padding(20.dp), Ui.c.text2) }
        }
    }
}

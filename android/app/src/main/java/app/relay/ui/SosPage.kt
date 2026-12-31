package app.relay.ui

import android.Manifest
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import android.provider.Settings.EXTRA_CHANNEL_ID
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Content
import app.relay.core.Message
import app.relay.core.Place
import app.relay.core.SendState
import app.relay.core.SosHeard
import app.relay.core.SosMark
import app.relay.core.SosRun
import app.relay.core.SosSetup
import app.relay.core.Soses
import app.relay.core.json
import app.relay.work.PlaceService
import app.relay.work.Sos
import app.relay.work.SosTile
import app.relay.work.SosWidget
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val EMERGENCY = "112"
/** Said wherever somebody could rely on it. */
internal const val NO_REPLACEMENT = "This does not replace the emergency number $EMERGENCY. It needs a network, and somebody who sees it. In danger, call $EMERGENCY if you can."

private fun dial(c: Context): Boolean = runCatching { c.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$EMERGENCY"))) }.isSuccess

/** Where the message to one person is. */
internal fun wayOf(state: Int?): String = when (state) { SendState.WAITING -> "Not sent yet"; SendState.SENT -> "Sent"; SendState.DELIVERED -> "Arrived"; SendState.READ -> "Seen"; null -> "Deleted"; else -> "Not sent" }

// ---- the setup, and what runs

@Composable
fun SosPage(safe: Boolean) {
    val nav = LocalNav.current
    val e = LocalActs.current.engine
    val setup = remember { e.sos.setupFlow() }.collectAsStateWithLifecycle(null).value
    val run by remember { e.sos.runFlow() }.collectAsStateWithLifecycle(null)
    Hall(SosTile.NAME, R.drawable.ic_error, Ui.c.dyes[0], { nav.back() }) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().oneColumn().padding(top = HEM_ROOM + 8.dp, bottom = 32.dp).navigationBarsPadding(), Arrangement.spacedBy(12.dp)) {
            run?.takeIf { it.step != SosRun.OVER }?.let { Running(it, safe) }
            Say("Calls a few people for help without a sound: with one touch, also on the locked phone.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            Warning()
            if (setup != null) { Chosen(setup); Said(setup); Where(setup); WaysIn(setup); Trying(setup, run); Limits() }
        }
    }
}

@Composable
private fun Warning() {
    val a = LocalActs.current; val c = LocalContext.current
    Column(Modifier.padding(horizontal = 16.dp)) { NoticeCard(NO_REPLACEMENT, "Call $EMERGENCY") { if (!dial(c)) a.say("This phone has no app for calls.") } }
}

@Composable
private fun Running(r: SosRun, asked: Boolean) {
    val a = LocalActs.current; val c = LocalContext.current
    var ask by rememberSaveable { mutableStateOf(asked && r.out && !r.test) }
    Section(if (r.test) "A test runs" else "Your SOS")
    Card {
        if (r.counts) {
            val now = rememberNow(250)
            Item("Goes out in ${((r.due - now + 999) / 1_000).coerceIn(0, 10)} s", if (r.test) "A test. It says so on the other phones." else "To everybody you chose", R.drawable.ic_schedule)
            Button("Take it back", Modifier.fillMaxWidth().padding(16.dp)) { a.run { Sos.takeBack(c) } }
        } else {
            r.sent.entries.forEachIndexed { i, (who, guid) -> if (i > 0) Line(); Reached(who, guid) }
            r.lost.forEach { Line(); Unreached(it) }
            if (r.place && !r.elsewhere) { Line(); PlaceState(r) }
            if (r.elsewhere) { Line(); Item("Sent from your other phone", "The place comes from there. You can end it here, too.", R.drawable.ic_devices) }
            if (r.test) Button("End the test", Modifier.fillMaxWidth().padding(16.dp), Btn.TONAL) { a.run { Sos.safe(c) } }
            else Button("I am safe", Modifier.fillMaxWidth().padding(16.dp), icon = R.drawable.ic_check) { ask = true }
        }
    }
    if (ask) Ask("Are you safe?", "Everybody who got the SOS is told, and your place is no longer sent.", "I am safe", danger = false, no = "Not yet", onNo = { ask = false }) { ask = false; a.run { Sos.safe(c) } }
}

@Composable
private fun Reached(who: String, guid: String) {
    val a = LocalActs.current
    val p by remember(who) { a.dao.contactFlow(who) }.collectAsStateWithLifecycle(null)
    val m = remember(guid) { a.dao.messageFlow(guid) }.collectAsStateWithLifecycle(null).value?.message
    val way = wayOf(m?.state)
    Item(p?.shown ?: "Contact", if (m?.state == SendState.WAITING) "Goes out by itself as soon as there is a network" else null, end = { Say(way, Type.label, color = if (m?.state == SendState.WAITING || m == null) Ui.c.warn else Ui.c.success) })
}

@Composable
private fun Unreached(who: String) {
    val a = LocalActs.current
    val p by remember(who) { a.dao.contactFlow(who) }.collectAsStateWithLifecycle(null)
    Item(p?.shown ?: "Somebody you chose", "Blocked or no longer connected: nothing was sent", R.drawable.ic_block)
}

@Composable
private fun PlaceState(r: SosRun) {
    val c = LocalContext.current; val shares by PlaceService.shares.collectAsStateWithLifecycle()
    val live = r.places.values.mapNotNull { shares[it] }.maxOrNull()
    Item(when { live != null -> "Your place is sent until ${clock(c, live)}"; r.places.isNotEmpty() -> "Your place was sent"; !PlaceService.allowed(c) -> "Without your place"; else -> "Looking for your place" },
        when { r.places.isNotEmpty() -> null; !PlaceService.allowed(c) -> "This app may not see where you are"; else -> "The words went without it. It follows when it is found. Keep the app open if you can." }, R.drawable.ic_location_on)
}

@Composable
private fun Chosen(s: SosSetup) {
    val a = LocalActs.current
    val all = remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(null).value
    val near = remember { a.dao.friendsFlow() }.collectAsStateWithLifecycle(null).value
    var pick by rememberSaveable { mutableStateOf(false) }
    Section("Who is called")
    Card {
        if (s.people.isEmpty()) Say("Nobody yet. Choose up to ${Soses.MOST} people, and tell them about it.", Type.body, Modifier.padding(16.dp), Ui.c.text2)
        s.people.forEachIndexed { i, id ->
            if (i > 0) Line()
            val p = all?.find { it.id == id }; val gone = near != null && near.none { it.id == id }
            Item(p?.shown ?: "Somebody you chose", if (gone) "Blocked or no longer connected. Nothing reaches them." else null, if (gone) R.drawable.ic_block else R.drawable.ic_person, danger = gone,
                end = { IconBtn(R.drawable.ic_close, "Remove ${p?.shown ?: "them"}") { a.run { engine.sos.prepare { it.copy(people = it.people - id) } } } })
        }
        if (s.people.size < Soses.MOST) Button("Choose people", Modifier.fillMaxWidth().padding(16.dp), Btn.TONAL, icon = R.drawable.ic_person_add) { pick = true }
    }
    if (pick) PickPeople("Who is called", s.people.toSet(), Soses.MOST - s.people.size, { pick = false }) { more -> pick = false; a.run { engine.sos.prepare { it.copy(people = it.people + more) } } }
}

@Composable
private fun Said(s: SosSetup) {
    val a = LocalActs.current
    var words by rememberSaveable { mutableStateOf(s.words) }
    LaunchedEffect(words) { if (words.trim() != s.words) { delay(400); a.run { engine.sos.prepare { it.copy(words = words) } } } }
    Section("What it says")
    Column(Modifier.padding(horizontal = 16.dp)) { Field(words, { words = it.take(Soses.TEXT) }, "Your words", hint = Sos.HELP, note = "The time is added by itself, and that it is an SOS.", single = false, lines = 4) }
}

@Composable
private fun Where(s: SosSetup) {
    val a = LocalActs.current; val c = LocalContext.current; val access = rememberAccess()
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> refused = r.values.none { it } }
    val may = remember(access.second, refused) { PlaceService.allowed(c) }; val exact = remember(access.second, refused) { PlaceService.exact(c) }
    fun want() = if (refused) access.first.openDetails() else ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    Section("Where you are")
    Card {
        Toggle("Send my place", "The words never wait for it. It follows when it is found.", s.place, icon = R.drawable.ic_location_on) { on -> a.run { engine.sos.prepare { it.copy(place = on) } }; if (on && !may) want() }
        if (s.place) {
            Line(); Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
                Say("For how long they see where you go", Type.titleSmall)
                Segment(listOf("Once", "1 hour", "8 hours"), when (s.live) { 0 -> 0; Soses.LONGEST -> 2; else -> 1 }) { i -> a.run { engine.sos.prepare { it.copy(live = listOf(0, 60, Soses.LONGEST)[i]) } } }
                if (s.live > 0) Say("With a nearly empty battery it is ${Soses.LOW} minutes. It ends as soon as you are safe.", Type.bodySmall, color = Ui.c.text2)
            }
            if (!may || !exact) { Line(); Column(Modifier.padding(horizontal = 16.dp)) { PermissionRow(R.drawable.ic_my_location, if (may) "Exact place" else "Your place", if (may) "Now only the area is sent, about two kilometres wide" else "Without it the SOS goes out without a place", false, refused) { want() } } }
        }
    }
}

@Composable
private fun WaysIn(s: SosSetup) {
    val a = LocalActs.current; val c = LocalContext.current; val access = rememberAccess()
    Section("How you send it")
    Card {
        Item("Quick settings", if (Build.VERSION.SDK_INT >= 33) "A tile you reach by pulling down from the top, also on the locked phone. No name shows there." else "Pull down from the top twice, touch the pencil, and drag “${SosTile.NAME}” up. It works on the locked phone, and no name shows there.", R.drawable.ic_settings,
            end = if (Build.VERSION.SDK_INT >= 33) ({ Button("Add", kind = Btn.TEXT, small = true) { addTile(c) { a.say(it) } } }) else null)
        Line()
        Item("Home screen", "A widget. One touch sends. “Take it back” stands beside it for ten seconds.", R.drawable.ic_home, end = { Button("Add", kind = Btn.TEXT, small = true) { if (!addWidget(c)) a.say("Hold an empty spot of your home screen, choose Widgets, then this app.") } })
        Line()
        Toggle("Volume down, held for three seconds", "Only while the app is open. Holding the key then no longer makes the phone quieter step by step, a short press still does.", s.volume, icon = R.drawable.ic_volume_off) { on -> a.run { engine.sos.prepare { it.copy(volume = on) } } }
    }
    if (!remember(access.second) { access.first.notifications }) Column(Modifier.padding(horizontal = 16.dp)) { NoticeCard("Notifications are off. You would not see that it was sent, and could take it back only in the app or on the widget.", "Settings") { access.first.openNotifications() } }
    Say("Android gives the power button to no app. Pressed again within the ten seconds or shortly after, nothing new is sent and nothing is taken back.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
}

private fun addTile(c: Context, say: (String) -> Unit) {
    if (Build.VERSION.SDK_INT < 33) return
    c.getSystemService(StatusBarManager::class.java)?.requestAddTileService(ComponentName(c, SosTile::class.java), SosTile.NAME, Icon.createWithResource(c, R.drawable.ic_error), c.mainExecutor) { x ->
        when (x) { StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> say("It is in your quick settings already."); StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> say("Added to your quick settings."); else -> Unit }
    }
}

private fun addWidget(c: Context): Boolean = AppWidgetManager.getInstance(c)?.let { it.isRequestPinAppWidgetSupported && it.requestPinAppWidget(ComponentName(c, SosWidget::class.java), null, null) } == true

@Composable
private fun Trying(s: SosSetup, r: SosRun?) {
    val a = LocalActs.current; val c = LocalContext.current; val busy = r != null && r.step != SosRun.OVER
    Section("Try it")
    Card {
        Item("A test for everybody", "It goes the whole way, with the ten seconds and your place once. On all phones it says that it is only a test. Tell them before.", R.drawable.ic_help)
        Button("Send a test", Modifier.fillMaxWidth().padding(16.dp), Btn.TONAL, enabled = s.people.isNotEmpty() && !busy) { a.run { if (!Sos.press(c, test = true)) say("None of the people you chose can be reached any more.") } }
    }
}

@Composable
private fun Limits() {
    Section("What to know")
    Card { Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
        listOf(
            "Without a network the SOS is kept and goes out as soon as there is one. The app shows that it was not sent yet.",
            "Your phone stays without a sound after an SOS: calls only tremble and messages come quietly, until you are safe or for twelve hours.",
            "The phones you call may be silent, off or without a network. Whoever is called hears it through silent mode or Do Not Disturb only if they allow that in Android.",
            "From the tile or the widget Android may keep the place from the app until you open it. The words go out all the same.",
            "After a restart, unlock the phone once. Before that no app can read who is to be called.",
            "This is prepared for each of your phones by itself. “I am safe” works on all of them.",
        ).forEach { Say(it, Type.bodySmall, color = Ui.c.text2) }
    } }
}

// ---- over the pages: ten seconds to take it back, and "sent". Few words, and none that says what it is.

/** Also over the lock of the app: it names nobody. */
@Composable
internal fun SosStrip(graph: app.relay.Graph) {
    val r = Sos.now.collectAsStateWithLifecycle().value ?: return
    if (!r.counts && !r.out || r.elsewhere) return
    val n by Sos.reached.collectAsStateWithLifecycle(); var over by remember(r.id, r.step) { mutableStateOf(false) }
    if (over) return
    if (r.out) LaunchedEffect(r.id, n) { if (graph.engine.now() - r.at > 60_000) over = true else { delay(if (n > 0) 3_000 else 20_000); over = true } }
    val c = LocalContext.current
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(top = 64.dp), Alignment.TopCenter) {
        Row(Modifier.padding(horizontal = 12.dp).clip(Shape.full).background(Ui.c.surface2).heightIn(min = 48.dp).padding(start = 18.dp, end = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (r.counts) { Counted(graph, r); Button("Take it back", kind = Btn.TEXT, small = true) { graph.scope.launch { Sos.takeBack(c) } } }
            else Say(if (r.sent.isEmpty()) "Not sent" else if (n > 0) "Sent" else "Not sent yet", Type.label, Modifier.padding(end = 12.dp))
        }
    }
}

@Composable
private fun Counted(graph: app.relay.Graph, r: SosRun) {
    var left by remember(r.id) { mutableStateOf(10L) }
    LaunchedEffect(r.id) { while (true) { left = ((r.due - graph.engine.now() + 999) / 1_000).coerceIn(0, 10); delay(200) } }
    Say(if (r.test) "Test in $left s" else "In $left s", Type.label)
}

// ---- somebody else's

/** In the bubble of an SOS: what it is, and the way to its page. */
@Composable
internal fun SosLine(s: SosMark, m: Message, color: Color, modifier: Modifier) {
    val nav = LocalNav.current
    val (icon, says) = when (s.kind) { SosMark.SAFE -> R.drawable.ic_check_circle to "The SOS is over"; SosMark.TEST -> R.drawable.ic_help to "Test of an SOS"; else -> R.drawable.ic_error to "SOS: words, place, call" }
    Row(modifier.clickable(onClickLabel = "Open the SOS", role = Role.Button) { nav.go(if (m.mine) Page.Sos() else Page.SosSeen(m.chat)) }.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Glyph(icon, size = 20.dp, tint = color); Say(says, Type.captionBold, Modifier.weight(1f, false), color); Glyph(R.drawable.ic_chevron_right, size = 18.dp, tint = color)
    }
}

/** On the page of a person: whether their SOS rings here. */
@Composable
internal fun SosMute(who: String, name: String) {
    val a = LocalActs.current
    val muted by remember { a.engine.sos.mutedFlow() }.collectAsStateWithLifecycle(emptySet())
    Toggle("SOS of $name", "Loud and with a page of its own, also while the chat is muted. Off: it comes like any message.", who !in muted, icon = R.drawable.ic_error) { on -> a.run { engine.sos.mute(who, !on) } }
}

@Composable
fun SosSeenPage(chat: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current; val e = a.engine
    val read = remember(chat) { e.sos.heardFlow(chat).map { listOf(it) } }.collectAsStateWithLifecycle(null).value; val got = read?.single()
    val p = remember(chat) { a.dao.contactFlow(chat) }.collectAsStateWithLifecycle(null).value
    val name = p?.shown ?: "Your contact"
    LaunchedEffect(got?.id) { if (got != null) Sos.look(c, e, chat) }
    val h = got ?: return Column(Modifier.fillMaxSize()) { TopBar("SOS", { nav.back() }); if (read != null) Say("There is no SOS from $name here any more.", Type.body, Modifier.padding(20.dp), Ui.c.text2) }
    Hall(if (h.test) "Test of an SOS" else if (h.safe > 0) "SOS, over" else "SOS", R.drawable.ic_error, Ui.c.dyes[if (h.test) 4 else 0], { nav.back() }, note = name) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(top = HEM_ROOM + 8.dp, bottom = 32.dp).navigationBarsPadding(), Arrangement.spacedBy(12.dp)) {
            Heard(h, name)
            Helping(h, chat, name)
            Whereabouts(h, chat, name)
            Section("On this phone")
            Card {
                SosMute(chat, name); Line()
                Item("Sound, set in Android", "Your phone keeps an SOS quiet in silent mode and in Do Not Disturb. There you can let it through.", R.drawable.ic_notifications, end = { Glyph(R.drawable.ic_open_in_new, size = 18.dp, tint = Ui.c.text3) }) {
                    Sos.channels(c); runCatching { c.startActivity(Intent(ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, c.packageName).putExtra(EXTRA_CHANNEL_ID, Sos.CHANNEL)) }
                }
            }
        }
    }
}

@Composable
private fun Heard(h: SosHeard, name: String) {
    val c = LocalContext.current
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(6.dp)) {
        Say(when { h.test -> "Only a test. $name is not in danger."; h.safe > 0 -> "$name is safe"; else -> "$name calls for help" }, Type.headline, color = if (h.test || h.safe > 0) Ui.c.text else Ui.c.danger)
        Say("Pressed ${dayAndTimeIn(c, h.at)}" + if (h.came - h.at > 90_000) ". It arrived only ${dayAndTimeIn(c, h.came)}" else "", Type.body, color = Ui.c.text2)
        if (h.safe > 0) Say("Said ${dayAndTimeIn(c, h.safe)}", Type.body, color = Ui.c.text2)
    }
    if (h.words.isNotEmpty()) Card { Say(h.words, Type.body, Modifier.padding(16.dp)) }
}

@Composable
private fun Helping(h: SosHeard, chat: String, name: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current; val call = app.relay.calls.rememberCaller()
    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
        Button("Call $name", Modifier.fillMaxWidth(), icon = R.drawable.ic_call) { call(chat, false) }
        Button("Open the chat", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_chat_bubble) { nav.talk(chat) }
        if (!h.test && h.safe == 0L) {
            Button("Call $EMERGENCY", Modifier.fillMaxWidth(), Btn.OUTLINE, icon = R.drawable.ic_phone) { if (!dial(c)) a.say("This phone has no app for calls.") }
            Say("If $name could be in danger, call the emergency number. This app does not do that for you. A call through the app does not ring aloud at $name's phone, it only trembles.", Type.bodySmall, Modifier.padding(horizontal = 4.dp), Ui.c.text2)
        }
    }
}

@Composable
private fun Whereabouts(h: SosHeard, chat: String, name: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current; val now = rememberNow(10_000)
    val on = a.engine.settings.collectAsStateWithLifecycle().value.maps
    val m = remember(chat, h.at) { a.engine.sos.placeFlow(chat, h.at) }.collectAsStateWithLifecycle(null).value
    val p = remember(m?.extra) { m?.let { runCatching { json.decodeFromString(Content.serializer(), it.extra) }.getOrNull() as? Place } }
    Section("Where $name is")
    if (m == null || p == null) return Card { Item("No place yet", if (h.safe > 0) "None came with this SOS." else "It follows if the other phone finds it and may send it. Until then you can only ask.", R.drawable.ic_location_on) }
    val live = p.until > now; val dye = dyeOf(chat)
    Card {
        if (on) Box(Modifier.fillMaxWidth().height(220.dp)) {
            val sight = remember(m.guid) { Sight(p.lat, p.lon, 16f) }
            LaunchedEffect(p.lat, p.lon) { if (!sight.moved) sight.look(p.lat, p.lon) }
            MapView(sight, listOf(Pin(p.lat, p.lon, name, dye.solid, live, p.accuracy)), Modifier.fillMaxSize()); Credit(Modifier.align(Alignment.BottomStart).padding(8.dp))
        }
        Item(if (live) "Live until ${clock(c, p.until)}" else "Where $name was", listOfNotNull(placeAge(now, maxOf(m.edited, m.at)) ?: "Just now", if (p.accuracy > 0) "to about ${p.accuracy.toInt()} m" else null, if (on) null else "%.5f, %.5f".format(java.util.Locale.ROOT, p.lat, p.lon)).joinToString(" · "), R.drawable.ic_location_on,
            end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.SeePlace(m.guid)) }
    }
}

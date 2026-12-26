package app.relay.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
import android.content.Intent
import android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import android.provider.Settings.EXTRA_CHANNEL_ID
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import app.relay.R
import app.relay.core.Bond
import app.relay.core.FileKind
import app.relay.core.Online
import app.relay.core.Preview
import app.relay.core.Settings
import app.relay.core.Theme
import app.relay.graph
import app.relay.work.Notifier
import app.relay.work.Tone
import app.relay.work.tone

@Composable
fun SettingsPage(section: String) {
    val nav = LocalNav.current
    val a = LocalActs.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    fun set(f: (Settings) -> Settings) { a.run { engine.save(f) } }
    val title = when (section) { "privacy" -> "Privacy"; "chats" -> "Chats"; "notifications" -> "Notifications"; "calls" -> "Calls"; "recording" -> "Recording calls"; "delivery" -> "Connection"; "assistant" -> "Assistant"; "look" -> "Text size and look"; "storage" -> "Storage and data"; "about" -> "About"; else -> "Settings" }
    val sign = when (section) { "privacy" -> R.drawable.ic_shield_person; "chats" -> R.drawable.ic_chat_bubble; "notifications" -> R.drawable.ic_notifications; "calls" -> R.drawable.ic_call; "recording" -> R.drawable.ic_record; "delivery" -> R.drawable.ic_sync; "assistant" -> R.drawable.ic_assist; "look" -> R.drawable.ic_access; "storage" -> R.drawable.ic_storage; "about" -> R.drawable.ic_info; else -> R.drawable.ic_settings }
    PlaceStage(title, Ui.c.dyes[4], Figure.Icon(sign), onBack = { nav.back() }, woven = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = HEM_ROOM, bottom = 32.dp).safeBottom(), Arrangement.spacedBy(12.dp)) {
            when (section) {
                "privacy" -> PrivacyPart(s, ::set)
                "chats" -> ChatsPart(s, ::set)
                "notifications" -> NotificationsPart(s, ::set)
                "calls" -> CallsPart(s, ::set)
                "recording" -> RecordPart(s, ::set)
                "delivery" -> DeliveryPart(s, ::set)
                "assistant" -> AssistantPart(s, ::set)
                "look" -> LookPart(s, ::set)
                "storage" -> StoragePart(s, ::set)
                "about" -> AboutPart()
                else -> Overview(s, ::set)
            }
        }
    }
}

@Composable
private fun Overview(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val nav = LocalNav.current
    val a = LocalActs.current
    val c = LocalContext.current
    val online by a.engine.online.collectAsStateWithLifecycle()
    val me by a.engine.me.collectAsStateWithLifecycle()
    val later by remember { a.dao.laterFlow(null) }.collectAsStateWithLifecycle(emptyList())
    fun go(x: String): () -> Unit = { nav.go(Page.Settings(x)) }
    val light = rememberLightChange()
    me?.let { m -> Dyed(m.id) {
        val ink = Ui.dye.onCloth
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(Shape.l).cloth(Ui.dye.cloth).clickable(onClickLabel = "Change your profile") { nav.go(Page.Profile) }.padding(20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Avatar(m.id, m.name, m.picture, 64.dp)
            Column(Modifier.weight(1f)) { Say(m.name, Type.title, color = ink, lines = 2); Say("@${m.handle}", Type.bodySmall, color = ink, lines = 1); Say("${Ui.dye.name} thread", Type.bodySmall, color = ink, lines = 1) }
            Glyph(R.drawable.ic_edit, tint = ink)
        }
    } }
    Segment(listOf("Day", "Night", "Device"), when (s.theme) { Theme.LIGHT -> 0; Theme.SYSTEM -> 2; else -> 1 }, Modifier.padding(horizontal = 16.dp)) { i -> listOf(Theme.LIGHT, Theme.DARK, Theme.SYSTEM)[i].let { t -> light(t) { set { it.copy(theme = t) } } } }
    Card {
        Item("Text size and look", if (s.textScale == 1f) "Movement, black screen, vibration" else "${(s.textScale * 100).toInt()} % text size", R.drawable.ic_access, onClick = go("look")); Line()
        Item("Chats", "Typing, stickers, disappearing messages", R.drawable.ic_chat_bubble, onClick = go("chats")); Line()
        Item("Notifications and sounds", if (!s.notify) "Off" else when (s.preview) { Preview.ALL -> "Show who and what"; Preview.NAME -> "Show who, not what"; else -> "Show nothing" }, R.drawable.ic_notifications, onClick = go("notifications")); Line()
        Item("Calls", if (s.relayCalls) "Your internet address stays hidden" else "Straight from phone to phone", R.drawable.ic_call, onClick = go("calls"))
    }
    Card {
        Item("Privacy", "Receipts, last seen, app lock, maps, links", R.drawable.ic_shield_person, onClick = go("privacy")); Line()
        if (!s.vaultHidden) { Item("Vault", "Photos, documents and notes behind a PIN", R.drawable.ic_key) { nav.go(Page.Vault) }; Line() }
        val keyed by androidx.compose.runtime.produceState(false, s.backupLast, s.attic) { value = a.engine.account.recoveryKey() != null }
        val health = app.relay.work.Backups.health(s, keyed, System.currentTimeMillis())
        Item("Backup and recovery", backupLine(health, app.relay.work.Backups.last(s), c), R.drawable.ic_backup, danger = health != null) { nav.go(Page.Backup) }; Line()
        Item("Devices", "Use your account on a second phone or tablet", R.drawable.ic_devices) { nav.go(Page.Devices) }
    }
    Card {
        Item("Scheduled messages", if (later.isEmpty()) "Nothing waits" else if (later.size == 1) "1 waits to be sent" else "${later.size} wait to be sent", R.drawable.ic_later) { nav.go(Page.Waiting(null)) }; Line()
        Item("Assistant", if (s.ai) "On, runs on this phone" else "Off", R.drawable.ic_assist, onClick = go("assistant")); Line()
        Item("Storage and data", null, R.drawable.ic_storage, onClick = go("storage")); Line()
        Item("Connection", if (online == Online.ON) "Connected" else "Not connected", R.drawable.ic_sync, onClick = go("delivery")); Line()
        Item("About", null, R.drawable.ic_info, onClick = go("about"))
    }
}

@Composable
private fun PrivacyPart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val a = LocalActs.current
    val host = LocalHost.current
    val nav = LocalNav.current
    val blocked by remember { a.dao.bondFlow(Bond.BLOCKED) }.collectAsStateWithLifecycle(emptyList())
    var after by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf(false) }
    var end by remember { mutableStateOf(false) }
    Section("What others see")
    Card {
        Toggle("Read receipts", "Contacts see when you have read a message. Without it you do not see theirs either.", s.readReceipts) { on -> set { it.copy(readReceipts = on) } }; Line()
        Toggle("Online and last seen", "Only for contacts. Without it you do not see theirs either.", s.presence) { on -> set { it.copy(presence = on) } }; Line()
        Toggle("Typing", "Shows the others when you write, and you when they do.", s.typing) { on -> set { it.copy(typing = on) } }
    }
    Section("On this phone")
    Card {
        LockRows(s, set)
        if (s.lock) { Line(); Item("Lock after", LOCKS.find { it.first == s.lockAfter }?.second, R.drawable.ic_timer) { after = true } }
        Line()
        Toggle("Hide from screenshots", "Blocks screenshots and hides the app in the list of recent apps. The vault and keys are always hidden.", s.hideScreen, icon = R.drawable.ic_visibility_off) { on -> set { it.copy(hideScreen = on) } }; Line()
        Toggle("Private keyboard", "Asks the keyboard not to learn from what you type here. Not every keyboard listens.", s.privateKeyboard, icon = R.drawable.ic_keyboard) { on -> set { it.copy(privateKeyboard = on) } }
    }
    Section("In calls")
    Card { Item("People in a call can record it", RECORDABLE, R.drawable.ic_record) }
    Section("What asks the internet")
    Card { Toggle("Maps", "Pictures of streets and the search for places come from OpenStreetMap. It sees which area you look at and your internet address, not who you are or whom you write to. Off: you can still send your position, as numbers.", s.maps, icon = R.drawable.ic_location_on) { on -> set { it.copy(maps = on) } }; Line(); Toggle("Link previews", "Your phone opens the page when you write a link, so its owner sees your internet address. People who receive it never connect to it by themselves.", s.linkPreviews, icon = R.drawable.ic_link) { on -> set { it.copy(linkPreviews = on) } } }
    Section("Vault")
    Card {
        if (!s.vaultHidden) { Item("Open the vault", null, R.drawable.ic_key) { nav.go(Page.Vault) }; Line() } // hidden, no page leads there
        Toggle("Open it from the app's name", "Press the name at the top of your chats for long. The vault then disappears from the menu. This hides the way in. It does not add encryption.", s.vaultHidden) { on -> set { it.copy(vaultHidden = on) } }
    }
    Section("People")
    Card { Item("Blocked", if (blocked.isEmpty()) "Nobody" else "${blocked.size}", R.drawable.ic_block, enabled = blocked.isNotEmpty()) { list = true } }
    Card { Item("Delete my account", "Removes it from the service and everything from this phone.", R.drawable.ic_delete, danger = true) { end = true } }

    if (after) Sheet({ after = false }) { Say("Lock after", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)); LOCKS.forEach { (t, n) -> Choice(n, null, s.lockAfter == t) { after = false; set { it.copy(lockAfter = t) } } } }
    if (list) Sheet({ list = false }) {
        Say("Blocked", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        blocked.forEach { p -> PersonRow(p, { Button("Unblock", kind = Btn.TEXT, small = true) { a.run { chats.block(p.id, false) } } }) { list = false; nav.go(Page.Info(p.id)) } }
        if (blocked.isEmpty()) Say("Nobody is blocked.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
    }
    if (end) DeleteAccount { end = false }
}

private val LOCKS = listOf(0 to "At once", 60 to "1 minute", 300 to "5 minutes", 3_600 to "1 hour")

@Composable
private fun DeleteAccount(onClose: () -> Unit) {
    val a = LocalActs.current
    val host = LocalHost.current
    val name = stringResource(R.string.app_name)
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val cloud = remember { a.engine.settings.value.run { attic || atticMail.isNotEmpty() } }
    var stuck by remember { mutableStateOf<String?>(null) }
    /** [leave]: the copy in the person's Drive could not be removed, and they said to go on all the same. */
    fun go(leave: Boolean) { busy = true; stuck = null; a.run {
        try {
            if (cloud && !leave) try { eraseCloud(a) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) { stuck = explain(x); return@run }
            engine.account.deleteAccount(); graph.reset()
        } finally { busy = false }
    } }
    stuck?.let { why -> Ask("The copy in your Google Drive is still there", "$why You can go on and remove it yourself: on Google Drive's page in a browser, open Settings, then Manage apps, and delete the hidden data of $name. Without your code nobody can read it.", "Delete the account anyway", onNo = { stuck = null }) { go(true) } }
    Sheet({ if (!busy) onClose() }) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("Delete your account?", Type.title)
            Say("Your name, devices and waiting messages are deleted from the service. Chats, files, the vault and keys are deleted from this phone. Contacts keep what you sent them. ${if (cloud) "The copy in your Google Drive is deleted, too. " else ""}Nobody can undo this, not even with a backup file on the service's old account.", Type.body, color = Ui.c.text2)
            Field(typed, { typed = it }, "Type DELETE", single = true)
            Button("Delete everything", Modifier.fillMaxWidth(), Btn.DANGER, enabled = typed.trim().equals("DELETE", true), busy = busy) {
                if (host?.canLock() == true) host.confirm("Delete your $name account") { go(false) } else go(false)
            }
        }
    }
}

@Composable
private fun ChatsPart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    var timer by remember { mutableStateOf(false) }
    Card {
        Item("Disappearing messages", "New chats start with: ${TIMERS.find { it.first == s.timer }?.second ?: span(s.timer)}", R.drawable.ic_timer) { timer = true }; Line()
        Toggle("Status", "A place in the bar for the status of your contacts and for yours. They disappear after 24 hours.", s.showStatus, icon = R.drawable.ic_auto_stories) { on -> set { it.copy(showStatus = on) } }
    }
    Section("Writing")
    Card {
        Toggle("Swipe messages", "To the right: answer it. To the left: send it on to somebody.", s.swipeReply, icon = R.drawable.ic_reply) { on -> set { it.copy(swipeReply = on) } }; Line()
        Toggle("Enter sends", "The Enter key sends the message instead of starting a new line.", s.enterSends, icon = R.drawable.ic_keyboard) { on -> set { it.copy(enterSends = on) } }
    }
    Section("Games")
    Card { Toggle("Hints", "Small helpers in most of the games. Only you see them, on this phone.", s.gameHints, icon = R.drawable.ic_lightbulb) { on -> set { it.copy(gameHints = on) } } }
    if (timer) Sheet({ timer = false }) {
        Say("Disappearing messages", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Say("In chats you start from now on, messages disappear this long after they were read.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        TIMERS.forEach { (t, n) -> Choice(n, null, s.timer == t) { timer = false; set { it.copy(timer = t) } } }
    }
}

@Composable
private fun NotificationsPart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val c = LocalContext.current
    val nav = LocalNav.current
    val (access, seen) = rememberAccess()
    val allowed = remember(seen) { access.notifications }
    if (!allowed) Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) { NoticeCard("Android is not showing notifications of this app. Messages arrive, but silently.", "Open settings") { access.openNotifications() } }
    Card { Toggle("Notifications", "Messages, missed calls, game turns and reminders.", s.notify, icon = R.drawable.ic_notifications) { on -> set { it.copy(notify = on) } } }
    if (s.notify) {
        Section("What they show")
        Card {
            Choice("Who and what", "“Contact: On my way”", s.preview == Preview.ALL) { set { it.copy(preview = Preview.ALL) } }; Line()
            Choice("Who", "“Contact: New message”", s.preview == Preview.NAME) { set { it.copy(preview = Preview.NAME) } }; Line()
            Choice("Nothing", "“New message”", s.preview == Preview.NOTHING) { set { it.copy(preview = Preview.NOTHING) } }; Line()
            Item("On the lock screen", "Your phone decides. Where it hides sensitive content, only “New message” shows.", R.drawable.ic_visibility_off, end = { Glyph(R.drawable.ic_open_in_new, size = 18.dp, tint = Ui.c.text3) }) { access.openNotifications() }
        }
        Say("Hidden chats never show a name or words.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Ui.c.text2)
        Card {
            Toggle("In groups only when I am named", "Mentions and answers to you.", s.groupMentionsOnly, icon = R.drawable.ic_groups) { on -> set { it.copy(groupMentionsOnly = on) } }; Line()
            Toggle("Reactions", "When somebody reacts to your message.", s.reactionsNotify, icon = R.drawable.ic_mood) { on -> set { it.copy(reactionsNotify = on) } }; Line()
            Toggle("Sounds in an open chat", "A soft sound when a message leaves or arrives.", s.sounds, icon = R.drawable.ic_volume_up) { on -> set { it.copy(sounds = on) } }
        }
        Section("Sounds")
        Card {
            listOf(Triple(Notifier.MESSAGES, "Messages", R.drawable.ic_music_note), Triple(Notifier.GROUPS, "Groups", R.drawable.ic_groups), Triple(Notifier.CALLS, "Calls", R.drawable.ic_call)).forEachIndexed { i, (kind, n, icon) ->
                if (i > 0) Line()
                Item(n, Tone.title(c, s.tone(kind), kind == Notifier.CALLS), icon, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Sounds(kind)) }
            }
        }
        Section("Vibration and importance, set in Android")
        Card {
            listOf(Notifier.MESSAGES to "Messages", Notifier.GROUPS to "Groups", Notifier.CALLS to "Calls", Notifier.GAMES to "Game turns", Notifier.REMIND to "Reminders").forEachIndexed { i, (kind, n) ->
                if (i > 0) Line()
                Item(n, end = { Glyph(R.drawable.ic_open_in_new, size = 18.dp, tint = Ui.c.text3) }) { runCatching { c.startActivity(Intent(ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, c.packageName).putExtra(EXTRA_CHANNEL_ID, Notifier.channel(kind, s))) }.onFailure { access.openNotifications() } }
            }
        }
    }
}

@Composable
private fun CallsPart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val nav = LocalNav.current
    val c = LocalContext.current
    val (access, seen) = rememberAccess()
    val full = remember(seen) { access.fullScreen }
    val a = LocalActs.current
    val relay by produceState<Boolean?>(null) { value = runCatching { a.engine.net().info().turn }.getOrNull() }
    val without = relay == false
    Card { Toggle("Hide my internet address", if (without) "The service has no relay at the moment. Without one, the person you call can see your internet address." else "Sends calls through a relay, so the person you call cannot see your internet address. They stay encrypted and may sound a little later.", s.relayCalls, enabled = !without || s.relayCalls, icon = R.drawable.ic_dns) { on -> set { it.copy(relayCalls = on) } } }
    Card { Item("Recording calls", recordLine(s), R.drawable.ic_record, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Settings("recording")) } }
    app.relay.calls.CallChoices(s, set, relay)
    Card { Item("Calls on the lock screen", if (full) "Allowed. A call fills the screen and rings." else "Not allowed. A call only shows as a notification while the phone is locked.", R.drawable.ic_call, end = { if (!full) Button("Allow", kind = Btn.TEXT, small = true) { access.askFullScreen() } }) { if (!full) access.askFullScreen() else access.openDetails() } }
    Card { Item("Ringtone", Tone.title(c, s.ringTone, true), R.drawable.ic_music_note, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Sounds(Notifier.CALLS)) } }
    Say("Up to 6 people can talk in one call, up to 4 with video. Every phone sends its sound and picture to each of the others, so nobody in between can listen.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
}

@Composable
private fun DeliveryPart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val online by a.engine.online.collectAsStateWithLifecycle()
    val waiting by remember { a.dao.outboxFlow() }.collectAsStateWithLifecycle(0)
    val (access, seen) = rememberAccess()
    val battery = remember(seen) { access.battery }
    val delivery = c.graph.delivery
    val google by delivery.viaGoogle.collectAsStateWithLifecycle()
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Card {
        Item(when (online) { Online.ON -> "Connected"; Online.CONNECTING -> "Connecting…"; Online.OFF -> "Not connected" }, me?.server?.host, if (online == Online.ON) R.drawable.ic_check_circle else R.drawable.ic_wifi_off)
        if (waiting > 0) { Line(); Item(if (waiting == 1) "1 message is waiting" else "$waiting messages are waiting", "They leave by themselves as soon as there is a connection.", R.drawable.ic_schedule) }
    }
    Card {
        if (delivery.possible) {
            Toggle("Without Google", "Off: Google wakes this phone when something comes, and learns only that it was woken, not by whom or why. On: the app keeps its own line open, and a quiet notification stays.", s.withoutGoogle, icon = R.drawable.ic_sync) { on -> set { it.copy(withoutGoogle = on) } }
            if (!google) Line()
        }
        if (!google) {
            Toggle("Stay connected", "Messages and calls arrive at once. Android shows a small permanent notification for it. Without it this phone looks for messages about every 15 minutes, and calls may not ring.", s.stayConnected, icon = R.drawable.ic_sync) { on -> set { it.copy(stayConnected = on) } }; Line()
            Item("Battery saving", if (battery) "Android lets the connection stay open." else "Android may cut the connection when the phone rests.", R.drawable.ic_battery_full, end = { if (!battery) Button("Allow", kind = Btn.TEXT, small = true) { access.askBattery() } }) { if (!battery) access.askBattery() else access.openDetails() }
        }
    }
    Card {
        Item("Test the connection", result ?: "Asks the service for an answer and measures the time.", R.drawable.ic_speed, enabled = !busy, end = { if (busy) Spinner() }) {
            busy = true
            a.run { try { val t = System.nanoTime(); val i = engine.net().info(); result = "${i.name} answered in ${(System.nanoTime() - t) / 1_000_000} ms" + if (engine.online.value == Online.ON) ". Messages arrive at once." else ". Waiting for the message line." } catch (x: Exception) { result = explain(x) } finally { busy = false } }
        }
    }
    Say(if (google) "Google only wakes this phone. The app then fetches everything itself from the service: Google never gets a message, a name or a number."
        else "This app uses no push service of any company now. That keeps who writes to whom, and when, between you and the service.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
}

@Composable
private fun LookPart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    var size by remember { mutableFloatStateOf(s.textScale) }
    val light = rememberLightChange(); val still = Ui.still
    // The sample breathes with every step of the size.
    val breath = remember { Animatable(0f) }; val begun = remember { booleanArrayOf(false) }
    LaunchedEffect(size) { if (begun[0] && !still) breath.animateTo(0f, spring(0.35f, 260f), 9f); begun[0] = true }
    Section("Colours")
    Card { listOf(Theme.SYSTEM to "Follow the phone", Theme.LIGHT to "Day", Theme.DARK to "Night", Theme.BLACK to "Black, saves power on OLED screens").forEachIndexed { i, (t, n) -> if (i > 0) Line(); Choice(n, null, s.theme == t) { light(t) { set { it.copy(theme = t) } } } } }
    Section("Wallpaper")
    Card { WallpaperItem(null) }
    Section("Text size in this app")
    Card {
        Column(Modifier.padding(16.dp)) {
            Box(Modifier.graphicsLayer { val v = breath.value; scaleX = 1f + v * 0.35f; scaleY = scaleX; transformOrigin = TransformOrigin(0f, 0.5f) }.clip(Shape.m).background(Ui.c.surface2).padding(horizontal = 14.dp, vertical = 10.dp)) { Say("Shall we meet at six? ஆறு மணிக்கு?", Type.body.copy(fontSize = Type.body.fontSize * (size / s.textScale), lineHeight = Type.body.lineHeight * (size / s.textScale)), color = Ui.c.text) }
            Spacer(Modifier.height(8.dp))
            Slider(size, { size = it }, Modifier.semantics { contentDescription = "Text size" }, valueRange = 0.85f..1.5f, steps = 12, onValueChangeFinished = { val x = Math.round(size * 20) / 20f; set { it.copy(textScale = x) } }, colors = SliderDefaults.colors(Ui.c.ink, Ui.c.ink, inactiveTrackColor = Ui.c.surface2))
        }
    }
    Section("Accessibility")
    Card {
        Toggle("Less movement", "Pages and buttons change without sliding or pulsing.", s.reduceMotion) { on -> set { it.copy(reduceMotion = on) } }; Line()
        Toggle("Feel taps", "A short vibration when something happens.", s.haptics) { on -> set { it.copy(haptics = on) } }; Line()
        Toggle("Show voice messages as text", "Writes down what was said under every voice message, where the phone can do it itself.", s.transcripts) { on -> set { it.copy(transcripts = on) } }
    }
}

@Composable
private fun StoragePart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val used by remember { a.dao.storageFlow() }.collectAsStateWithLifecycle(0L)
    var which by remember { mutableStateOf<Boolean?>(null) }
    var free by remember { mutableStateOf(false) }
    var look by remember { mutableStateOf<StoreLook?>(null) }
    val room = remember(used) { phoneFree(c) }
    Card {
        if (room != null) Room(used, room)
        Item("Photos, videos and files", "${size(c, used)}, encrypted on this phone", R.drawable.ic_image) { nav.go(Page.Gallery(null)) }; Line()
        Item("Free on this phone", if (room == null) "The phone does not say" else size(c, room), R.drawable.ic_storage); Line()
        Item("By chat", "Which chats take the most room", R.drawable.ic_chat_bubble, enabled = used > 0) { look = StoreLook.Chats }; Line()
        Item("Large files", "5 MB or more", R.drawable.ic_description, enabled = used > 0) { look = StoreLook.Files("Large files", null, BIG, 0) }; Line()
        Item("Forwarded often", "Sent on five times or more", R.drawable.ic_forward, enabled = used > 0) { look = StoreLook.Files("Forwarded often", null, 0, OFTEN) }; Line()
        Item("Free up space", "Takes videos and files older than 30 days off this phone. They can come back from another phone.", R.drawable.ic_delete, enabled = used > 0) { free = true }
    }
    look?.let { l -> StorageSheet(l, { look = it }) { look = null } }
    Section("Load by itself")
    fun words(x: Set<Int>) = KINDS.filter { it.second.any(x::contains) }.joinToString(", ") { it.first }.ifEmpty { "Nothing" }
    Card { Item("On Wi-Fi", words(s.autoWifi), R.drawable.ic_download) { which = true }; Line(); Item("On mobile data", words(s.autoMobile), R.drawable.ic_download) { which = false } }
    Say("Abroad, while the phone is roaming, only voice messages load by themselves.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Ui.c.text2)
    Section("Sending")
    Card { Toggle("Always send in HD", "Larger photos and sharper videos. They take longer and use more data. You can also choose HD for one sending, on the page before it goes.", s.bestQuality, icon = R.drawable.ic_hd) { on -> set { it.copy(bestQuality = on) } } }
    Section("Received photos and videos")
    val copy = app.relay.work.rememberMayCopy { set { it.copy(saveMedia = a.engine.now()) } }
    Card { Toggle("Save to the phone's gallery", "What arrives from now on is copied there. Other apps can read the copies, and they stay when a message is deleted. Never what can be viewed once or disappears, and nothing of hidden chats. Each chat can have its own choice.", s.saveMedia > 0, icon = R.drawable.ic_save) { on -> if (on) copy() else set { it.copy(saveMedia = 0) } } }
    Section("Choosing")
    OwnWindows()
    which?.let { wifi ->
        Sheet({ which = null }) {
            Say(if (wifi) "On Wi-Fi" else "On mobile data", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            val now = if (wifi) s.autoWifi else s.autoMobile
            KINDS.forEach { (n, kinds) -> Toggle(n, null, kinds.any(now::contains)) { on -> val next = if (on) now + kinds else now - kinds.toSet(); set { if (wifi) it.copy(autoWifi = next) else it.copy(autoMobile = next) } } }
        }
    }
    if (free) Ask("Free up space?", "Videos and files older than 30 days leave this phone. The messages stay, and a tap gets a file back from another phone of its chat. The service does not keep them: a file that everybody has removed is lost.", "Free up space", onNo = { free = false }) {
        free = false
        a.run {
            val before = engine.now() - 30 * 86_400_000L
            val all = engine.tx { bigFiles(before) }
            val gone = engine.media.free(all)
            say(if (all.isEmpty()) "There is nothing older than 30 days." else if (gone == 0L) ONLY_HERE else "${size(c, gone)} freed")
        }
    }
}

/** What the storage sheet shows. */
private sealed interface StoreLook {
    data object Chats : StoreLook
    data class Files(val title: String, val chat: String?, val least: Long, val forwards: Int) : StoreLook
}

private const val BIG = 5L * 1024 * 1024
private const val OFTEN = 5

/** Room left for the app's files, as Android counts it; null when it cannot tell. */
private const val ONLY_HERE = "Nobody else has these files yet, so they stay on this phone."
/** The room on this phone as one thread: whole as far as the files of the chats reach, dashed for what is free. The rows below say it in words. */
@Composable
private fun Room(used: Long, free: Long) {
    val dye = Ui.dye.solid; val c = Ui.c
    val share = (used / (used + free).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 24.dp)) {
        val y = size.height * 0.62f; val r = 7.dp.toPx(); val at = r + (size.width - 2 * r) * share
        thread(androidx.compose.ui.geometry.Offset(at, y), androidx.compose.ui.geometry.Offset(size.width, y), c.lineStrong, 2.dp.toPx(), effect = future())
        if (used > 0) thread(androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(at, y), dye, 4.dp.toPx())
        knot(androidx.compose.ui.geometry.Offset(at, y), dye, c.surface, r, open = used == 0L)
    }
}

internal fun phoneFree(c: android.content.Context): Long? = runCatching { android.os.StatFs(c.filesDir.path).availableBytes }.getOrNull()

/** Chats by the room they take, or files to choose and take off this phone. */
@Composable
private fun StorageSheet(l: StoreLook, go: (StoreLook) -> Unit, onClose: () -> Unit) = Sheet(onClose, own = true) {
    val a = LocalActs.current
    val c = LocalContext.current
    when (l) {
        StoreLook.Chats -> {
            val all by remember { a.dao.sizesFlow(false) }.collectAsStateWithLifecycle(null)
            val names = titles()
            Say("By chat", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            Say("Hidden chats are left out.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            val list = all
            if (list == null) Skeleton(4) else if (list.isEmpty()) Say("No files on this phone.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
            else LazyColumn(Modifier.weight(1f, false)) {
                items(list, { it.chat }) { x -> Item(names[x.chat] ?: "Chat", "${size(c, x.bytes)} · ${plural(x.count, "file")}", end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { go(StoreLook.Files(names[x.chat] ?: "Chat", x.chat, 0, 0)) } }
            }
        }
        is StoreLook.Files -> {
            val all by remember(l) { a.dao.heavyFlow(l.chat, l.least, l.forwards) }.collectAsStateWithLifecycle(null)
            var picked by remember(l) { mutableStateOf(emptySet<Long>()) }
            var ask by remember { mutableStateOf(false) }
            val list = all
            val chosen = list.orEmpty().filter { it.file.id in picked }
            Say(l.title, Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            if (l.chat == null) Say("Hidden chats are left out.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            if (list == null) Skeleton(4) else if (list.isEmpty()) Say("Nothing here.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
            else LazyColumn(Modifier.weight(1f, false)) {
                items(list, { it.file.id }) { x ->
                    val on = x.file.id in picked
                    Item(x.file.name.ifBlank { kindWord(x.file.kind) }, "${size(c, x.file.size)} · ${day(x.at)}", modifier = Modifier.semantics { selected = on }, end = { if (on) Glyph(R.drawable.ic_check_circle, tint = Ui.c.ink, label = "Chosen") }) {
                        picked = if (on) picked - x.file.id else picked + x.file.id
                    }
                }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Button(if (chosen.isEmpty()) "Choose files" else "Take ${plural(chosen.size, "file")} off this phone", Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty()) { ask = true }
            }
            if (ask) Ask("Take ${plural(chosen.size, "file")} off this phone?", "${size(c, chosen.sumOf { it.file.size })} becomes free. The messages stay; a tap gets a file back from another phone of its chat, while one still has it.", "Take off", onNo = { ask = false }) {
                ask = false
                val files = chosen.map { it.file }
                picked = emptySet()
                a.run { val gone = engine.media.free(files); say(if (gone == 0L) ONLY_HERE else "${size(c, gone)} freed") }
            }
        }
    }
}

private fun kindWord(k: Int) = when (k) { FileKind.IMAGE -> "Photo"; FileKind.VIDEO -> "Video"; FileKind.VOICE -> "Voice message"; FileKind.AUDIO -> "Sound"; FileKind.STICKER -> "Sticker"; else -> "File" }

private val KINDS = listOf("Photos" to listOf(FileKind.IMAGE, FileKind.STICKER), "Voice messages" to listOf(FileKind.VOICE), "Videos" to listOf(FileKind.VIDEO), "Music and files" to listOf(FileKind.AUDIO, FileKind.FILE))

@Composable
private fun AboutPart() {
    val a = LocalActs.current
    val c = LocalContext.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    var parts by remember { mutableStateOf(false) }
    var record by remember { mutableStateOf(false) }
    val info by produceState<String?>(null) { value = runCatching { a.engine.net().info().let { "Version ${it.version}, files up to ${size(c, it.maxBlob)}" } }.getOrNull() }
    Card {
        Item(stringResource(R.string.app_name), "Version ${remember { c.packageManager.getPackageInfo(c.packageName, 0).let { "${it.versionName}, build ${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(it)}" } }}", R.drawable.mark); Line()
        Item("The service", listOfNotNull("Always on, nobody has to run anything for it.", info).joinToString("\n"), R.drawable.ic_dns); Line()
        Item("Encryption", "Signal protocol with post-quantum key agreement (PQXDH) and a new key for every message. Files: AES-256-GCM. Calls: DTLS-SRTP with keys sent through the encrypted chat.", R.drawable.ic_key); Line()
        Item("Open-source parts", "Who wrote what this app is built from", R.drawable.ic_description) { parts = true }; Line()
        Item("What went wrong", "A record of errors without names or texts, to read and pass on", R.drawable.ic_error) { record = true }
    }
    if (record) EventRecord { record = false }
    Say("The service sees which accounts exchange data, when, how much, and from which internet address. It cannot read messages, files, names of groups or calls.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    Say(RECORDABLE, Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    if (parts) Sheet({ parts = false }, full = true, own = true) {
        Say("Open-source parts", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        val text = remember { c.assets.open("licences.txt").use { it.readBytes().decodeToString() } }
        LazyColumn(contentPadding = PaddingValues(20.dp)) { item { Say(text, Type.bodySmall, color = Ui.c.text2) } }
    }
}

/** Something that keeps the app from working as it should, with the way to fix it. */
@Composable
fun NoticeCard(text: String, action: String, onClick: () -> Unit) = androidx.compose.foundation.layout.BoxWithConstraints {
    val big = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f || maxWidth < 330.dp // beside the button the words would have no room and stand in a narrow column
    Column(Modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface2).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Glyph(R.drawable.ic_error, tint = Ui.c.warn)
            Say(text, Type.bodySmall, Modifier.weight(1f))
            if (!big) Button(action, kind = Btn.TEXT, small = true, onClick = onClick)
        }
        if (big) Button(action, Modifier.align(Alignment.End), kind = Btn.TEXT, small = true, onClick = onClick)
    }
}

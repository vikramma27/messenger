package app.relay.ui

import app.relay.core.showsAny
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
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
import app.relay.work.Rings
import app.relay.work.Tone
import app.relay.work.tone

@Composable
fun SettingsPage(section: String) {
    val nav = LocalNav.current
    val a = LocalActs.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val online by a.engine.online.collectAsStateWithLifecycle()
    fun set(f: (Settings) -> Settings) { a.run { engine.save(f) } }
    val title = when (section) { "privacy" -> "Privacy"; "chats" -> "Chats"; "notifications" -> "Notifications"; "calls" -> "Calls"; "recording" -> "Recording calls"; "volume" -> "Volume"; "delivery" -> "Connection"; "assistant" -> "Assistant"; "look" -> "Text size and look"; "storage" -> "Storage and data"; "about" -> "About"; "update" -> "New versions"; else -> "Settings" }
    val sign = when (section) { "privacy" -> R.drawable.ic_shield_person; "chats" -> R.drawable.ic_chat_bubble; "notifications" -> if (s.notify) R.drawable.ic_notifications else R.drawable.ic_notifications_off; "calls" -> R.drawable.ic_call; "recording" -> R.drawable.ic_record; "volume" -> R.drawable.ic_volume_up; "delivery" -> if (online == Online.OFF) R.drawable.ic_wifi_off else R.drawable.ic_sync; "assistant" -> R.drawable.ic_assist; "look" -> R.drawable.ic_access; "storage" -> R.drawable.ic_storage; "about" -> R.drawable.ic_info; "update" -> R.drawable.ic_download; else -> R.drawable.ic_settings }
    val cloth = rememberCloth(); val dye = Ui.c.dyes[4]
    // What is switched off here is said by the sign in the cloth, too: a wave runs through it, and another one is woven in.
    val known = remember { intArrayOf(sign) }; LaunchedEffect(sign) { if (known[0] != sign) { known[0] = sign; cloth.pluck() } }
    PlaceStage(title, dye, Figure.Icon(sign), cloth = cloth, onBack = { nav.back() }, woven = true) {
        Threaded(cloth, dye.solid, inside = PaddingValues(top = HEM_ROOM, bottom = 32.dp), gap = 12.dp) {
            when (section) {
                "privacy" -> PrivacyPart(s, { set(it) })
                "chats" -> ChatsPart(s, { set(it) })
                "notifications" -> NotificationsPart(s, { set(it) })
                "calls" -> CallsPart(s, { set(it) })
                "recording" -> RecordPart(s, { set(it) })
                "volume" -> VolumePart(s)
                "delivery" -> DeliveryPart(s, { set(it) })
                "assistant" -> AssistantPart(s, { set(it) })
                "look" -> LookPart(s, { set(it) })
                "storage" -> StoragePart(s, { set(it) })
                "about" -> AboutPart()
                "update" -> UpdatePart(s) { set(it) }
                else -> Overview(s, { set(it) })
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
        val handle = "@${m.handle}"; val measure = rememberTextMeasurer(); val here = LocalDensity.current; val plain = Type.bodySmall
        val long = remember(handle, here, plain) { with(here) { measure.measure(handle, plain, maxLines = 1, softWrap = false).size.width.toDp() } }
        val words = @Composable { at: Modifier -> Column(at) { Say(m.name, Type.title, color = ink, lines = 2); Whole(handle, plain, color = ink); Say("${Ui.dye.name} thread", plain, color = ink, lines = 2) } }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp).tied().clip(Shape.l).cloth(Ui.dye.cloth).clickable(onClickLabel = "Change your profile") { nav.go(Page.Profile) }.padding(20.dp)) {
            // A handle is one word: where it has no room between the face and the pencil, these two stand above and the words take the whole card.
            if (long < maxWidth - 64.dp - 24.dp - 32.dp) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Avatar(m.id, m.name, m.picture, 64.dp); words(Modifier.weight(1f)); Glyph(R.drawable.ic_edit, tint = ink) }
            else Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Avatar(m.id, m.name, m.picture, 64.dp); Glyph(R.drawable.ic_edit, tint = ink) }
                words(Modifier.fillMaxWidth())
            }
        }
    } }
    var q by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }; SettingsSearch(q, s.vaultHidden) { q = it }; if (q.isNotBlank()) return
    Segment(listOf("Day", "Night", "Device"), when (s.theme) { Theme.LIGHT -> 0; Theme.SYSTEM -> 2; else -> 1 }, Modifier.padding(horizontal = 16.dp).tied(at = Dp.Unspecified)) { i -> if (i != 1 || s.theme != Theme.BLACK) listOf(Theme.LIGHT, Theme.DARK, Theme.SYSTEM)[i].let { t -> light(t) { set { it.copy(theme = t) } } } }
    Card {
        Item("Text size and look", if (s.textScale == 1f) "Letters, colours, wallpaper, movement" else "${(s.textScale * 100).toInt()} % text size", R.drawable.ic_access, onClick = go("look")); Line()
        Item("Chats", "Voice as text, suggested words, stickers, disappearing messages", R.drawable.ic_chat_bubble, onClick = go("chats")); Line()
        Item("Notifications and sounds", if (!s.notify) "Off" else when (s.preview) { Preview.ALL -> "Show who and what"; Preview.NAME -> "Show who, not what"; else -> "Show nothing" }, R.drawable.ic_notifications, onClick = go("notifications")); Line()
        Item("Calls", if (s.relayCalls) "Your internet address stays hidden" else "Straight from phone to phone", R.drawable.ic_call, onClick = go("calls"))
    }
    Card {
        Item("Privacy", "Receipts, last seen, app lock, maps, links", R.drawable.ic_shield_person, onClick = go("privacy")); Line()
        if (!s.vaultHidden) { Item("Vault", "Photos, documents and notes behind a PIN", R.drawable.ic_key) { nav.go(Page.Vault) }; Line() }
        val keyed by androidx.compose.runtime.produceState(false, s.backupLast, s.attic) { value = a.engine.account.recoveryKey() != null }
        val health = app.relay.work.Backups.health(s, keyed, System.currentTimeMillis())
        Item("Backup and recovery", backupLine(health, app.relay.work.Backups.last(s), c, place = s.atticPlace), R.drawable.ic_backup, danger = health != null) { nav.go(Page.Backup) }; Line()
        Item("Devices", "Use your account on a second phone or tablet", R.drawable.ic_devices) { nav.go(Page.Devices) }; Line()
        Item("Silent SOS", if (app.relay.work.Sos.setup.collectAsStateWithLifecycle().value?.people.isNullOrEmpty()) "Call people you choose for help, without a sound" else "Ready", R.drawable.ic_error) { nav.go(Page.Sos()) }
    }
    Card {
        Item("Scheduled messages", if (later.isEmpty()) "Nothing waits" else if (later.size == 1) "1 waits to be sent" else "${later.size} wait to be sent", R.drawable.ic_later) { nav.go(Page.Waiting(null)) }; Line()
        Item("Worlds", "The atlas of history, gravity, a small garden, shapes of sound", R.drawable.ic_map) { nav.go(Page.Worlds) }; Line()
        Item("Your walk", "Steps, distance and calories, only on this phone", R.drawable.ic_steps) { nav.go(Page.Walk) }; Line()
        Item("Assistant", if (s.ai) "On, runs on this phone" else "Off", R.drawable.ic_assist, onClick = go("assistant")); Line()
        Item("Storage and data", null, R.drawable.ic_storage, onClick = go("storage")); Line()
        Item("Connection", if (online == Online.ON) "Connected" else "Not connected", R.drawable.ic_sync, onClick = go("delivery")); Line()
        val newest by a.graph.updates.state.collectAsStateWithLifecycle()
        Item("New versions", newest.version?.let { "Version ${it.version} is there" } ?: if (s.updateCheck) "The app looks for them by itself" else "Only when you look", R.drawable.ic_download, onClick = go("update")); Line()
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
        Toggle("Read receipts", "Contacts see when you have read a message, played a voice message, or opened or wiped away a reminder of theirs. Without it you do not see theirs either.", s.readReceipts) { on -> set { it.copy(readReceipts = on) } }; Line()
        SightRow(s, set); Line()
        Toggle("On another call", if (s.showsAny) "Contacts who see when you are online see it while you speak on the phone or in another app. Never with whom, and never in which app. Whoever you put on hold for it is told in any case." else "Goes together with “Online and last seen”.", s.showsAny && s.inCall, enabled = s.showsAny) { on -> set { it.copy(inCall = on) } }; Line()
        Toggle("Typing", "Shows the others when you write, and you when they do.", s.typing) { on -> set { it.copy(typing = on) } }; Line()
        FacesForAll(remember { a.engine.faces.ruleFlow() }.collectAsStateWithLifecycle(app.relay.core.FaceRule()).value)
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
    Card { Item("Blocked", if (blocked.isEmpty()) "Nobody" else "${blocked.size}", R.drawable.ic_block) { list = true } }
    Card { Item("Delete my account", "Removes it from the service and everything from this phone.", R.drawable.ic_delete, danger = true) { end = true } }

    if (after) Sheet({ after = false }) { Say("Lock after", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)); LOCKS.forEach { (t, n) -> Choice(n, null, s.lockAfter == t) { after = false; set { it.copy(lockAfter = t) } } } }
    if (list) Sheet({ list = false }) {
        Say("Blocked", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        blocked.forEach { p -> PersonRow(p, { Button("Unblock", kind = Btn.TEXT, small = true) { a.run { chats.block(p.id, false) } } }) { list = false; nav.go(Page.Info(p.id)) } }
        if (blocked.isEmpty()) Say("Nobody is blocked. To block somebody, open their chat, touch the name at the top and choose Block.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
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
    val place = remember { a.engine.settings.value.atticPlace }
    val two = remember { a.engine.settings.value.run { atticBeside && place.isNotEmpty() } }
    var stuck by remember { mutableStateOf<String?>(null) }
    /** [leave]: the copy in the person's Drive could not be removed, and they said to go on all the same. */
    fun go(leave: Boolean) { busy = true; stuck = null; a.run {
        try {
            if (cloud && !leave) try { eraseCloud(a, lost = true) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) { stuck = explain(x); return@run }
            engine.account.deleteAccount(); graph.reset()
        } finally { busy = false }
    } }
    stuck?.let { why -> Ask("The copy in your ${cloudName(place)} is still there", if (place.isNotEmpty()) "$why You can go on and remove it yourself: delete the folder $name there. Without your code nobody can read it." else "$why You can go on and remove it yourself: on Google Drive's page in a browser, open Settings, then Manage apps, and delete the hidden data of $name. Without your code nobody can read it.", "Delete the account anyway", onNo = { stuck = null }) { go(true) } }
    Sheet({ if (!busy) onClose() }) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("Delete your account?", Type.title)
            Say("Your name, devices and waiting messages are deleted from the service. Chats, files, the vault and keys are deleted from this phone. Contacts keep what you sent them. ${if (cloud) "The copy in your ${cloudName(place)} is deleted, too${if (two) ", and the chats in your Google Drive" else ""}. " else ""}Nobody can undo this, not even with a backup file on the service's old account.", Type.body, color = Ui.c.text2)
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
    Section("Reading and listening")
    Card {
        Toggle("Show voice messages as text", "Writes down what was said under every voice message, where the phone can do it itself.", s.transcripts, icon = R.drawable.ic_text_fields) { on -> set { it.copy(transcripts = on) } }; Line()
        val nav = LocalNav.current; Item("Suggested words", if (s.aiReplies) "What you usually write, offered at its time. Needs no assistant and no download." else "Off", R.drawable.ic_lightbulb) { nav.go(Page.Learned) }
    }
    Section("Writing")
    Card {
        Toggle("Swipe messages", "To the right: answer it. To the left: send it on to somebody.", s.swipeReply, icon = R.drawable.ic_reply) { on -> set { it.copy(swipeReply = on) } }; Line()
        Toggle("Suggest stickers", "While a short word such as \"ok\" stands in the field, stickers that say the same lie above it. The words stay on this phone.", s.stickerHints, icon = R.drawable.ic_sticker) { on -> set { it.copy(stickerHints = on) } }; Line()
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
    Card {
        Toggle("Notifications", "Messages, missed calls, game turns and reminders.", s.notify, icon = R.drawable.ic_notifications) { on -> set { it.copy(notify = on) } }; Line()
        Item("Volume", volumeLine(s), R.drawable.ic_volume_up, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Settings("volume")) }
    }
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
            listOf(Notifier.MESSAGES to "Messages", Notifier.GROUPS to "Groups", Notifier.CALLS to "Calls", Notifier.GAMES to "Game turns", Notifier.REMIND to "Reminders", Rings.CHANNEL to "Reminders from chats", app.relay.work.Sos.CHANNEL to "SOS from others").forEachIndexed { i, (kind, n) ->
                if (i > 0) Line()
                Item(n, end = { Glyph(R.drawable.ic_open_in_new, size = 18.dp, tint = Ui.c.text3) }) { Rings.channel(c); runCatching { c.startActivity(Intent(ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, c.packageName).putExtra(EXTRA_CHANNEL_ID, Notifier.channel(kind, s))) }.onFailure { access.openNotifications() } }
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
    Card {
        Item("Ringtone", Tone.title(c, s.ringTone, true), R.drawable.ic_music_note, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Sounds(Notifier.CALLS)) }; Line()
        Item("Volume", "Ringing and the voices in a call", R.drawable.ic_volume_up, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Settings("volume")) }
    }
    Say("Up to ${app.relay.calls.Calls.PEOPLE} people can talk in one call, up to ${app.relay.calls.Calls.VIDEO_PEOPLE} with video; ${app.relay.calls.Calls.OLD_PEOPLE} and ${app.relay.calls.Calls.OLD_VIDEO} while somebody in it has an older version of the app. Every phone sends its sound and picture to each of the others, so nobody in between can listen.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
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
    var took by remember { mutableStateOf<Long?>(null) } // milliseconds, over and back
    var busy by remember { mutableStateOf(false) }
    val run = rememberErrand(busy && online == Online.ON)
    // An answer from before says nothing about a connection that is gone.
    LaunchedEffect(online) { if (online != Online.ON && took != null) { took = null; result = null } }
    Card {
        // Whole, dashed or torn: the thread between this phone and the service, and at this end what still waits.
        TwoEnds(when (online) { Online.ON -> Ends(knot = true); Online.CONNECTING -> Ends(dashed = true); Online.OFF -> Ends(gap = Gap.MIDDLE) }, "This phone", "The service",
            when (online) { Online.ON -> "This phone is connected to the service."; Online.CONNECTING -> "This phone looks for the service."; Online.OFF -> "This phone has no connection to the service." } + if (waiting > 0) " ${plural(waiting, "message waits", "messages wait")} at this end." else "",
            Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 12.dp), house = R.drawable.ic_dns, waiting = waiting, run = run, over = took?.takeIf { online == Online.ON }?.let { "$it ms" })
        Line()
        Item(when (online) { Online.ON -> "Connected"; Online.CONNECTING -> "Connecting…"; Online.OFF -> "Not connected" }, me?.server?.host, if (online == Online.ON) R.drawable.ic_check_circle else R.drawable.ic_wifi_off)
        if (waiting > 0) { Line(); Item(if (waiting == 1) "1 message is waiting" else "$waiting messages are waiting", "They leave by themselves as soon as there is a connection.", R.drawable.ic_schedule) }
        Line()
        // It stands right under the thread, which swings while the question is on its way.
        Item("Test the connection", result ?: "How long an answer takes", R.drawable.ic_speed, enabled = !busy, end = { if (busy) Spinner() }) {
            busy = true; took = null
            a.run { try { val t = System.nanoTime(); val i = engine.net().info(); val ms = (System.nanoTime() - t) / 1_000_000; took = ms; result = "${i.name} answered in $ms ms" + if (engine.online.value == Online.ON) ". Messages arrive at once." else ". Waiting for the message line." } catch (x: Exception) { result = explain(x) } finally { busy = false } }
        }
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
    Say(if (google) "Google only wakes this phone. The app then fetches everything itself from the service: Google never gets a message, a name or a number."
        else "This app uses no push service of any company now. That keeps who writes to whom, and when, between you and the service.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    MakerHelp()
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
            Strung(size, { size = it }, "Text size", range = 0.85f..1.5f, steps = 12, said = { "${Math.round(it * 100)} percent" }) { val x = Math.round(size * 20) / 20f; set { it.copy(textScale = x) } }
        }
    }
    Section("Accessibility")
    Card {
        Toggle("Less movement", "Pages and buttons change without sliding or pulsing.", s.reduceMotion) { on -> set { it.copy(reduceMotion = on) } }; Line()
        Toggle("Feel taps", "A short vibration when something happens.", s.haptics) { on -> set { it.copy(haptics = on) } }
        if (Rig.quiet(LocalContext.current)) { Line(); Toggle("Less noise in voice messages", "This phone filters the noise around you while it records. Only the filtered recording exists.", s.lessNoise) { on -> set { it.copy(lessNoise = on) } } }
    }
}

@Composable
private fun StoragePart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val a = LocalActs.current
    var which by remember { mutableStateOf<Boolean?>(null) }
    RoomPart(s, set)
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
}

private val KINDS = listOf("Photos" to listOf(FileKind.IMAGE, FileKind.STICKER), "Voice messages" to listOf(FileKind.VOICE), "Videos" to listOf(FileKind.VIDEO), "Music and files" to listOf(FileKind.AUDIO, FileKind.FILE))

@Composable
private fun AboutPart() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    var parts by remember { mutableStateOf(false) }
    var record by remember { mutableStateOf(false) }
    val info by produceState<String?>(null) { value = runCatching { a.engine.net().info().let { "Version ${it.version}. It passes on files of up to ${size(c, it.maxBlob)}; larger ones go straight from phone to phone." } }.getOrNull() }
    Card {
        NameOnCloth(stringResource(R.string.app_name), "Version ${remember { c.packageManager.getPackageInfo(c.packageName, 0).let { "${it.versionName}, build ${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(it)}" } }}")
    }
    SeesAndNot() // what most people come here for
    Card {
        Item("What is new", "The newest things, and where to find them", R.drawable.ic_auto_stories) { nav.go(Page.New) }; Line()
        Item("The service", listOfNotNull("Always on, nobody has to run anything for it.", info).joinToString("\n"), R.drawable.ic_dns); Line()
        Item("Encryption", "Signal protocol with post-quantum key agreement (PQXDH) and a new key for every message. Files: AES-256-GCM. Calls: DTLS-SRTP with keys sent through the encrypted chat.", R.drawable.ic_key); Line()
        Item("Open-source parts", "Who wrote what this app is built from", R.drawable.ic_description) { parts = true }; Line()
        Item("What went wrong", "A record of errors without names or texts, to read and pass on", R.drawable.ic_error) { record = true }
    }
    if (record) EventRecord { record = false }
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

/** The name of the app on a piece of its cloth, and its version on a tag that hangs from the hem. */
@Composable
private fun NameOnCloth(name: String, version: String) = Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
    val dye = Ui.dye; val hem = 14.dp
    Box(Modifier.fillMaxWidth().cloth(dye.cloth).drawBehind {
        val y = size.height - 7.dp.toPx(); drawLine(dye.onCloth.copy(alpha = 0.6f), Offset(0f, y), Offset(size.width, y), 1.6.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx())))
    }.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 26.dp), Alignment.Center) { Whole(name, Type.display.copy(textAlign = TextAlign.Center), color = dye.onCloth) }
    PaperTag(hem + 8.dp, Modifier.offset(y = -7.dp).padding(horizontal = 16.dp)) { Say(version, Type.titleSmall, align = TextAlign.Center) }
    Spacer(Modifier.height(6.dp))
}

/** What the service sees and what it cannot read, side by side; one below the other where that is too narrow for the words. */
@Composable
private fun SeesAndNot() {
    val c = Ui.c
    @Composable fun part(title: String, icon: Int, all: List<String>, sees: Boolean, m: Modifier) = Column(m.clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(horizontal = 14.dp, vertical = 16.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(icon, size = 20.dp, tint = if (sees) c.text2 else Ui.dye.solid); Say(title, Type.titleSmall, Modifier.semantics { heading() }) }
        val ink = if (sees) c.text2 else Ui.dye.solid
        all.forEach { w -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val line = lineHigh(Type.bodySmall)
            Canvas(Modifier.size(12.dp, line)) { knot(center, ink, c.surface, 4.5.dp.toPx(), open = sees, ring = 1.8.dp.toPx()) }
            Say(w, Type.bodySmall, color = c.text2)
        } }
    }
    val one: @Composable (Modifier) -> Unit = { part("The service sees", R.drawable.ic_visibility, listOf("Which accounts exchange data", "When, and how much", "From which internet address"), true, it) }
    val two: @Composable (Modifier) -> Unit = { part("It cannot read", R.drawable.ic_visibility_off, listOf("Messages", "Files", "Names of groups", "Calls"), false, it) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (maxWidth < 340.dp * LocalDensity.current.fontScale.coerceAtLeast(1f).let { if (it > 1.1f) 1.6f else 1f }) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { one(Modifier.fillMaxWidth()); two(Modifier.fillMaxWidth()) }
        else Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) { one(Modifier.weight(1f).fillMaxHeight()); two(Modifier.weight(1f).fillMaxHeight()) }
    }
}

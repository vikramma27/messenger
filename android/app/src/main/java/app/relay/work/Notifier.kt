package app.relay.work

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import app.relay.ui.PATCH_WORDS
import app.relay.ui.minuteWords
import app.relay.ui.wokenNote
import app.relay.ui.wokenTitle
import app.relay.Graph
import app.relay.MainActivity
import app.relay.R
import app.relay.calls.CallBack
import app.relay.core.Chained
import app.relay.core.ChainItem
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Engine
import app.relay.core.Event
import app.relay.core.Kv
import app.relay.core.json
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Message
import app.relay.core.Preview
import app.relay.core.Seen
import app.relay.core.Settings
import app.relay.core.Trouble
import app.relay.core.WakeUp
import app.relay.core.Answer
import app.relay.core.Told
import app.relay.core.Woken
import app.relay.core.Yes
import app.relay.core.mayAgain
import app.relay.ui.nudgedNote
import app.relay.ui.nudgedTitle
import app.relay.core.ShareChat
import app.relay.graph
import app.relay.ui.decode
import app.relay.ui.explain
import app.relay.ui.gameName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import app.relay.ui.preview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.relay.core.Bond
import app.relay.ui.Day
import app.relay.ui.Looks
import app.relay.ui.Night
import app.relay.ui.face
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Everything the app says while it is not on screen. By default nothing private shows on a locked phone. */
class Notifier(private val graph: Graph) {
    private val app = graph.app
    private val manager = NotificationManagerCompat.from(app)

    /** The settings the channels were last made for. */
    @Volatile private var known = Settings()

    private fun made(id: String, name: String, about: String, importance: Int, change: NotificationChannel.() -> Unit = {}) =
        NotificationChannel(id, name, importance).apply { description = about; lockscreenVisibility = Notification.VISIBILITY_PRIVATE; change() }

    init {
        // Those with a sound may stand there already under a later address, see [voiced]: the first one would be a second one of the same name.
        val there = manager.notificationChannels.map { it.id }
        manager.createNotificationChannels(listOf(GAMES, MISSED, REMIND).filter { k -> there.none { it.startsWith("$k.") } }.map { first(it, it) } + listOf(
            made(QUIET, "Reactions and requests", "Reactions, contact requests and new status of favourites", NotificationManager.IMPORTANCE_LOW),
            made(CALLS, "Incoming calls", "Rings when somebody calls", NotificationManager.IMPORTANCE_HIGH) { setSound(null, null); enableVibration(false) }, // the app rings itself, so that answering stops it at once
            made(ONGOING, "Ongoing calls", "Shown during a call", NotificationManager.IMPORTANCE_LOW),
            made(CONNECTION, "Connection", "Keeps messages arriving. You can hide this one.", NotificationManager.IMPORTANCE_MIN) { setShowBadge(false) },
        ))
    }

    /** A channel with a sound as it is at first, under the address [id]. */
    private fun first(kind: String, id: String): NotificationChannel = when (kind) {
        GAMES -> made(id, "Games", "When it is your turn", NotificationManager.IMPORTANCE_DEFAULT) { setSound(Uri.parse("android.resource://${app.packageName}/raw/turn"), talk) }
        MISSED -> made(id, "Missed calls", "Calls you did not answer", NotificationManager.IMPORTANCE_DEFAULT)
        REMIND -> made(id, "Reminders", "Reminders you set for messages", NotificationManager.IMPORTANCE_HIGH)
        Rings.CHANNEL -> made(id, "Reminders from chats", "What people in your chats remind you of, at the time they chose", NotificationManager.IMPORTANCE_HIGH) { enableVibration(true) }
        GROUPS -> made(id, "Groups", "New messages in groups", NotificationManager.IMPORTANCE_HIGH)
        else -> made(id, "Messages", "New messages from your contacts", NotificationManager.IMPORTANCE_HIGH)
    }

    /** What the person has set for [old] in Android's own settings goes along. */
    private fun NotificationChannel.like(old: NotificationChannel) {
        importance = old.importance; lockscreenVisibility = old.lockscreenVisibility
        vibrationPattern = old.vibrationPattern; enableVibration(old.shouldVibrate())
        enableLights(old.shouldShowLights()); lightColor = old.lightColor
        setShowBadge(old.canShowBadge())
    }

    /** Gives a channel [sound] at the loudness of the settings. A copy that cannot be made leaves the place to one of the app's own voice. */
    private fun NotificationChannel.sounds(sound: Uri?, s: Settings) {
        val soft = Softer.at(app, sound, s.messageLoud)
        setSound(if (Softer.ready(app, soft)) soft else Softer.at(app, Tone.uri(app, Voice.LOOM.key, false), s.messageLoud).also { Softer.ready(app, it) }, talk)
    }

    /**
     * The channel of one kind of notification. Android never changes the sound of a channel, so each new sound and each new loudness gets a new one.
     * What the person has set for the old one goes along: also another sound, as long as they choose none in the app.
     */
    @Synchronized private fun voiced(kind: String, s: Settings) {
        val id = channel(kind, s)
        if (manager.getNotificationChannel(id) != null) return
        val all = manager.notificationChannels.filter { it.id == kind || it.id.startsWith("$kind.") }
        val old = all.firstOrNull { it.spoken == null }
        val base = channel(kind, s.copy(loudRound = 0)); val new = first(kind, id)
        val sound = when {
            (kind == MESSAGES || kind == GROUPS) && (old == null || old.id != base && !old.id.startsWith("$base.")) -> Tone.uri(app, s.tone(kind).takeIf { Tone.readable(app, it) } ?: Voice.LOOM.key, false)
            old != null -> Softer.source(old.sound)
            else -> new.sound
        }
        if (old != null) new.like(old)
        new.sounds(sound, s)
        manager.createNotificationChannel(new)
        // From Android 11 on the person can set a single conversation apart: that is a channel of its own below the old one, and it would go with it.
        if (old != null && Build.VERSION.SDK_INT >= 30) for (x in all) { val chat = x.spoken ?: continue
            if (x.parentChannelId == old.id) manager.createNotificationChannel(made("$id : $chat", x.name.toString(), x.description.orEmpty(), x.importance) { like(x); setConversationId(id, chat); sounds(if (x.sound == old.sound) sound else Softer.source(x.sound), s) }) }
        all.forEach { manager.deleteNotificationChannel(it.id) }
    }

    /** The conversation Android made this channel for. */
    private val NotificationChannel.spoken get() = if (Build.VERSION.SDK_INT >= 30) conversationId else null

    /** All channels with a sound, as the settings want them now. The one of the reminders from chats is made when it is first needed. */
    private fun voiced(s: Settings) {
        listOf(MESSAGES, GROUPS, GAMES, MISSED, REMIND).forEach { voiced(it, s) }
        if (manager.notificationChannels.any { it.id == Rings.CHANNEL || it.id.startsWith("${Rings.CHANNEL}.") }) voiced(Rings.CHANNEL, s)
        known = s
        val used = manager.notificationChannels.map { it.sound }
        used.forEach { Softer.lend(app, it) }; Softer.tidy(app, used)
    }

    /** The channel of the reminders that people in chats set for each other. */
    fun reminds() = voiced(Rings.CHANNEL, known)

    /** The sound of a kind as Android has it, at its full loudness: the person may have chosen another one there. */
    fun sound(kind: String, s: Settings): Uri? = manager.getNotificationChannel(channel(kind, s)).let { if (it == null) Tone.uri(app, s.tone(kind), false) else Softer.source(it.sound) }

    /**
     * Notifications at another loudness: first the quieter copies, then the choice, so that nothing changes when they cannot be made (no room, or a sound
     * this app may not read). Says what is in the way, or null.
     */
    suspend fun loud(e: Engine, percent: Int): String? = withContext(Dispatchers.IO) {
        val s = e.settings.value
        if (percent == s.messageLoud) return@withContext null
        for (k in listOf(MESSAGES, GROUPS)) if (!Softer.ready(app, Softer.at(app, sound(k, s), percent)))
            return@withContext if (Softer.ready(app, Softer.at(app, Tone.uri(app, Voice.LOOM.key, false), percent))) "The sound for ${if (k == GROUPS) "groups" else "messages"} cannot be made quieter. Choose another one under Sounds."
            else "There is no room on this phone for a quieter sound."
        ensureActive() // the bead was moved on meanwhile
        e.save { it.copy(messageLoud = percent, loudRound = it.loudRound + 1) }
        voiced(e.settings.value)
        null
    }

    /** The phone's own sound was changed after a quieter copy was made of it: a new copy, and new channels for it. */
    private suspend fun fresh(e: Engine) {
        val s = e.settings.value
        if (s.messageLoud >= 100 || manager.notificationChannels.none { Softer.isCopy(it.sound) && Softer.source(it.sound) == android.provider.Settings.System.DEFAULT_NOTIFICATION_URI && it.sound != Softer.at(app, Softer.source(it.sound), s.messageLoud) }) return
        e.save { it.copy(loudRound = it.loudRound + 1) }; voiced(e.settings.value)
    }

    /** A sound that was picked and then deleted from the phone would leave messages silent: the app's own takes its place, and the person is told. */
    suspend fun lost(e: Engine, chat: Chat? = null) = withContext(Dispatchers.IO) {
        for (k in listOf(MESSAGES, GROUPS, CALLS)) if (Tone.gone(app, e.settings.value.tone(k))) {
            e.save { it.withTone(k, Voice.LOOM.key) }
            if (k != CALLS) voiced(k, e.settings.value)
            graph.words.tryEmit("The sound you chose for ${when (k) { CALLS -> "calls"; GROUPS -> "groups"; else -> "messages" }} is no longer on this phone. ${Voice.LOOM.title} plays instead.")
        }
        for (c in chat?.let(::listOf) ?: e.tx { chats() }) if (Tone.gone(app, c.tone)) e.chats.change(c.id) { it.copy(tone = Voice.LOOM.key, toneRound = it.toneRound + 1) }
        fresh(e)
    }

    /** Whether Android's own settings have the last word: another sound, or no sound at all. */
    fun changed(kind: String, s: Settings): Boolean {
        val c = manager.getNotificationChannel(channel(kind, s)) ?: return false
        if (kind == CALLS) return c.importance < NotificationManager.IMPORTANCE_HIGH
        val want = Tone.uri(app, s.tone(kind), false)
        return Softer.source(c.sound) != want && Tone.readable(app, s.tone(kind)) || want != null && c.importance < NotificationManager.IMPORTANCE_DEFAULT
    }

    /**
     * The channel of a chat with a sound of its own, made when it is first needed. Android keeps a channel's sound, so a new
     * sound makes a new channel; vibration and importance chosen in Android for the old one go along.
     */
    private fun own(chat: Chat, s: Settings): String {
        val round = "$CHAT${chat.id}.${chat.toneRound}"; val id = if (s.loudRound == 0) round else "$round.${s.loudRound}"
        if (manager.getNotificationChannel(id) != null) return id
        val kind = if (chat.kind == ChatKind.GROUP) GROUPS else MESSAGES
        val old = manager.notificationChannels.filter { it.id.startsWith("$CHAT${chat.id}.") }
        val base = old.firstOrNull() ?: manager.getNotificationChannel(channel(kind, s))
        manager.createNotificationChannel(NotificationChannel(id, if (chat.kind == ChatKind.GROUP) "Group with its own sound" else "Chat with its own sound", base?.importance ?: NotificationManager.IMPORTANCE_HIGH).apply {
            description = "A chat for which you chose a sound"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            base?.let { like(it) }
            sounds(old.firstOrNull { it.id == round || it.id.startsWith("$round.") }.let { if (it == null) Tone.uri(app, chat.tone.takeIf { t -> Tone.readable(app, t) } ?: Voice.LOOM.key, false) else Softer.source(it.sound) }, s)
            if (Build.VERSION.SDK_INT >= 30) setConversationId(channel(kind, s), chat.id)
        })
        old.forEach { manager.deleteNotificationChannel(it.id) }
        return id
    }

    /** The channel a chat's messages are shown in now. */
    fun channelOf(chat: Chat, s: Settings): String = if (chat.tone.isNotEmpty() && !chat.locked) own(chat, s) else (if (chat.kind == ChatKind.GROUP) GROUPS else MESSAGES).let { voiced(it, s); channel(it, s) }

    /** Takes away the own channel of a chat that has none any more. */
    fun dropOwn(chat: String) = manager.notificationChannels.filter { it.id.startsWith("$CHAT$chat.") }.forEach { manager.deleteNotificationChannel(it.id) }

    fun start(e: Engine) {
        known = e.settings.value
        graph.scope.launch(Dispatchers.IO) { e.settings.map { Triple(it.messageRound, it.groupRound, it.loudRound) }.distinctUntilChanged().collect { voiced(e.settings.value) } }
        // One event that cannot be shown must not end all notifications after it.
        graph.scope.launch { e.events.collect { try { handle(e, it) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) { x.printStackTrace() } } }
        graph.scope.launch { lost(e) }
        graph.scope.launch { left(e) }
        graph.scope.launch { e.open.collect { it?.let(::clear) } }
        graph.scope.launch { e.beside.collect { it?.let(::clear) } }
        graph.scope.launch { combine(e.dao.seenFlow(), e.me.map { it?.id }.distinctUntilChanged()) { all, _ -> all }.collect { forget(e, it); way(e) } }
        graph.scope.launch { e.dao.shareFlow(SHARED).distinctUntilChanged().collect { offer(e, it) } }
        graph.scope.launch { PlaceService.resume(app) }
        // A notification goes when its reason has gone, wherever that happened: in the app, on the other phone, or by the clock.
        graph.scope.launch { only("a-", e.dao.bondFlow(Bond.ASKING).map { all -> all.map { it.id } }) }
        graph.scope.launch { only("s-", e.dao.freshStatusFlow()) }
        graph.scope.launch { only("l-", e.dao.stuckFlow()) }
        // What is drawn beforehand does not follow the phone by itself: the letters of a title, and up to Android 11 the frame of a message, which has the colours of day or night.
        app.registerComponentCallbacks(object : ComponentCallbacks {
            private var was = Configuration(app.resources.configuration)
            override fun onConfigurationChanged(c: Configuration) {
                val drawn = ActivityInfo.CONFIG_FONT_SCALE or ActivityInfo.CONFIG_DENSITY or if (Build.VERSION.SDK_INT < 31) ActivityInfo.CONFIG_UI_MODE else 0
                val what = c.diff(was) and drawn; was = Configuration(c)
                if (what != 0) graph.scope.launch { runCatching { system.activeNotifications.filter { it.id == MESSAGE && it.notification.group == GROUP && it.tag != SUMMARY } }.getOrDefault(emptyList()).forEach { again(e, it.tag) } }
            }
            @Deprecated("needed by the interface") override fun onLowMemory() = Unit
        })
    }

    /**
     * Of the notifications of this kind only those stay that [reasons] still holds. A list can be a moment older than a notification
     * that has just been shown, so nothing goes before a second look, and what was shown again meanwhile stays.
     */
    internal suspend fun only(kind: String, reasons: Flow<List<String>>) {
        fun there() = runCatching { system.activeNotifications.filter { it.id == MESSAGE && it.tag?.startsWith(kind) == true } }.getOrDefault(emptyList())
        reasons.collect { ids ->
            val old = there().filter { it.tag.removePrefix(kind) !in ids }
            if (old.isEmpty()) return@collect
            val now = reasons.first()
            val shown = there().associate { it.tag to it.postTime }
            old.filter { it.tag.removePrefix(kind) !in now && shown[it.tag] == it.postTime }.forEach { manager.cancel(it.tag, MESSAGE) }
        }
    }

    /** Android's launcher and share sheet forget chats that are hidden, blocked or gone. */
    private suspend fun forget(e: Engine, all: List<Seen>) = runCatching {
        val me = e.me.value?.id
        val keep = all.filter { !it.hidden }.map { it.id }.toSet() + (if (all.any { it.hidden && it.id == me }) emptySet<String>() else setOf(NOTE)) + ATLAS
        offering.withLock { // one that is being offered right now is there afterwards, and goes too
            val gone = ShortcutManagerCompat.getShortcuts(app, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or ShortcutManagerCompat.FLAG_MATCH_CACHED).map { it.id }.filter { it !in keep }
            if (gone.isNotEmpty()) { ShortcutManagerCompat.removeDynamicShortcuts(app, gone); ShortcutManagerCompat.removeLongLivedShortcuts(app, gone) }
        }
        // A chat that has just been hidden takes its reactions and its status along, and what stands there of its messages and of a missed call loses name and words; later ones show without a name.
        val now = all.filter { it.hidden }.map { it.id }.toSet()
        val fresh = now - (hidden ?: now)
        hidden = now
        fresh.forEach { id -> listOf("r-", "s-", "f-").forEach { drop(it + id) }; again(e, id); unnamed(id); bare(e, id) }
    }

    /**
     * The chat was hidden while other notes of it stood there: from now on each that names somebody says only what it is, as on a locked screen, without a sound, and leads home.
     * An SOS stays one, without the name.
     */
    internal suspend fun bare(e: Engine, chat: String) {
        for (x in runCatching { system.activeNotifications.toList() }.getOrDefault(emptyList())) {
            val tag = x.tag ?: continue; if (x.id != MESSAGE || x.notification.extras.getBoolean(NAMELESS)) continue
            val of = when {
                tag == "wc-$chat" -> { drop(tag); false } // its button would call out of a hidden chat
                tag.startsWith("n-") -> tag.endsWith("-$chat")
                tag.startsWith("w-") -> e.tx { wake(tag.drop(2)) }?.chat == chat
                tag.startsWith(NUDGED) -> e.tx { nudge(tag.removePrefix(NUDGED)) }?.chat == chat
                tag.startsWith("l-") -> e.tx { later(tag.drop(2)) }?.chat == chat
                tag.startsWith("m-") -> tag.drop(2).toLongOrNull()?.let { id -> e.tx { reminder(id) }?.chat } == chat
                else -> false
            }
            val what = x.notification.publicVersion?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: continue
            if (of) show(tag, base(x.notification.channelId, what, "", shown = what).setSilent(true))
        }
        Sos.unnamed(app, e, chat)
    }

    /** Drawing a picture takes a moment, and the chat may be hidden meanwhile: it is looked at once more right before it is offered. */
    private suspend fun offer(e: Engine, x: ShortcutInfoCompat) = offering.withLock {
        if (e.tx { chat(x.id).let { it != null && !it.locked && !(it.kind == ChatKind.DIRECT && contact(it.id)?.bond == Bond.BLOCKED) } }) ShortcutManagerCompat.pushDynamicShortcut(app, x)
    }
    private val offering = Mutex()
    @Volatile private var hidden: Set<String>? = null

    /** The most recent chats appear in Android's share sheet; picking one opens it with what was shared. Never a hidden one. */
    private suspend fun offer(e: Engine, chats: List<ShareChat>) = runCatching {
        for (x in chats) offer(e, ShortcutInfoCompat.Builder(app, x.id).setLongLived(true).setShortLabel(x.title.ifBlank { "Chat" })
            .setIntent(intent("chat/${x.id}")).setIcon(face(e, x.avatar, x.id, x.kind == ChatKind.GROUP)).setCategories(setOf(SHARE)).build())
    }

    /** A long press on the app's sign: straight to a new note. Not while the notes are hidden. */
    private suspend fun way(e: Engine) = runCatching {
        offering.withLock {
            val me = e.me.value?.id
            if (me != null && e.tx { chat(me)?.locked } != true && ShortcutManagerCompat.getDynamicShortcuts(app).none { it.id == NOTE }) ShortcutManagerCompat.pushDynamicShortcut(app, ShortcutInfoCompat.Builder(app, NOTE).setShortLabel("New note").setLongLabel("New note to self").setIntent(intent("note")).setIcon(IconCompat.createWithBitmap(patch())).setRank(0).build())
            if (me != null && ShortcutManagerCompat.getDynamicShortcuts(app).none { it.id == ATLAS }) ShortcutManagerCompat.pushDynamicShortcut(app, ShortcutInfoCompat.Builder(app, ATLAS).setShortLabel("Atlas of history").setIntent(intent("atlas")).setIcon(IconCompat.createWithBitmap(atlas())).setRank(1).build())
        }
    }

    /** The woven square of the notes, as a picture. */
    private fun patch(): Bitmap {
        val side = 192; val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        p.color = 0xFFF3ECE2.toInt(); c.drawCircle(side / 2f, side / 2f, side / 2f, p)
        val n = 5; val cell = 24f; val off = side / 2f - cell * 2
        p.strokeWidth = 5f; p.color = 0xFFB8AFA2.toInt()
        for (r in 0 until n) c.drawLine(off - cell * 0.6f, off + r * cell, off + cell * 4.6f, off + r * cell, p)
        p.strokeWidth = 15f
        for (i in 0 until n) { p.color = listOf(0xFFBF3D24, 0xFFB73E69, 0xFFBF3D24, 0xFF066FB0, 0xFFBF3D24)[i].toInt(); for (r in 0 until n) if ((r + i) and 1 == 0) c.drawLine(off + i * cell, off + r * cell - cell * 0.36f, off + i * cell, off + r * cell + cell * 0.36f, p) }
        return out
    }

    /** The sign of the atlas on a ground of its own: the drawing is white, and so is the circle Android lays under it. */
    internal fun atlas(): Bitmap {
        val side = 192; val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        c.drawCircle(side / 2f, side / 2f, side / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF066FB0.toInt() })
        ContextCompat.getDrawable(app, R.drawable.ic_map)?.run { setBounds(side / 4, side / 4, side * 3 / 4, side * 3 / 4); draw(c) }
        return out
    }

    private suspend fun handle(e: Engine, x: Event) {
        val s = e.settings.value
        when (x) {
            is Event.Incoming -> if (s.notify && !Sos.heard(app, e, x.message)) message(e, x.message, x.mention)
            is Event.Reacted -> if (!answered.containsKey(x.message.chat) && feels(e, x.message.chat)) { // while an answer has its moment, [answering] tells of it afterwards
                // The same sign once more is nothing new, and what was seen in the chat meanwhile needs no note.
                e.chats.unseen(x.message.chat).first().firstOrNull { it.guid == x.message.guid && it.who == x.who }?.let { echo(e, it.chat, it.at) }
            }
            is Event.Unreacted -> again(e, x.message.chat)
            is Event.Story -> if (s.notify && s.showStatus) {
                val (who, hidden) = e.tx { contact(x.who) to (chat(x.who)?.locked == true) }
                val nameless = s.preview == Preview.NOTHING || hidden
                if (who != null && who.favourite && !who.hideStory) show("s-${who.id}", base(QUIET, "New status", if (nameless) "" else who.shown, open = if (hidden) "home" else "status/${who.id}", shown = "New status", sign = R.drawable.ic_status)
                    .apply { if (!nameless) like(e, who.id, who.avatar) }.setGroup("status").apply { x.until?.let { setTimeoutAfter((it - e.now()).coerceAtLeast(1)) } })
            }
            is Event.Asked -> if (s.notify) show("a-${x.who.id}", base(QUIET, "New contact request", if (s.preview == Preview.NOTHING) "" else x.who.shown, open = "asked", shown = "New contact request", sign = R.drawable.ic_person_add).apply { if (s.preview != Preview.NOTHING) like(e, x.who.id, x.who.avatar) })
            is Event.Friends -> if (s.notify && !graph.looked) show("f-${x.who.id}", friends(x.who.id, if (s.preview == Preview.NOTHING) "" else x.who.shown).apply { if (s.preview != Preview.NOTHING) like(e, x.who.id, x.who.avatar) })
            is Event.Quiet -> again(e, x.chat, x.seen)
            is Event.Planned -> { Timers.late(app, e); Timers.plan(app, e) }
            is Event.Woke -> woke(e, x.id)
            is Event.Nudged -> nudged(e, x)
            is Event.Support -> if (x.on) near(e, x.chat, "support", "Somebody needs you", "chat") { "$it could use some support" to "Without words. You can answer: I am here." } else drop("n-support-${x.chat}")
            is Event.Here -> near(e, x.chat, "here", "An answer", "chat") { "$it is here for you" to "" }
            is Event.Patched -> near(e, x.chat, "patch", "A thank-you", "near") { "$it sewed on a thank-you" to if (s.preview == Preview.ALL) x.patch.text.ifEmpty { PATCH_WORDS[x.patch.kind] } else "" }
            is Event.Listen -> when (x.what) { "asked" -> near(e, x.chat, "listen", "An invitation", "listen", R.drawable.ic_headphones) { "$it invites you to listen together" to "Nothing plays before you join." }; "joined", "gone", "closed" -> drop("n-listen-${x.chat}") }
            is app.relay.core.Knotted -> ThreadBells.heard(app, e, x)
            is Chained -> near(e, x.chat, "chain", "A word chain", "chain", R.drawable.ic_link, "/${x.id}") { chained(x, it, s.preview == Preview.ALL) }
            is Event.Stuck -> {
                val hidden = e.tx { chat(x.later.chat) }?.locked != false
                show("l-${x.later.guid}", base(REMIND, "A scheduled message was not sent", if (s.preview == Preview.ALL && !hidden) x.later.body.take(120) else "Open the app to see why", open = "waiting", shown = "A scheduled message was not sent", sign = R.drawable.ic_schedule))
            }
            is Event.Table -> table(e, x)
            Event.Removed -> show("removed", removed())
            else -> Unit
        }
    }

    private fun chained(x: Chained, name: String, all: Boolean) = when (x.what) {
        ChainItem.STOP -> "$name would like to end the word chain" to "If you agree, it is finished."
        ChainItem.YES -> "Your word chain is finished" to "Now you can share a picture of it."
        else -> "$name has tied on a word" to if (all) "“${x.text}”. Now it is your turn, whenever there is time." else ""
    }

    /** A small sign from one person: quiet, and only while their chat is not on the screen. */
    private suspend fun near(e: Engine, chat: String, what: String, locked: String, page: String, sign: Int = R.drawable.ic_favorite, id: String = "", words: (String) -> Pair<String, String>) {
        val s = e.settings.value; if (!s.notify || onScreen(e, chat)) return
        val (who, row) = e.tx { contact(chat) to chat(chat) }
        if (who == null || row == null) return
        val nameless = row.locked || s.preview == Preview.NOTHING
        val (title, text) = words(if (nameless) "Your contact" else who.shown)
        show("n-$what-$chat", base(QUIET, title, if (nameless) "" else text, open = if (row.locked) "home" else "$page/$chat$id", shown = locked, sign = sign).apply { if (nameless) extras.putBoolean(NAMELESS, true) else like(e, who.id, who.avatar) })
        if (!row.locked && e.tx { chat(chat) }?.locked == true) bare(e, chat) // hidden while this was made up
    }

    /** What came of a wake-up this person asked for. */
    private suspend fun woke(e: Engine, id: String) {
        val s = e.settings.value; if (!s.notify) return
        val (w, who, hidden) = e.tx { val w = wake(id); Triple(w, w?.let { contact(it.sleeper)?.shown }, w?.let { chat(it.chat)?.locked } == true) }
        if (w == null || w.gone || w.maker == w.sleeper) return
        val nameless = hidden || s.preview == Preview.NOTHING; val name = if (nameless) "Your contact" else who ?: "Your contact"
        show("w-$id", base(REMIND, wokenTitle(w, name), wokenNote(app, w), open = if (hidden) "home" else "wake/${w.chat}/$id", shown = "Wake-up", sign = R.drawable.ic_alarm).setSilent(w.yes == Yes.YES && w.state in GOES_WELL).apply { if (nameless) extras.putBoolean(NAMELESS, true) })
        if (e.wakes.callNow(id, e.now())) ringFor(e, w, false)
        if (!hidden && e.tx { chat(w.chat) }?.locked == true) bare(e, w.chat)
    }

    /** What became of a reminder this person set. One note for each reminder: the newest word takes the place of the one before. */
    internal suspend fun nudged(e: Engine, x: Event.Nudged) {
        val s = e.settings.value; if (!s.notify) return
        val (n, chat, names) = e.tx { val n = nudge(x.id); Triple(n, n?.let { chat(it.chat) }, x.who.map { contact(it)?.shown ?: "Your contact" }) }
        if (n == null || n.gone || chat == null || x.who.isEmpty()) return
        val marks = e.tx { seenOf(x.id) }; val hidden = chat.locked; val nameless = hidden || s.preview == Preview.NOTHING
        val who = if (names.size > 1) "${names.size} people" else if (nameless) "Your contact" else names.single()
        val mark = marks.find { it.who == x.who.first() }
        val note = if (nameless) "" else listOfNotNull(n.text.takeIf { s.preview == Preview.ALL }?.let { "“$it”" }, nudgedNote(app, x.what, mark), chat.title.takeIf { chat.kind == ChatKind.GROUP && it.isNotEmpty() }).joinToString(" · ")
        val b = base(REMIND, nudgedTitle(x.what, who, names.size > 1), note, open = if (hidden) "home" else "nudge/${n.chat}/${n.id}", shown = "About a reminder", sign = R.drawable.ic_alarm).setSilent(x.what == Answer.SEEN || x.what == Answer.RANG)
        if (nameless) b.extras.putBoolean(NAMELESS, true)
        if (!hidden && (x.what == Answer.WIPED || x.what == Told.QUIET) && marks.any { it.who in x.who && it.mayAgain(e.now()) }) b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_alarm, "Remind again", Rings.act(app, Rings.AGAIN, n.id, n.rang)).build())
        show(NUDGED + n.id, b)
        if (!hidden && e.tx { chat(n.chat) }?.locked == true) bare(e, n.chat)
    }

    /**
     * Nobody has answered a wake-up, and the one who asked wanted to call then: their phone rings for a while and offers the call. It never calls by itself:
     * a microphone opens only when a person touches it. The quiet note about the wake-up stays when this one is gone. [silent]: not even a word has come.
     */
    internal suspend fun ringFor(e: Engine, w: WakeUp, silent: Boolean) {
        val s = e.settings.value; if (!s.notify) return
        val (who, row) = e.tx { contact(w.sleeper)?.shown to chat(w.chat) }; if (row == null) return
        val nameless = row.locked || s.preview == Preview.NOTHING; val name = if (nameless) "Your contact" else who ?: "Your contact"
        val title = if (silent) "No word from the phone of $name" else wokenTitle(w, name); val open = if (row.locked) "home" else "wake/${w.chat}/${w.id}"
        if (silent) show("w-${w.id}", base(REMIND, title, "It was to ring at ${minuteWords(app, w.minute)}. It may be off or without a network.", open = open, shown = "Wake-up", sign = R.drawable.ic_alarm).setSilent(e.wakes.more(w.id).call).apply { if (nameless) extras.putBoolean(NAMELESS, true) })
        if (silent && !e.wakes.more(w.id).call) { if (!row.locked && e.tx { chat(w.chat) }?.locked == true) bare(e, w.chat); return } // told, and no call was wished for
        if (manager.getNotificationChannel(WAKECALL) == null) manager.createNotificationChannel(made(WAKECALL, "Nobody answers a wake-up", "Rings when somebody you wanted to wake does not answer, and offers to call", NotificationManager.IMPORTANCE_HIGH) {
            setSound(android.provider.Settings.System.DEFAULT_RINGTONE_URI, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); enableVibration(true) })
        val b = base(WAKECALL, title, "Call them now?", open = open, shown = "Nobody answers a wake-up", sign = R.drawable.ic_alarm).setTimeoutAfter(RINGS_FOR)
        if (nameless && row.locked) b.extras.putBoolean(NAMELESS, true) // it says nothing and calls nobody: hiding the chat need not silence it
        // Out of a hidden chat nothing rings from here: its lock comes first.
        if (!row.locked) b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_call, "Call now", PendingIntent.getActivity(app, "wc-${w.chat}".hashCode(), CallBack.intent(app, w.chat, false), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build())
        b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_close, "Not now", action(CALM, w.chat, false)).build())
        try { manager.notify("wc-${w.chat}", MESSAGE, b.build().apply { flags = flags or Notification.FLAG_INSISTENT }) } catch (_: SecurityException) { /* notifications are not allowed */ }
        if (!row.locked && e.tx { chat(w.chat) }?.locked == true) { drop("wc-${w.chat}"); bare(e, w.chat) }
    }

    internal fun onScreen(e: Engine, chat: String) = graph.visible.value && e.shows(chat) || graph.calls.telling == chat // also over a game table, and on the page of a call

    /** A reaction to an own message: who, which sign, and when it came. Which message it was is never said outside the app. */
    private class Echo(val who: Contact?, val emoji: String, val at: Long)

    /** A chat as its notification shows it: who wrote last, the unread messages, at most eight, and what was reacted to own ones meanwhile. */
    private class Talk(val chat: Chat, val who: Contact, val list: List<Triple<Message, Contact?, app.relay.core.FileRow?>>, val echoes: List<Echo>)

    private suspend fun talkOf(e: Engine, id: String, sender: String? = null): Talk? {
        val felt = since(id)?.takeIf { e.settings.value.reactionsNotify }?.let { from -> e.chats.unseen(id).first().filter { it.at >= from } }.orEmpty()
        return e.tx {
            val chat = chat(id) ?: return@tx null
            val list = unread(id).filter { it.away == 0L }.takeLast(8).map { x -> Triple(x, contact(x.sender), files(x.guid).firstOrNull()) }
            val who = contact(sender ?: list.lastOrNull()?.first?.sender ?: felt.lastOrNull()?.who ?: id) ?: return@tx null
            Talk(chat, who, list, felt.map { Echo(contact(it.who), it.emoji, it.at) })
        }
    }

    // ---- one person, one note: what is reacted stands in the note of the messages, and in one of its own only while nothing is unread

    /** When the app last gave Android the note with this tag: Android tells of a new one a moment later, and the next message is quicker. */
    private val given = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun clock() = System.nanoTime() / 1_000_000
    private fun stands(tag: String) = standing(tag) != null || given[tag].let { it != null && clock() - it < 2_000 }
    internal fun drop(tag: String) { given.remove(tag); manager.cancel(tag, MESSAGE) }

    /** The first reaction that the notes of a chat tell of. Wiped away or read, they begin anew with the next one; it is in the note as well, for an app that was ended meanwhile. */
    private val began = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun since(chat: String): Long? {
        if (!stands(chat) && !stands("r-$chat")) { began.remove(chat); return null }
        return began[chat] ?: listOf(chat, "r-$chat").firstNotNullOfOrNull { t -> standing(t)?.extras?.getLong(SINCE)?.takeIf { it > 0 } }?.also { began[chat] = it }
    }

    /** Whether a reaction in this chat may say something. */
    private suspend fun feels(e: Engine, chat: String): Boolean {
        val s = e.settings.value
        return s.notify && s.reactionsNotify && !onScreen(e, chat) && e.tx { chat(chat) }.let { it != null && it.mutedUntil < e.now() }
    }

    /** A reaction that came [at] this time is told: in the note of the chat's messages if it is up, else in one of its own. */
    private suspend fun echo(e: Engine, id: String, at: Long) {
        val t = (since(id) ?: at).let { from ->
            given["r-$id"] = clock() // from here on it belongs to what stands there
            began[id] = minOf(from, at); talkOf(e, id)
        }
        when {
            t == null || t.echoes.isEmpty() -> if (standing("r-$id") == null) given.remove("r-$id")
            t.list.isNotEmpty() && stands(id) -> post(e, t, once = true)
            else -> show("r-$id", felt(e, t))
        }
    }

    /** The note of reactions alone. */
    private suspend fun felt(e: Engine, t: Talk, once: Boolean = false): Woven {
        val group = t.chat.kind == ChatKind.GROUP; val n = t.echoes.size; val at = t.echoes.last().at
        val said = if (n == 1) "New reaction" else "$n new reactions"
        val b = if (t.chat.locked || e.settings.value.preview == Preview.NOTHING) base(QUIET, said, "", t.chat.id, shown = "New reaction", sign = R.drawable.ic_mood, at = at)
        else {
            val x = t.echoes.last(); val looks = Looks.of(e.dao.looksFlow().first())
            base(QUIET, if (group) t.chat.title else t.who.shown, if (n == 1) reacted(x.emoji, if (group) x.who?.shown ?: "Contact" else null) else "$said to your messages", t.chat.id, shown = "New reaction", sign = R.drawable.ic_mood, at = at)
                .like(e, t.chat.id, if (group) t.chat.avatar else t.who.avatar, group)
                .brief(if (n > 1) said else reacted(x.emoji, if (group) x.who?.shown ?: "Contact" else null, false))
                .apply { if (n > 1) t.echoes.takeLast(5).forEach { line(if (group) it.who?.shown ?: "Contact" else null, reacted(it.emoji), looks.dye(it.who?.id.orEmpty())) } }
        }
        b.extras.putLong(SINCE, began[t.chat.id] ?: t.echoes.first().at)
        b.setGroup("reactions").setOnlyAlertOnce(once)
        return b
    }

    /** The colour and the picture of a person or a chat, as every page of the app shows them. Only where the notification says who it is. */
    internal suspend fun Woven.like(e: Engine, id: String, ref: String?, group: Boolean = false): Woven {
        val looks = Looks.of(e.dao.looksFlow().first())
        return of(looks.dye(id), withContext(Dispatchers.IO) { faces(e, ref, id, group) })
    }

    /** Whether the chat's notification is up now. */
    private fun showing(chat: String) = runCatching { system.activeNotifications.any { it.id == MESSAGE && it.tag == chat } }.getOrDefault(false)
    private val system get() = app.getSystemService(NotificationManager::class.java)

    /** Whether a chat may say something at all, by its own settings and the person's. */
    private fun heard(e: Engine, chat: Chat, mention: Boolean): Boolean {
        val s = e.settings.value
        if (!s.notify || chat.mutedUntil > e.now() && !mention) return false // a hidden chat says "New message" like any other: nobody misses a message
        return !(chat.kind == ChatKind.GROUP && s.groupMentionsOnly && !mention)
    }

    private suspend fun message(e: Engine, m: Message, mention: Boolean) {
        if (onScreen(e, m.chat)) return
        val t = talkOf(e, m.chat, m.sender) ?: return
        if (t.list.isEmpty() || !heard(e, t.chat, mention)) return
        lost(e, t.chat)
        // Messages in a row are one thing: the note that has just come down takes the next ones in, without ringing and coming down for each.
        val now = clock(); val row = !mention && stands(m.chat) && rang[m.chat].let { it != null && now - it < ROW }
        if (!row) rang[m.chat] = now
        post(e, talkOf(e, m.chat, m.sender) ?: return, once = row)
    }
    /** When a chat last rang. */
    private val rang = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Something changed in a chat whose notification may be up: read here or on another phone, a message edited, deleted
     * or gone by its timer. Nothing unread: it goes. Otherwise it shows what is true now, without a sound. A missed call has
     * nothing to do with a message that was taken back: it stands until the chat was [seen].
     */
    private suspend fun again(e: Engine, id: String, seen: Boolean = false) {
        val t = talkOf(e, id); val a = answered[id]
        // Answered, and nothing newer came: it goes by itself in a moment. What changes until the chat is read is made right, and the own answer stays under it.
        if (a != null && (t == null || t.list.isEmpty() || t.list.last().first.guid == a.talk.list.last().first.guid)) { if (t != null && t.list.isNotEmpty()) post(e, t, quiet = true, answers = a.words); return }
        if ((t == null || t.list.isEmpty()) && seen || !e.settings.value.notify) { clear(id); return }
        val up = stands(id); val beside = stands("r-$id")
        // The reactions: one that was taken back goes, or whose message is gone; and those that stood among messages that are gone stand on by themselves.
        if (t == null || t.list.isEmpty()) {
            drop(id); summary(without = id)
            if (t == null || t.echoes.isEmpty()) drop("r-$id") else if (up || beside) show("r-$id", felt(e, t, once = true))
        } else {
            if (showing(id) || up && t.chat.locked) post(e, t, quiet = true) // Android names a new note a moment late, and a name must not stand on for that
            if (beside && (up || t.echoes.isEmpty())) drop("r-$id") else if (beside) show("r-$id", felt(e, t, once = true))
        }
    }

    private fun standing(tag: String): Notification? = runCatching { system.activeNotifications.firstOrNull { it.tag == tag && it.id == MESSAGE }?.notification }.getOrNull()

    /** The chat was hidden while its missed call stood there: that stays, without the name. */
    private fun unnamed(id: String) {
        val x = standing("m-$id")?.extras ?: return
        if (x.getCharSequence(Notification.EXTRA_TEXT).isNullOrEmpty()) return
        show("m-$id", missed(x.getCharSequence(Notification.EXTRA_TITLE).toString(), "").setSilent(true))
    }

    fun missed(title: String, who: String): Woven = base(MISSED, title, who, open = "calls").apply { setCategory(NotificationCompat.CATEGORY_MISSED_CALL) }

    /** After the phone started again Android has forgotten every notification: the unread chats are shown once more, quietly. */
    suspend fun restore(e: Engine) {
        if (!e.settings.value.notify) return
        Sos.restore(app, e)
        for (c in e.tx { chats() }.filter { it.unread > 0 }.sortedBy { it.lastAt }) {
            if (!heard(e, c, c.mentions > 0) || showing(c.id)) continue
            val t = talkOf(e, c.id) ?: continue
            if (t.list.isNotEmpty()) post(e, t, quiet = true)
        }
    }

    /** A chat answered in its notification, which stands a moment longer: what was unread, all answers in a row, and how many of them still have their moment. */
    private class Answered(val talk: Talk, val words: List<String>, val going: Int)
    private val answered = java.util.concurrent.ConcurrentHashMap<String, Answered>()
    internal var stays = 3_000L

    /**
     * The answer written in the notification shows in it while it is sent by [go], as one's own line. After the last answer in a row it goes, unless
     * something new came. Not at once: a notification that is taken away within half a second of an answer is kept by Android, which writes the answer
     * into it a second time and leaves it there until somebody touches it (RemoteInputCoordinator, NotificationEntry.hasJustSentRemoteInput).
     */
    suspend fun answering(e: Engine, chat: String, words: String, go: suspend () -> Unit) {
        val begun = e.now(); val t = talkOf(e, chat)?.takeIf { it.list.isNotEmpty() }
        val a = if (!showing(chat)) null else answered.compute(chat) { _, was ->
            if (t != null && t.list.last().first.guid != was?.talk?.list?.last()?.first?.guid) Answered(t, listOf(words), (was?.going ?: 0) + 1)
            else was?.let { Answered(it.talk, it.words + words, it.going + 1) }
        }
        if (a == null) go() else try { post(e, a.talk, quiet = true, answers = a.words); try { go() } finally { delay(stays) } }
        finally { answered.computeIfPresent(chat) { _, x -> if (x.going > 1) Answered(x.talk, x.words, x.going - 1) else null } }
        again(e, chat, seen = true)
        // A reaction that came while the answer stood there, perhaps to that very answer.
        if (!answered.containsKey(chat) && feels(e, chat)) e.chats.unseen(chat).first().firstOrNull { it.at >= begun }?.let { echo(e, chat, it.at) }
    }

    /** What still stands there from before the app was ended, although nothing in its chat is unread any more, goes with the next start. */
    internal suspend fun left(e: Engine) = runCatching { system.activeNotifications.filter { it.id == MESSAGE && it.notification.group == GROUP && it.tag != SUMMARY } }.getOrDefault(emptyList()).forEach {
        if (talkOf(e, it.tag)?.list.isNullOrEmpty() && !answered.containsKey(it.tag)) { drop(it.tag); summary(without = it.tag) }
    }

    /** For the tests: the moment between a note being made up and Android having it. */
    @Volatile internal var before: (suspend (String) -> Unit)? = null

    /** [quiet]: nothing new is said. [once]: something is, but the note that is up has rung a moment ago; if it is gone, it rings. */
    private suspend fun post(e: Engine, t: Talk, quiet: Boolean = false, answers: List<String> = emptyList(), once: Boolean = false): Boolean {
        suspend fun go() = try {
            val n = withContext(Dispatchers.IO) { talk(e, t, quiet, answers, once) }
            before?.invoke(t.chat.id)
            manager.notify(t.chat.id, MESSAGE, n); given[t.chat.id] = clock(); drop("r-${t.chat.id}"); summary(with = t.chat.id to n)
            // Hidden while the note was made up: what cleared the names away came too early for it.
            if (!t.chat.locked && e.tx { chat(t.chat.id) }?.locked == true) talkOf(e, t.chat.id)?.takeIf { it.list.isNotEmpty() }?.let { post(e, it, quiet = true, answers = answers) } ?: drop(t.chat.id)
            true
        } catch (_: SecurityException) { false }
        if (go()) return true
        // Android refuses the whole notification if the app may no longer read the sound picked for it: a message is worth more than its sound.
        val kind = if (t.chat.kind == ChatKind.GROUP) GROUPS else MESSAGES
        if (!e.settings.value.tone(kind).startsWith("content:")) return false // not allowed at all: the chat list still shows it
        e.save { it.withTone(kind, Tone.PHONE) }; voiced(kind, e.settings.value)
        return go()
    }

    private suspend fun talk(e: Engine, t: Talk, quiet: Boolean, answers: List<String>, once: Boolean): Notification {
        val (chat, who, list) = Triple(t.chat, t.who, t.list)
        val s = e.settings.value
        val level = if (chat.locked) Preview.NOTHING else s.preview
        val group = chat.kind == ChatKind.GROUP
        val title = if (group) chat.title else who.shown
        val echoes = t.echoes.takeLast(3); val newest = echoes.lastOrNull()?.takeIf { it.at > list.last().first.at }
        val b = base(channelOf(chat, s), if (level == Preview.NOTHING) app.getString(R.string.app_name) else title, "", chat.id, at = newest?.at ?: list.last().first.at)
        if (echoes.isNotEmpty()) b.extras.putLong(SINCE, began[chat.id] ?: t.echoes.first().at)
        b.setCategory(NotificationCompat.CATEGORY_MESSAGE).setNumber(list.size).setGroup(GROUP)
        if (Sos.hushed(app)) b.setSilent(true) // a phone that rings now could betray whoever sent an SOS with it
        if (quiet) b.setSilent(true).setOnlyAlertOnce(true) else if (once) b.setOnlyAlertOnce(true)
        val count = (if (list.size == 1) "New message" else "${list.size} new messages") + when (t.echoes.size) { 0 -> ""; 1 -> ", new reaction"; else -> ", ${t.echoes.size} new reactions" }
        // What the summary of several chats may say about this one.
        b.extras.putInt(COUNT, list.size)
        when (level) {
            Preview.ALL -> b.extras.putString(LINE, "$title: ${newest?.let { reacted(it.emoji) } ?: words(list.last().first, list.last().third)}")
            Preview.NAME -> b.extras.putString(LINE, "$title: " + if (list.size == 1) "new message" else "${list.size} new messages")
        }
        if (level == Preview.NOTHING) return b.setContentText(count).build()
        val looks = Looks.of(e.dao.looksFlow().first())
        b.of(looks.dye(chat.id), faces(e, if (group) chat.avatar else who.avatar, chat.id, group)).talk(list.size)
        b.extras.putInt(DYE, looks.dye(chat.id))
        val me = Person.Builder().setName("You").setKey("me").build()
        val style = NotificationCompat.MessagingStyle(me).setConversationTitle(if (group) title else if (nameless()) title + UNLIKE else null).setGroupConversation(group)
        suspend fun person(c: Contact?, id: String) = Person.Builder().setName(c?.shown ?: "Contact").setKey(id).setIcon(face(e, c?.avatar, id)).build()
        val after = echoes.toMutableList()
        suspend fun echo(x: Echo) { val id = x.who?.id.orEmpty(); style.addMessage(NotificationCompat.MessagingStyle.Message(reacted(x.emoji), x.at, person(x.who, id))); b.line(if (group) x.who?.shown ?: "Contact" else null, reacted(x.emoji), looks.dye(id), reacted(x.emoji, whole = false)) }
        for ((m, c, file) in list) {
            while (after.isNotEmpty() && after.first().at < m.at) echo(after.removeAt(0))
            val p = person(c, m.sender)
            val said = if (level == Preview.ALL) words(m, file) else "New message"
            val shot = if (level == Preview.ALL && !m.deleted && file != null) picture(e, file) else null
            style.came(app, said, m.at, p, shot)
            b.line(if (group) c?.shown ?: "Contact" else null, said, looks.dye(m.sender))
            if (m === list.last().first) b.picture(shot?.let { u -> runCatching { decode({ app.contentResolver.openInputStream(u)!! }, 540)?.let { Drawn.photo(app, it) } }.getOrNull() })
        }
        after.forEach { echo(it) }
        if (group && nameless()) b.setSubText(title)
        for (answer in answers) { style.addMessage(answer, e.now(), null as Person?); b.line("You", answer, looks.dye(e.me.value?.id.orEmpty())).picture(null) }
        shortcut(e, chat, title, who)
        b.setStyle(style).setShortcutId(chat.id).setLocusId(androidx.core.content.LocusIdCompat(chat.id)).addPerson(Person.Builder().setName(who.shown).setKey(who.id).build())
        // An answer without opening the app. On a locked phone Android asks for the unlocking first, so nobody else writes in this person's name.
        if (!chat.left && (group || who.bond == Bond.FRIEND)) b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_reply, "Reply", action(REPLY, chat.id, true))
            .addRemoteInput(RemoteInput.Builder(REPLY).setLabel("Message").build()).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setAllowGeneratedReplies(false).setShowsUserInterface(false).setAuthenticationRequired(true).build())
        b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_done_all, "Mark as read", action(READ, chat.id, false)).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build())
        return b.build()
    }

    /**
     * From Android 12 on the opened note of a message is drawn by the phone. Android's own has the name in its first line, and leaves it out above the
     * first message when both are the same (PeopleHelper.maybeHideFirstSenderName). Some makers write the name of the app into that line instead: then the
     * name stood nowhere, and the words slid up beside the head of the face. There the two are made unlike by a sign that is not seen, and the name stays.
     */
    private fun nameless() = Build.VERSION.SDK_INT >= 31 && ownHead(Build.MANUFACTURER)

    /**
     * One message in the conversation that Android draws. Of a message with a picture it shows the picture alone, never the words (MessagingImageMessage):
     * so the words come first, in a line of their own. A phone with little memory shows words only, there they stand once.
     */
    internal fun NotificationCompat.MessagingStyle.came(app: Context, said: String, at: Long, who: Person, shot: Uri?) {
        addMessage(NotificationCompat.MessagingStyle.Message(said, at, who))
        if (shot != null && !app.getSystemService(ActivityManager::class.java).isLowRamDevice) addMessage(NotificationCompat.MessagingStyle.Message(said, at, who).setData("image/jpeg", shot))
    }

    /** The words of one message in a notification: a voice message says how long it is. */
    private fun words(m: Message, f: app.relay.core.FileRow?): String {
        if (!m.deleted && m.body.isBlank() && f?.kind == FileKind.VOICE && f.millis > 0) return "Voice message (${length(f.millis)})"
        return preview(m, f?.kind ?: -1)
    }

    /**
     * The small picture of a photo or a video, as Android shows it in the notification: the photo itself once it is on the
     * phone, else its preview. Never of what was sent to be seen once.
     */
    private fun picture(e: Engine, f: app.relay.core.FileRow): Uri? {
        if (f.once || f.kind != FileKind.IMAGE && f.kind != FileKind.VIDEO) return null
        val whole = f.kind == FileKind.IMAGE && f.state == FileState.READY && f.path != null
        val thumb = f.thumb
        if (!whole && thumb == null) return null
        return ShareProvider.keep(app, "n-${f.id}", "photo.jpg", "image/jpeg") { upper { if (whole) e.media.open(f) else thumb!!.inputStream() } }
    }

    /**
     * Of a picture far taller than wide, such as a photographed page of the web, the upper part: Android fits the whole one into the
     * notification, and a strip as thin as a thread is left of it. Every picture is brought to the size in which it stands there: Android shows it dot for
     * dot, so a small preview was a speck, and a large picture took the room of the line above it, "Photo" or the words that came along.
     */
    private fun upper(open: () -> java.io.InputStream): java.io.InputStream = runCatching {
        val all = decode(open, 720) ?: return@runCatching null
        val cut = if (all.height < all.width * 5 / 2) all else android.graphics.Bitmap.createBitmap(all, 0, 0, all.width, minOf(all.height, maxOf(1, all.width * 4 / 3)))
        val fit = app.resources.displayMetrics.density * minOf(WIDE / cut.width, HIGH / cut.height)
        val part = android.graphics.Bitmap.createScaledBitmap(cut, maxOf(1, Math.round(cut.width * fit)), maxOf(1, Math.round(cut.height * fit)), true)
        val out = java.io.ByteArrayOutputStream()
        if (part.compress(if (part.hasAlpha()) android.graphics.Bitmap.CompressFormat.PNG else android.graphics.Bitmap.CompressFormat.JPEG, 85, out)) out.toByteArray().inputStream() else null
    }.getOrNull() ?: open()

    /**
     * One notification for several chats, as Android groups them: how many messages from how many chats, and a line for each
     * chat as far as notifications may tell. [with] has just been posted, [without] has just gone: Android may not know yet.
     */
    private fun summary(with: Pair<String, Notification>? = null, without: String? = null) = runCatching {
        val up = system.activeNotifications.filter { it.id == MESSAGE && it.tag != SUMMARY && it.notification.group == GROUP && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
            .associate { it.tag to it.notification }.toMutableMap()
        with?.let { up[it.first] = it.second }
        without?.let { up.remove(it) }
        // With the head of a group Android takes away every line of it (NotificationManagerService.cancelGroupChildrenLocked). So the head goes only
        // after the last chat; for a single one Android does not draw it.
        if (up.isEmpty()) { manager.cancel(SUMMARY, MESSAGE); return@runCatching }
        if (up.size < 2 && standing(SUMMARY) == null) return@runCatching
        val all = up.values.sortedByDescending { it.`when` }
        val n = all.sumOf { it.extras.getInt(COUNT, 1) }
        val title = (if (n == 1) "1 new message" else "$n new messages") + if (all.size == 1) "" else " from ${all.size} chats"
        val style = NotificationCompat.InboxStyle().setBigContentTitle(title)
        val lines = all.mapNotNull { it.extras.getString(LINE) }.take(6)
        lines.forEach { style.addLine(it) }
        val at = all.first().`when`
        val hidden = plain(all.first().channelId, title).came(at).build()
        val b = plain(all.first().channelId, title).came(at).setContentText(lines.firstOrNull())
        all.mapNotNull { x -> x.extras.getString(LINE)?.let { it to x.extras.getInt(DYE) } }.take(6).forEach { (words, dye) -> b.line(null, words, dye) }
        b
            .setStyle(style).setGroup(GROUP).setGroupSummary(true).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN).setOnlyAlertOnce(true).setNumber(n)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(hidden).setContentIntent(open("home")).setAutoCancel(true)
        post(SUMMARY, b)
    }

    /** Lets Android show the chat as a conversation, with its own settings. Holds no message text; never for a hidden chat. */
    private suspend fun shortcut(e: Engine, chat: Chat, title: String, who: Contact) = runCatching {
        if (chat.locked) return@runCatching
        offer(e, ShortcutInfoCompat.Builder(app, chat.id).setLongLived(true).setShortLabel(title.ifBlank { "Chat" }).setIntent(intent("chat/${chat.id}"))
            .setIcon(face(e, if (chat.kind == ChatKind.GROUP) chat.avatar else who.avatar, chat.id, chat.kind == ChatKind.GROUP)).setCategories(setOf(SHARE)).build())
    }

    /**
     * The picture of a caller for the look of a call that Android draws itself, from Android 12 on. Beside the face of a message Android puts the sign of
     * the app; beside that of a call it does so on some phones only, so this phone is asked ([CallSign]), and where it does not, the sign is in the picture.
     */
    internal suspend fun caller(e: Engine?, ref: String?, id: String, group: Boolean = false, signed: Boolean? = null): IconCompat {
        val face = portrait(e, ref, id, group)
        if (signed ?: CallSign.shown(app)) return IconCompat.createWithBitmap(face)
        val dye = if (e == null || id.isEmpty()) 0 else Looks.of(e.dao.looksFlow().first()).dye(id)
        return IconCompat.createWithBitmap(marked(face, dye, Day, inside = true))
    }

    /** The picture of a person or a group for a notification. No [id]: somebody who shall not be recognised. */
    suspend fun face(e: Engine?, ref: String?, id: String, group: Boolean = false): IconCompat = IconCompat.createWithBitmap(portrait(e, ref, id, group))

    /** The same for the content the app draws itself: as large as it is shown, and by night in the colours of the night. A photo is a photo. */
    internal suspend fun faces(e: Engine?, ref: String?, id: String, group: Boolean = false): Face {
        val side = (40 * app.resources.displayMetrics.density).toInt().coerceIn(40, 160)
        if (id.isEmpty()) return Face(marked(portrait(e, ref, id, group, side), 0, Day))
        val dye = Looks.of((e ?: return Face(portrait(e, ref, id, group, side))).dao.looksFlow().first()).dye(id)
        val day = marked(portrait(e, ref, id, group, side), dye, Day)
        return if (ref != null || Build.VERSION.SDK_INT < 31) Face(day) else Face(day, marked(portrait(e, null, id, group, side, Night), dye, Night))
    }

    /**
     * The mark of the app, small on a piece of cloth in the [dye] of the chat, at the corner of a face; a gap cut out round it parts the two on every ground.
     * [inside]: it keeps within the round of the face, for a surface that cuts every picture round.
     */
    private fun marked(face: Bitmap, dye: Int, colours: app.relay.ui.Palette, inside: Boolean = false): Bitmap {
        val side = face.width.toFloat(); val r = side * if (inside) 0.17f else 0.2f; val at = if (inside) side * 0.733f else side - r
        val c = Canvas(face); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR); c.drawCircle(at, at, r + side * 0.045f, p); p.xfermode = null
        p.color = colours.dyes[dye].solid.toArgb(); c.drawCircle(at, at, r, p)
        val sign = app.getDrawable(R.drawable.mark)?.mutate() ?: return face
        val half = r * 0.7f
        sign.setTint(colours.dyes[dye].onSolid.toArgb()); sign.setBounds((at - half).toInt(), (at - half).toInt(), (at + half).toInt(), (at + half).toInt()); sign.draw(c)
        return face
    }

    /** The same as a round picture; the recording of a video call shows it where a camera is off. */
    suspend fun portrait(e: Engine?, ref: String?, id: String, group: Boolean = false, side: Int = 192, colours: app.relay.ui.Palette = Day): Bitmap {
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = side / 2f
        val image = ref?.let { runCatching { decode({ e!!.media.open(it) }, side) }.getOrNull() }
        if (image != null) {
            val k = side.toFloat() / minOf(image.width, image.height)
            p.shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(android.graphics.Matrix().apply { setScale(k, k); postTranslate((side - image.width * k) / 2, (side - image.height * k) / 2) }) }
            c.drawCircle(r, r, r, p)
        } else {
            val looks = if (e == null || id.isEmpty()) Looks() else Looks.of(e.dao.looksFlow().first())
            val dye = colours.dyes[looks.dye(id)]
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(c), Size(side.toFloat(), side.toFloat())) {
                drawCircle(dye.tint)
                face(id, looks.lines(id), dye, colours.dyes, group)
            }
        }
        return out
    }

    /** What was said of a table last, by the service's times; [done]: how many had finished where all play at once. */
    @Serializable private data class Said(val turn: Long = 0, val nudge: Long = 0, val call: Long = 0, val done: Int = 0)

    private var said: Map<String, Said>? = null

    /** This person is no longer at the table: what was said of it goes, no turn waits there. */
    fun left(table: String) = manager.cancel("g-$table", MESSAGE)

    /**
     * The service tells of every table again on each connection, so the phone keeps what it has said, also when the app is ended.
     * Each turn, each nudge and each call back is said once; what the person sees because the table is open counts as said.
     */
    private suspend fun table(e: Engine, x: Event.Table) {
        val r = x.room
        val key = "g-${r.id}"
        val mine = r.turnAt > 0 && r.status == "playing" && !r.left // where all play at once: everybody who still guesses
        val done = if (mine && r.kind == "words") (r.game?.get("players") as? JsonArray).orEmpty().count { ((it as? JsonObject)?.get("done") as? JsonPrimitive)?.booleanOrNull == true } else 0
        val now = Said(if (mine) r.turnAt else 0, if (mine) r.nudgeAt else 0, r.calledAt, done)
        val all = said ?: runCatching { e.tx { kv(SAID) }?.let { json.decodeFromString(SAID_OF, it.decodeToString()) } }.getOrNull().orEmpty()
        val was = all[r.id] ?: Said()
        val next = (all - r.id + (r.id to now)).filterValues { it != Said() }.entries.toList().takeLast(50).associate { it.toPair() }
        said = next
        if (next != all) runCatching { e.tx { put(Kv(SAID, json.encodeToString(SAID_OF, next).encodeToByteArray())) } } // a full phone still hears of its turn
        val looking = e.open.value == "game/${r.id}" && graph.looked
        if (looking || !mine && (r.calledAt == 0L || r.status == "done")) return manager.cancel(key, MESSAGE)
        val game = gameName(r.kind)
        val (title, more) = when {
            now.call > was.call -> "The others are waiting for you at the table" to null
            now.nudge > was.nudge -> "The others are waiting for your move" to "$game: you were nudged."
            now.done > was.done -> if (r.fourWords) (if (r.seats.orEmpty().size > 2) "Somebody has stopped" else "The other one has stopped") to "$game: you play on." else "The others are waiting for your word" to null
            now.turn > was.turn -> "Your turn" to null
            else -> return
        }
        if (e.settings.value.notify) show(key, base(GAMES, title, "", open = "game/${r.id}").own(game, more))
    }

    fun link(): Notification = plain(CONNECTION, "Ready to receive").own("For messages and calls", "Messages and calls arrive over the app's own line")
        .setOngoing(true).setShowWhen(false).setPriority(NotificationCompat.PRIORITY_MIN).setVisibility(NotificationCompat.VISIBILITY_SECRET).setContentIntent(open("home")).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED).build()

    /** Files on their way; [straight]: a large one that no service carries. */
    internal fun sending(straight: Boolean) = (if (straight) "Large file" else "Sending").let { title ->
        base(ONGOING, title, "", shown = title, sign = if (straight) R.drawable.ic_sync else R.drawable.ic_upload).of(4).own(if (straight) "From phone to phone" else "Files are on their way", if (straight) "It goes straight from phone to phone" else null) }
    /** The own location is shared; [dark]: the phone itself has switched its location off. */
    internal fun place(dark: Boolean, waits: Boolean = false) = if (waits) base(ONGOING, "Looking for your location", "", shown = "Looking for your location", sign = R.drawable.ic_location_on).of(3) else base(ONGOING, if (dark) "Your location is switched off" else "Sharing your location", "", shown = PlaceService.PUBLIC, sign = R.drawable.ic_location_on).of(3)
        .own(if (dark) "Switch it on to go on" else "In the chat you chose", if (dark) "The others see where you were last. Switch location on to go on." else "Only with the chat you chose")
    internal fun placeEnded() = base(REMIND, "Sharing has stopped", "", shown = "Location sharing has stopped", sign = R.drawable.ic_location_on).own("Share it again", "Android did not let the app go on sharing your location. Share it again from the chat.")
    internal fun backup(title: String, text: String) = base(QUIET, title, "", open = "backup", shown = title, sign = R.drawable.ic_backup).own("See Backup in Settings", text)
    internal fun closing() = base(QUIET, "Sign in at Blomp once", "", open = "backup", shown = "Sign in at Blomp once", sign = R.drawable.ic_backup).own("See Backup in Settings", "Blomp can close a free account that nobody has signed in to for a year. Your copy lies there. Open Backup to see the way.")
    internal fun drive(cloud: String) = "Your $cloud is nearly full".let { title -> base(QUIET, title, "", open = "storage", shown = title, sign = R.drawable.ic_storage).own("See Storage and data", "Under Storage and data you see what takes the room, and can keep only what you sent.") }
    internal fun removed() = base(QUIET, "This phone was signed out", "", shown = "This phone was signed out", sign = R.drawable.ic_devices).own("Messages stay here", "It was removed from your account. Your messages are still here.")
    /** An answer given in a notification did not go: [short] says why, [why] in a whole sentence. */
    internal fun unsent(chat: String?, short: String, why: String) = base(QUIET, "Your answer was not sent", "", chat, shown = "Your answer was not sent", sign = R.drawable.ic_error).own(short, why)
    /** Somebody has become a contact; without a [name] where nothing may be said. */
    internal fun friends(id: String, name: String) = base(QUIET, "You are connected", name, id, shown = "You are connected", sign = R.drawable.ic_handshake).apply { if (name.isNotEmpty()) own(name, "$name can now message and call you") }

    /** Every notification of the app begins here: its sign, its colour and its look, and what it is about. */
    fun plain(channel: String, title: CharSequence, sign: Int? = null): Woven {
        val (glyph, dye) = when (channel) { MISSED -> R.drawable.ic_call_missed to 0; GAMES -> R.drawable.ic_casino to 6; REMIND, Rings.CHANNEL, Morning.CHANNEL -> R.drawable.ic_alarm to 1; CONNECTION -> R.drawable.ic_sync to 0; ONGOING -> R.drawable.mark to 0; else -> R.drawable.ic_chat_bubble_fill to 0 }
        val b = Woven(app, now(channel)).of(dye).sign(sign ?: glyph).setContentTitle(title)
        b.setSmallIcon(R.drawable.mark)
        if (known.messageLoud < 100) Softer.lend(app, manager.getNotificationChannel(now(channel))?.sound) // Android may have forgotten the leave to read it
        return b
    }

    /** [shown]: the title on a locked screen that hides what notifications say; what it is, never who or where. [sign]: the glyph where nobody's face stands. */
    fun base(channel: String, title: String, text: String, chat: String? = null, open: String = chat?.let { "chat/$it" } ?: "home", shown: String? = null, sign: Int? = null, at: Long = System.currentTimeMillis()): Woven {
        val hidden = plain(channel, shown ?: when (channel) { MISSED -> "Missed call"; GAMES -> "Your turn"; REMIND -> "Reminder"; else -> "New message" }, sign).came(at).build()
        val b = plain(channel, title, sign).came(at).setContentText(text.ifEmpty { null })
        b.setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(hidden).setContentIntent(open(open)).setOnlyAlertOnce(false)
        return b
    }

    fun show(tag: String, b: NotificationCompat.Builder) { post(tag, b) }

    /** False when Android did not take it. */
    fun post(tag: String, b: NotificationCompat.Builder): Boolean = try { manager.notify(tag, MESSAGE, b.build()); given[tag] = clock(); true } catch (_: SecurityException) { false }

    /** Where a kind of notification is shown now; the address of a channel is itself. */
    private fun now(kind: String) = channel(kind, known).let { if (kind == MESSAGES || kind == GROUPS || it == kind || manager.getNotificationChannel(it) != null) it else { voiced(kind, known); it } }

    /** Whether Android shows what goes to this channel: notifications allowed for the app and the channel not switched off. */
    fun allowed(channel: String) = manager.areNotificationsEnabled() && manager.getNotificationChannel(now(channel))?.importance != NotificationManager.IMPORTANCE_NONE

    fun clear(chat: String) { drop(chat); began.remove(chat); rang.remove(chat); listOf("r-", "f-", "m-", "n-", "sos-", "n-chain-", "n-guess-", "wc-").forEach { drop(it + chat) }; summary(without = chat) } // the chat shows the missed call as well
    fun cancel(tag: String) = drop(tag)

    fun intent(target: String) = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse("open:$target")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    fun open(target: String): PendingIntent = PendingIntent.getActivity(app, target.hashCode(), intent(target), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun action(what: String, chat: String, mutable: Boolean): PendingIntent = PendingIntent.getBroadcast(app, (what + chat).hashCode(), Intent(app, ActionReceiver::class.java).setAction(what).putExtra("chat", chat),
        PendingIntent.FLAG_UPDATE_CURRENT or if (mutable && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else if (mutable) 0 else PendingIntent.FLAG_IMMUTABLE)

    companion object {
        internal const val SAID = "games/said"
        private val SAID_OF = MapSerializer(String.serializer(), Said.serializer())
        const val MESSAGES = "messages"; const val GROUPS = "groups"; const val QUIET = "quiet"; const val GAMES = "games"; const val CALLS = "calls"; const val WAKECALL = "wakecall"; const val CALM = "app.relay.CALM"; private const val RINGS_FOR = 60_000L; const val ONGOING = "ongoing"
        /** The news about a reminder this person set. */
        internal const val NUDGED = "u-"
        /** A word about a wake-up that needs nothing from the one who asked. */
        private val GOES_WELL = setOf(Woken.RINGS, Woken.ANSWERED, Woken.SEEN)
        const val MISSED = "missed"; const val REMIND = "remind"; const val CONNECTION = "connection"
        const val MESSAGE = 1; const val LINK = 2; const val CALL = 3; const val PLACE = 4; const val MODEL = 5
        const val REPLY = "reply"; const val READ = "read"
        /** In a note that says already "Your contact": hiding the chat has nothing to take from it. */
        internal const val NAMELESS = "app.relay.nameless"
        /** The group of all chats' notifications, its summary, and what each chat tells the summary. */
        /** A picture in a notification is at most this wide and this high, in dp: with it Android has room for four lines of words. */
        private const val WIDE = 240f
        private const val HIGH = 140f
        const val GROUP = "messages"; const val SUMMARY = "summary"; private const val LINE = "relay.line"; private const val COUNT = "relay.count"
        /** The length of a voice message, as 0:12. */
        fun length(ms: Long): String { val t = (ms + 500) / 1000; return "${t / 60}:${(t % 60).toString().padStart(2, '0')}" }
        /** The way to a new note from the app's sign. */
        const val NOTE = "note"
        private const val ATLAS = "atlas"
        /** Category of the chats in Android's share sheet, as in res/xml/shortcuts.xml. */
        const val SHARE = "app.relay.SHARE"
        private const val CHAT = "chat."
        /** How many chats the share sheet gets. */
        private const val SHARED = 4

        /** What a note says of a reaction: never the own words it belongs to. [who] where the title does not say it, as in a group. */
        fun reacted(emoji: String, who: String? = null, whole: Boolean = true) = (if (who == null) "Reacted $emoji" else "$who reacted $emoji") + if (whole) " to your message" else ""
        /** So long after it has rung a note takes further messages in without ringing again: as long as it hangs down over the screen. */
        internal const val ROW = 5_000L
        /** Madder, the dye of the app itself. */
        const val COLOR = 0xFFBF3D24.toInt()
        private const val DYE = "relay.dye"
        private const val SINCE = "relay.since"
        private val talk = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        /** The channel that messages, groups or anything else is shown in now. */
        fun channel(kind: String, s: Settings): String {
            val id = when (kind) {
                MESSAGES -> "$kind.${s.messageRound}"; GROUPS -> "$kind.${s.groupRound}"; GAMES, MISSED, REMIND -> kind
                Rings.CHANNEL -> "$kind.n" // the first one, without the letter, rang as an alarm: at the volume of the alarm clock, also on silent
                else -> return kind
            }
            return if (s.loudRound == 0) id else "$id.${s.loudRound}"
        }
    }
}

/** Buttons in notifications. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val chat = i.getStringExtra("chat") ?: return
        val done = goAsync()
        c.graph.scope.launch {
            try {
                val e = c.graph.ready()
                when (i.action) {
                    Notifier.READ -> e.chats.read(chat)
                    Notifier.CALM -> { c.graph.notifier.cancel("wc-$chat"); return@launch }
                    Notifier.REPLY -> RemoteInput.getResultsFromIntent(i)?.getCharSequence(Notifier.REPLY)?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        c.graph.notifier.answering(e, chat, it) { e.chats.send(chat, it); e.chats.read(chat) } // the answer shows at once; without a connection it waits in the chat and goes later
                        return@launch
                    }
                }
                c.graph.notifier.clear(chat)
            } catch (x: RuntimeException) { // left or no longer connected meanwhile, or far too long
                if (x is kotlinx.coroutines.CancellationException) throw x
                c.graph.notifier.clear(chat)
                if (i.action == Notifier.REPLY) c.graph.notifier.run { show("n-$chat", when {
                    x.message == "too_long" -> unsent(chat, "It is too long", "It is too long for one message.")
                    x.message == "admins_write" -> unsent(chat, "Only admins write", explain(x))
                    Trouble.storage(x) -> unsent(chat, if (Trouble.of(x) == Trouble.FULL) "This phone is full" else "Please try again", explain(x))
                    else -> unsent(chat, "This chat is closed", "You can no longer write in this chat.")
                }) }
            } finally { done.finish() }
        }
    }
}

/** The makers whose phones write the name of the app, not that of the person, over an opened message. */
internal fun ownHead(maker: String) = maker.lowercase() in setOf("xiaomi", "redmi", "poco", "oneplus", "oppo", "realme", "vivo", "iqoo")
/** Has no width and is not drawn, but makes two names that look the same unlike each other. */
internal const val UNLIKE = "\u200B"

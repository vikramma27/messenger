package app.relay.ui

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.format.Formatter
import app.relay.core.CallEnd
import app.relay.core.CallNote
import app.relay.core.Contact
import app.relay.core.Content
import app.relay.core.FileKind
import app.relay.core.Message
import app.relay.core.MessageKind
import app.relay.core.Notice
import app.relay.core.Place
import app.relay.core.Refused
import app.relay.core.Trouble
import app.relay.core.json
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLException

// What the app says. Plain and short: what happened, and what to do.

fun explain(x: Throwable): String = when (x) {
    is IllegalStateException if x.message == "room_closed" -> "This listening room is closed already."
    is IllegalStateException if x.message == "queue_full" -> "The queue is full. Take something out first."
    is IllegalStateException if x.message == "queue_old" -> "The older app of your contact keeps thirty songs of one room. Close this room and open a new one."
    is IllegalStateException if x.message == "no_ears" -> "The recogniser could not begin. Perhaps the phone has too little memory free now."
    is IllegalStateException if x.message == "no_sound" -> "This is no music or sound file, or it is no longer here."
    is app.relay.core.Attic.NoCopy -> noCopy(x.why)
    is Refused -> when (x.code) {
        "invite_invalid" -> "This invitation has expired or was already used. Ask for a new one."
        "handle_taken" -> "That handle is taken. Choose another one."
        "handle_invalid" -> "Use 3 to 24 letters, digits or underscores, starting with a letter."
        "not_found" -> "Nobody was found."
        "too_many_devices" -> "Five devices are linked already. Remove one first."
        "signup_today" -> "Too many accounts were opened from this internet connection today. Try again tomorrow, or over mobile data."
        "rate_limited" -> "Too many tries. Wait a minute and try again."
        "quota_exceeded" -> "The free service has reached its limit for now. Try again later."
        "too_large" -> "This file is larger than the service allows."
        "pow_required", "pow_invalid" -> "The check at sign-up did not work out. Try again."
        "signup_full" -> "The service takes no new accounts at the moment."
        "small_groups" -> "This service is not ready yet for groups of more than ${app.relay.core.Engine.SMALL_GROUP} people. Up to ${app.relay.core.Engine.SMALL_GROUP} can be in one."
        "old_app" -> "The service needs a newer version of the app. Update the app first."
        "device_removed", "unauthorized", "auth_failed" -> "The service did not recognise this phone."
        "room_full" -> "This table is full."
        "game_started" -> "This game has already started."
        "need_players" -> "More players are needed to start."
        "host_only" -> "Only the person who opened the table can do this."
        "too_many_rooms" -> "You have too many open tables. Finish or leave one first."
        "not_your_turn" -> "It is not your turn."
        "illegal_action", "bad_action" -> "That move is not possible any more. The table has just changed."
        "unknown_word" -> "This word is not in the list. It costs no guess."
        "already_tried" -> "This word was tried here already."
        "word_closed" -> "This word is closed already. Take another one in hand."
        "game_over", "not_playing" -> "This game is over."
        "already_used" -> "This code was already used. Show a new one."
        "too_soon" -> "Somebody did this a moment ago. Wait a little, then try again."
        "is_here" -> "They have the table open already."
        "not_yet" -> "The game has not begun yet."
        "not_done" -> "This round is not over yet."
        "seat" -> "This seat has just changed. Look at the table again."
        "already_yours" -> "This account was opened from this phone already. Try again to go on with it."
        else -> when (x.status) { 404 -> "The service does not have this any more."; 413 -> "This is larger than the service allows."; 507 -> "The free service has reached its limit for now. Try again later."; in 500..599 -> "The service has a problem. Try again in a moment."; 400 -> "The service did not understand this. Update the app, then try again."; else -> "The service did not take this. Try again later." }
    }
    is app.relay.core.ShelfTrouble -> when (x.why) {
        app.relay.core.ShelfTrouble.Why.ASK -> if (x.place == app.relay.work.Way.BLOMP) blompTrouble(x) else if (x.place.isEmpty()) "Google does not let the app into its folder in your Drive. Connect it again." else "Your ${x.place} does not take the name or the password. Type them again under Backup and recovery."
        app.relay.core.ShelfTrouble.Why.FULL -> "Your ${cloudName(x.place)} is full. Free some space there first."
        app.relay.core.ShelfTrouble.Why.BUSY -> if (x.place.isEmpty()) "Google has too much to do at the moment. Try again in a few minutes." else "Your ${x.place} has too much to do at the moment. Try again in a few minutes."
        app.relay.core.ShelfTrouble.Why.GONE -> "It is not in your ${cloudName(x.place)} any more."
        app.relay.core.ShelfTrouble.Why.ODD -> "Your ${cloudName(x.place)} gives an answer the app does not understand. Try again later."
    }
    is SSLException -> "This network does not let the app reach the real service safely. Try another network."
    else -> when (Trouble.of(x)) {
        Trouble.FULL -> "This phone is full. Free some space, then try again."
        Trouble.UNREADABLE -> "This file cannot be read. It may have been moved or deleted."
        Trouble.PHONE -> "Something on this phone went wrong. Try again."
        Trouble.NETWORK -> "No connection to the service. Check your network and try again."
        null -> plain(x)
    }
}

private fun plain(x: Throwable): String = when (x) {
    is SecurityException -> "Android did not allow this. Check the app's permissions."
    else -> when (x.message) {
        "left" -> "You are no longer in this group."
        "not_connected" -> "You are not connected with this person any more."
        "admin_only" -> "Only a group admin can do this."
        "admins_write" -> "Only admins write in this group."
        "last_admin" -> "Make somebody else admin first."
        "creator" -> "The person who made the group stays in it, as an admin."
        "closed" -> "This poll is closed."
        "too_many" -> "A group can have up to ${app.relay.core.Engine.MAX_GROUP} people."
        "too_many_nudges" -> "You have set as many reminders here as one chat can hold. Stop one first."
        "patches_a_day" -> "Ten patches are sewn on today. The next one can come tomorrow."
        "guess_three" -> "Three different things are needed."
        "thread_title" -> "Give the countdown a title."
        "thread_days" -> "A countdown has at least one day and at most ${app.relay.core.Threads.DAYS}."
        "thread_past" -> "The first day has already come. Choose the days anew."
        "thread_bare" -> "Tie something into at least one knot first."
        "thread_many" -> "${app.relay.core.Threads.MOST} countdowns are running in this chat. Let one end first."
        "thread_not_yours" -> "Only whoever made this countdown can do that."
        "thread_taken" -> "Somebody else has filled this knot already."
        "thread_late" -> "The day of this knot has come. It stays as it is."
        "thread_empty" -> "There is nothing in it yet."
        "thread_shut" -> "This knot cannot be opened yet."
        "thread_answer" -> "Write an answer first."
        "chain_many" -> "Five threads are running in this chat. Finish one first."
        "garden_many" -> "There are ${app.relay.core.GardenShelf.MOST} gardens already. Give one away first."
        "chain_turn" -> "The other one is at work on this thread: it is not your turn yet."
        "chain_over" -> "This thread is finished."
        "chain_twice" -> "This word is in the thread already."
        "chain_letter" -> "The word has to begin with the last letter of the one before."
        "chain_word" -> "This word does not fit this thread."
        "too_many_wakes" -> "You have asked for as many wake-ups here as one chat can hold. Take one back first."
        "no_space" -> "There is not enough free space on this phone."
        "empty" -> "There is nothing to send yet."
        "too_long" -> "This text is too long for one message."
        "wrong_key" -> "That key does not open this backup. Check each group. If the key is right, the file is damaged."
        "wrong_file" -> "This is not a backup made by this app, or it is damaged."
        "newer_app" -> "This backup was made by a newer version. Update the app first."
        "damaged" -> "The copy arrived damaged. Try again."
        "link_over" -> "The time for this code is over. Show a new one and try again."
        "link_late" -> "Nobody confirmed on the other phone in time. Show a new code there."
        "old_chats", "other_account" -> "This phone still has the chats of another account."
        "files_gone" -> "The photo or file of this message is no longer on this phone, so it cannot be sent again."
        "link_stopped" -> "The other phone stopped the linking. Show a new code there to try again."
        "past" -> "Choose a time that is still to come."
        "gone" -> "This message is not there any more."
        "too_late" -> "A message can be changed for 24 hours after it was sent."
        "already_sent" -> "It has already gone out."
        "yourself" -> "That is your own code."
        "pin_taken" -> "Choose a different PIN."
        "short_pin" -> "Use at least 4 digits."
        "speech_language" -> "Android has not downloaded this language for speech yet. Add it in Android's settings under voice input."
        "speech" -> "Nothing was understood. Try again."
        else -> "That did not work. Try again."
    }
}

/** Why a message did not go: one sentence, see [app.relay.core.Engine.WHY]. */
fun notSent(why: String?): String = when (why) {
    "too_large" -> "It is larger than the service takes. Send it smaller, or in parts."
    "refused" -> "The service did not take it. Try again; if that fails, delete it."
    "limit" -> "The free service has reached its limit for now. The app keeps trying by itself."
    "gone" -> "This account no longer exists."
    "undelivered" -> "Not delivered: the phone was not reached for 30 days."
    "upload" -> "A file of it could not be sent."
    "admins" -> "Not sent: only admins write in this group now."
    else -> "It could not be sent."
}

/** What the place where the copy lies is called, after "your" and "in". [place]: see [app.relay.core.Shelf.place]; empty for Google Drive. */
fun cloudName(place: String) = place.ifEmpty { "Google Drive" }
/** The same, where it was called by its whole name a moment ago. */
fun cloudShort(place: String) = place.ifEmpty { "Drive" }

/** Title and sentence when backups do not run; the same in the chat list and the notification. [place]: where the copy lies. */
fun backupTrouble(h: app.relay.work.Backups.Health, last: Long, place: String = ""): Pair<String, String> = when (h) {
    app.relay.work.Backups.Health.NONE -> "Backups are not running" to "Choose where they are kept. Until the first one is written, your chats are only on this phone."
    app.relay.work.Backups.Health.FOLDER -> "Backups have stopped" to "The folder for them can no longer be opened. Choose it again."
    app.relay.work.Backups.Health.ASK -> if (place.isEmpty()) "Google Drive has to be allowed again" to "The copy in your Drive has stopped. Open Backup and connect it again." else "Your $place needs its password again" to "The copy there has stopped. Open Backup and type the name and the password again."
    app.relay.work.Backups.Health.FULL -> "Your ${cloudName(place)} is full" to "The copy of your chats cannot grow any more. Free some space there, or leave photos and files out."
    app.relay.work.Backups.Health.CODE -> "Your backup needs a new code" to "Too many wrong codes were tried, so the old one no longer opens the copy. Open Backup and choose a new one."
    app.relay.work.Backups.Health.LATE -> (if (last == 0L) "No backup yet" else if (last > System.currentTimeMillis()) "No backup for some days" else "No backup since ${worded(last, "dMMMM")}") to "The newer ones could not be written. Open Backup to see why."
}

/** The line under "Backup and recovery" in the settings. */
fun backupLine(h: app.relay.work.Backups.Health?, last: Long, c: Context, now: Long = System.currentTimeMillis(), place: String = ""): String = when {
    h == null -> if (last > 0) "Last one ${moment(c, last)}" else "None yet"
    h != app.relay.work.Backups.Health.NONE && h != app.relay.work.Backups.Health.LATE && h != app.relay.work.Backups.Health.FOLDER -> backupTrouble(h, last, place).first
    last == 0L || last > now -> "Not running" // a day still to come: the clock was wrong when the last one was written
    else -> "Not running since ${worded(last, "dMMMM")}"
}

/** One line for lists and notifications. */
fun preview(m: Message, file: Int): String = when {
    m.deleted -> "Message deleted"
    m.kind == MessageKind.CALL -> json.decodeFromString(CallNote.serializer(), m.extra).let { callWords(it, m.mine) }
    m.kind == MessageKind.PLACE -> if ((json.decodeFromString(Content.serializer(), m.extra) as Place).until > 0) "Live location" else "Location"
    m.kind == MessageKind.GAME -> "Game invitation"
    m.kind == MessageKind.POLL -> "Poll: ${m.body}"
    m.kind == MessageKind.LIST -> "List: ${m.body}"
    m.kind == MessageKind.WAKE -> if (m.body.isEmpty()) "Wake-up" else "Wake-up: ${m.body}"
    m.kind == MessageKind.CARD -> "Contact: ${m.body}"
    m.kind == MessageKind.MEET -> "Event: ${m.body}"
    m.kind == MessageKind.NEWER -> "Update the app to see this message"
    m.kind == MessageKind.NOTICE -> json.decodeFromString(Notice.serializer(), m.extra).let { when (it.what) { // only what is told outside the app; who did it stands beside it
        Notice.OFF -> "Called off: ${it.value.substringAfter(' ')}"; Notice.MOVED -> "New time or place: ${it.value.substringAfter(' ')}"
        "added" -> "Added you to the group"; "joinAsk" -> "Asks to join the group"; else -> ""
    } }
    m.kind == MessageKind.LOST -> "Waiting for this message"
    m.body.isNotBlank() -> bare(m.body).replace('\n', ' ')
    else -> when (file) { FileKind.IMAGE -> "Photo"; FileKind.VIDEO -> "Video"; FileKind.VOICE -> "Voice message"; FileKind.AUDIO -> "Audio"; FileKind.STICKER -> "Sticker"; -1 -> ""; else -> "Document" }
}

fun callWords(c: CallNote, mine: Boolean): String {
    val kind = if (c.video) "video call" else "voice call"
    return when {
        c.end == CallEnd.DONE -> (if (mine) "Outgoing " else "Incoming ") + kind
        c.end == CallEnd.ELSEWHERE -> "Answered on another device"
        mine -> if (c.end == CallEnd.DECLINED) "Declined $kind" else if (c.end == CallEnd.FAILED) "Failed $kind" else "No answer"
        c.end == CallEnd.DECLINED -> "Declined $kind"
        else -> "Missed $kind"
    }
}

fun gameName(kind: String) = when (kind) { "ludo" -> "Homeward"; "vannam" -> "Shades"; "words" -> "Hushword"; "beads" -> "Beadfall"; "carrom" -> "Rosewood"; "pairs" -> "Twofold"; "boxes" -> "Hemline"; else -> "Game" }

/** Lines the app writes into a chat. [name] turns an account id into "You" or a name. */
fun noticeWords(n: Notice, name: (String) -> String): String {
    val a = n.who.firstOrNull()?.let(name) ?: ""
    val you = a == "You"
    fun rest() = n.who.drop(1).map(name).map { if (it == "You") "you" else it }.let { if (it.size > 3) it.take(2).joinToString(", ") + " and ${it.size - 2} others" else it.joinToString(" and ") }
    return when (n.what) {
        "friends" -> "You are connected. Messages and calls are encrypted end to end."
        "bye" -> "$a has ended the connection."
        "gone" -> "$a no longer has an account. Messages cannot reach them."
        "moved" -> if (you) "You have a new account. Your contacts and groups learn it by themselves; your safety code stays the same." else "$a has a new account. The safety code is the same, so it is still them."
        "key" -> "The safety code with $a has changed. They may have a new phone."
        "created" -> "$a created the group"
        "added" -> "$a added ${rest()}"
        "joinAsk" -> "$a asks to join with the group's link. Admins let people in under Link in the group's info."
        "removed" -> "$a removed ${rest()}"
        "removedMe" -> "$a removed you from the group"
        "left" -> if (n.value == Notice.QUIETLY) "$a left the group quietly. Only admins see this." else "$a left the group"
        "title" -> "$a renamed the group to \u201c${n.value}\u201d"
        "about" -> "$a changed the description"
        "timer" -> (n.value.toIntOrNull() ?: 0).let { if (it == 0) "$a turned off disappearing messages" else "$a set messages to disappear after ${span(it)}" }
        "pinned" -> "$a pinned a message"
        "nudge" -> "$a set a reminder"
        Notice.OFF -> "$a called off \u201c${n.value.substringAfter(' ')}\u201d"
        Notice.MOVED -> "$a changed when or where \u201c${n.value.substringAfter(' ')}\u201d is"
        "quiet" -> "$a let only admins write. Everybody can still read, react and vote."
        "loud" -> "$a let everybody write again"
        else -> if (you) "You changed the chat" else "$a changed the chat"
    }
}

fun span(seconds: Int): String = when {
    seconds < 60 -> plural(seconds, "second")
    seconds < 3600 -> plural(seconds / 60, "minute")
    seconds < 86_400 -> plural(seconds / 3600, "hour")
    seconds < 604_800 -> plural(seconds / 86_400, "day")
    else -> plural(seconds / 604_800, "week")
}

fun plural(n: Int, word: String) = plural(n, word, "${word}s")
fun plural(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

/** A date with exactly these parts, in the order and words of the phone's language. */
fun worded(at: Long, parts: String): String = DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), parts), at).toString()
/** The time as this phone writes it; "3:11" is never torn from its "PM" at the end of a line. */
fun clock(c: Context, at: Long): String = DateFormat.getTimeFormat(c).format(Date(at)).replace(Regex(" (?=[AaPp]\\.?[Mm]\\.?$)"), "\u00A0")
fun day(at: Long, now: Long = System.currentTimeMillis()): String {
    val ago = daysAgo(at, now)
    return when {
        ago == 0L -> "Today"
        ago == 1L -> "Yesterday"
        ago == -1L -> "Tomorrow"
        ago in -6..-2 -> pattern("EEEdMMM", at)
        ago in 2..6 -> pattern("EEEE", at)
        else -> pattern(if (year(at) == year(now)) "d MMM" else "d MMM yyyy", at)
    }
}

/** Time today, otherwise the day: for lists. */
fun moment(c: Context, at: Long, now: Long = System.currentTimeMillis()) = if (at == 0L) "" else if (daysAgo(at, now) == 0L) clock(c, at) else day(at, now)
fun dayAndTime(c: Context, at: Long) = "${day(at)}, ${clock(c, at)}"

/** The same inside a sentence: "today, 9:22". */
fun dayAndTimeIn(c: Context, at: Long) = dayAndTime(c, at).let { if (it.startsWith("Today") || it.startsWith("Tomorrow") || it.startsWith("Yesterday")) it.replaceFirstChar(Char::lowercase) else it }

private fun pattern(p: String, at: Long) = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), p), at).toString()
private fun year(at: Long) = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR)
private fun daysAgo(at: Long, now: Long): Long {
    fun start(t: Long) = Calendar.getInstance().run { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); timeInMillis }
    return Math.round((start(now) - start(at)) / 86_400_000.0)
}

fun length(millis: Long): String = DateUtils.formatElapsedTime(millis / 1000)
fun size(c: Context, bytes: Long): String = Formatter.formatShortFileSize(c, bytes)

/** Exactly when: today the time, in the last week the day with the time, before that the day. */
fun seen(c: Context, who: Contact, online: Boolean, now: Long = System.currentTimeMillis()): String = when {
    online -> "online"
    who.seenAt == 0L -> ""
    daysAgo(who.seenAt, now) == 0L -> "last here at " + clock(c, who.seenAt)
    daysAgo(who.seenAt, now) == 1L -> "last here yesterday, " + clock(c, who.seenAt)
    daysAgo(who.seenAt, now) in 2..6 -> "last here " + day(who.seenAt, now) + ", " + clock(c, who.seenAt)
    else -> "last here " + day(who.seenAt, now)
}

/** Why a photo, video or file did not load, and that a tap tries again. */
fun notLoaded(why: String?, place: String = ""): String = when (why) {
    app.relay.core.LoadTrouble.FULL -> Attach.FULL
    app.relay.core.LoadTrouble.OFFLINE -> "No connection. Tap it again once you are online."
    app.relay.core.LoadTrouble.GONE -> "No phone in this chat has this file any more."
    app.relay.core.LoadTrouble.CLOUD -> if (place.isNotEmpty()) "It lies in your $place, and that does not take the name or the password any more. Type them again under Backup and recovery." else "It lies in your Google Drive, and Google asks you to allow this app its folder there again. You find that under Backup and recovery."
    app.relay.core.LoadTrouble.BEYOND -> notLoaded(app.relay.core.LoadTrouble.CLOUD)
    app.relay.core.LoadTrouble.DAMAGED -> "It arrived damaged. Tap it to try again."
    app.relay.core.LoadTrouble.PHONE -> "Something on this phone went wrong. Tap it to try again."
    else -> "The file could not be loaded. Tap it to try again."
}

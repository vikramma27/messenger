package app.relay.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.Base64

/**
 * What travels inside the encryption. The server never sees any of this.
 * Unknown fields are ignored and unknown kinds are skipped, so newer and older
 * versions of the app can talk to each other.
 */
@Serializable
data class Packet(
    val id: String,
    val at: Long,
    val body: Content,
    /** Set for group conversations. */
    val group: String? = null,
    /** Set only on copies for the sender's own other devices: the conversation it belongs to. */
    val chat: String? = null,
    /** Something a person sees. An app too old for its kind shows "a newer app is needed" instead of nothing. */
    val shows: Boolean = false,
)

@Serializable
sealed interface Content

@Serializable @SerialName("text")
data class Text(
    val text: String = "",
    val files: List<FileRef> = emptyList(),
    val reply: Quote? = null,
    val mentions: List<Mention> = emptyList(),
    val link: LinkCard? = null,
    val forwarded: Int = 0,
    val timer: Int = 0,
    /** Only on the way, see [Packet.toBytes]: files that go straight from phone to phone, with the words that belong to them. */
    val far: Far? = null,
    /** Beside the picture of somebody's walk, see [WalkCard]. */
    val walk: WalkCard? = null,
    /** It belongs to one thing of a shared list, see [Memory]. */
    val memory: Memory? = null,
    /** It begins a word chain, see [Plays]. */
    val play: Play? = null,
    /** Something to open and go on with, see [WorldCard]. */
    val world: WorldCard? = null,
) : Content

/** What a message with files too large for the service really says. An older app leaves this out, and shows the plain words beside it. */
@Serializable
data class Far(val text: String = "", val files: List<FileRef> = emptyList(), val mentions: List<Mention> = emptyList(), val link: LinkCard? = null)

@Serializable
data class FileRef(
    val kind: Int, val mime: String, val size: Long, val blob: String, val key: String, val hash: String,
    val name: String = "", val width: Int = 0, val height: Int = 0, val millis: Long = 0,
    val wave: String = "", val thumb: String = "", val once: Boolean = false,
)

/** [thumb]: the tiny picture of a quoted photo, video or status, so the answer shows what it answers. */
@Serializable data class Quote(val id: String, val who: String, val text: String, val kind: Int = -1, val thumb: String = "", /** It quotes a status, not a message. */ val status: Boolean = false)
/** As a message keeps it, and back. */
internal fun Quote?.text() = this?.let { json.encodeToString(Quote.serializer(), it) }.orEmpty()
internal fun Message.quoted(): Quote? = if (reply.isEmpty()) null else runCatching { json.decodeFromString(Quote.serializer(), reply) }.getOrNull()
/**
 * A photo, a video or words that belong to one thing of a shared list: together they are its journal. It is a message like any other, so it is sealed, sent,
 * fetched and copied as they are, and an older app shows it in the chat. It never disappears by itself. [day]: when it happened, in days since 1970;
 * 0: on the day it was sent.
 */
@Serializable data class Memory(val list: String, val item: String, val day: Int = 0) {
    companion object {
        /** So every one of them begins in what a message carries. Inside a text the quotes would be written differently. */
        const val MARK = "\"memory\":{\"list\":\""
        private val NAME = Regex("[A-Za-z0-9_-]{1,64}")
        private const val DAY = 24 * 3_600_000L
    }
    /** As another phone sent it: names that can be names, and no day that is still to come. */
    fun safe(now: Long): Memory? = takeIf { NAME.matches(list) && NAME.matches(item) }?.copy(day = day.takeIf { it in 1..(now / DAY + 1).toInt() } ?: 0)
}
/** A greeting that went out by itself, see [Nears]: it stands where a list would, so that an older app shows the words alone. */
fun Memory.greets() = list == Nears.GREETING
/** What of a list this message belongs to, if it does. */
fun Message.memory(): Memory? = if (kind != MessageKind.TEXT || Memory.MARK !in extra) null else runCatching { json.decodeFromString(Extra.serializer(), extra).memory }.getOrNull()
@Serializable data class Mention(val who: String, val from: Int, val to: Int)
@Serializable data class LinkCard(val url: String, val title: String, val about: String = "", val image: String = "")

/** A card as another phone sent it, made safe to show and to open: only a web address that stands in the words, with words of a sensible length. */
fun LinkCard.safeIn(text: String): LinkCard? =
    takeIf { (url.startsWith("https://", true) || url.startsWith("http://", true)) && url.length <= 2048 && text.contains(url) }?.copy(title = title.take(200), about = about.take(400))

@Serializable @SerialName("edit") data class EditText(val target: String, val text: String, val mentions: List<Mention> = emptyList()) : Content
@Serializable @SerialName("delete") data class Delete(val target: String) : Content
/** Stands in for a kind of message that only a newer app knows. Never sent. */
@Serializable @SerialName("newer") data object Newer : Content
/** A view-once photo or video was shown: to its sender, and to the other phones of the one who looked. Older apps leave it out. */
@Serializable @SerialName("onceOpened") data class OnceOpened(val target: String) : Content
/** Voice messages were listened to: to who sent them (with read receipts on), and to the other phones of the one who listened. Older apps leave it out. */
@Serializable @SerialName("heard") data class Heard(val ids: List<String>) : Content
/** A null emoji takes the reaction back. */
/** Pinned for everybody in the chat. */
@Serializable @SerialName("pin") data class Pin(val target: String, val on: Boolean, /** The pin ends by itself at this time; 0: never. */ val until: Long = 0) : Content
@Serializable @SerialName("react") data class React(val target: String, val emoji: String? = null) : Content
@Serializable @SerialName("receipt") data class Receipts(val read: Boolean, val ids: List<String>) : Content
/**
 * Somebody writes. Newer apps add a coarse rhythm: [pace] 1 (slow) to 4 (quick), 0 when not said; [undo] when most of it was
 * taken back; [kind] what is made ("voice", "photo", "draw", "sticker"; nothing for words). Never letters, lengths or exact times.
 * Older apps read [on] and [voice] only and leave the rest.
 */
@Serializable @SerialName("typing") data class Typing(val on: Boolean, val voice: Boolean = false, val pace: Int = 0, val undo: Boolean = false, val kind: String? = null) : Content

/** What somebody is making while the others see their thread being worked. */
enum class Writes(val wire: String?) {
    TEXT(null), VOICE("voice"), PHOTO("photo"), DRAW("draw"), STICKER("sticker");
    companion object { fun of(t: Typing) = entries.firstOrNull { it.wire != null && it.wire == t.kind } ?: if (t.voice) VOICE else TEXT }
}

/**
 * The rhythm of writing in four steps, worked out on the writing phone and never kept. The rate is edits a second over the
 * time since the last signal (at least three seconds); the edges of the steps are moved by chance each time, so the same pace
 * can land one step up or down and nothing finer can be read from a row of signals.
 */
object Rhythm {
    const val GAP = 3_000L
    const val STEADY = 2
    private val edges = floatArrayOf(1.2f, 3f, 5.5f)
    fun step(edits: Int, ms: Long, chance: Float = kotlin.random.Random.nextFloat()): Int {
        val rate = edits * 1000f / ms.coerceIn(GAP, 12_000L) * (0.85f + 0.3f * chance)
        return 1 + edges.count { rate >= it }
    }
}
@Serializable @SerialName("presence") data class Presence(val online: Boolean, val seen: Long = 0) : Content
@Serializable @SerialName("profile") data class ProfileCard(val name: String, val handle: String, val about: String = "", val avatar: FileRef? = null, /** Null from an app that knows no marks: the mark stays as it was. */ val mark: String? = null) : Content

/** Starts or accepts a contact. [secret] comes from the other person's code and lets their app accept at once. */
@Serializable @SerialName("hello") data class Hello(val me: ProfileCard, val accept: Boolean = false, val secret: String? = null, val note: String = "") : Content
@Serializable @SerialName("bye") data object Bye : Content

/**
 * What a person drew when they signed up, and their colour: "3|12,40 14,38 20,35;60,60 61,62".
 * Up to six lines on a sheet of 100 by 100. Everything else is refused, so nobody can send a broken one.
 */
object Mark {
    private val FORM = Regex("[0-7](\\|\\d{1,3},\\d{1,3}( \\d{1,3},\\d{1,3})*(;\\d{1,3},\\d{1,3}( \\d{1,3},\\d{1,3})*){0,5})?")
    const val LONGEST = 1_200
    fun checked(s: String) = s.takeIf { it.length <= LONGEST && FORM.matches(it) }.orEmpty()
    fun of(dye: Int, lines: List<List<Pair<Int, Int>>>) = checked("$dye" + if (lines.isEmpty()) "" else "|" + lines.take(6).joinToString(";") { l -> l.joinToString(" ") { "${it.first},${it.second}" } })
    fun dye(s: String): Int? = s.firstOrNull()?.digitToIntOrNull()

    // For an invitation: its square code must stay easy to scan, so a sign goes as two letters a point and with [BRIEF] points at most.
    private const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private const val BRIEF = 30
    fun brief(s: String): String {
        val whole = checked(s).ifEmpty { return "" }
        val lines = lines(whole); val step = (lines.sumOf { it.size } + BRIEF - 1) / BRIEF
        return whole.take(1) + lines.joinToString("") { l ->
            "." + l.filterIndexed { i, _ -> i % step == 0 || i == l.lastIndex }.joinToString("") { (x, y) -> "${LETTERS[(x * 63 + 50) / 100]}${LETTERS[(y * 63 + 50) / 100]}" }
        }
    }
    /** What [brief] made, as a mark again. Empty for anything else. */
    fun unbrief(s: String): String = runCatching {
        if (s.isEmpty() || s.length > 100) "" else of(s.substringBefore('.').single().digitToInt(), s.split('.').drop(1).map { l ->
            require(l.length % 2 == 0 && l.isNotEmpty()); l.chunked(2).map { p -> p.map { c -> LETTERS.indexOf(c).also { i -> require(i >= 0) }.let { i -> (i * 100 + 31) / 63 } }.let { it[0] to it[1] } }
        })
    }.getOrDefault("")
    fun lines(s: String): List<List<Pair<Int, Int>>> = s.substringAfter('|', "").split(';').filter { it.isNotEmpty() }.map { l -> l.split(' ').map { p -> p.substringBefore(',').toInt().coerceAtMost(100) to p.substringAfter(',').toInt().coerceAtMost(100) } }
}

@Serializable
data class Person(val id: String, val name: String, val handle: String, val key: String, val admin: Boolean = false)

/** The whole group, sent by an administrator at every change. The highest revision wins. */
@Serializable @SerialName("group")
data class GroupState(
    val rev: Long, val title: String, val people: List<Person>, val about: String = "", val avatar: FileRef? = null,
    // The settings that came after the first version are null when the sender's app does not know them: they then stay as they were.
    val timer: Int = 0, /** A temporary room erases itself on every phone at this time. */ val until: Long = 0, /** -1: none. */ val dye: Int? = null,
    /** Who made the group; no later admin can remove them or take their right. Empty in groups from older apps. */ val creator: String = "",
    /** [Everyone.ADMINS]: only admins may name everybody at once. */ val everyone: Int? = null,
    /** Only admins write; the others read, react and vote. Every phone that receives keeps to it. Older apps leave it aside. */ val quiet: Boolean? = null,
    /** The revisions its writer knew, see [Groups]. Null from an older app: it replaces everything before it. */ val knows: List<Long>? = null,
    /** Who wrote each of [knows], in the same order: two people can have made the same revision. Null from an older app, empty where nobody is known. */ val whose: List<String>? = null,
) : Content

/**
 * Who may do what in a group. The column `everyone` of a chat holds both: the lowest bit says who names everybody at once,
 * [QUIET] that only admins write.
 */
object Everyone {
    const val ALL = 0; const val ADMINS = 1; /** The [Mention.who] that names everybody in a group. */ const val WHO = "*"
    const val QUIET = 2
    fun naming(everyone: Int) = everyone and 1
    fun quiet(everyone: Int) = everyone and QUIET != 0
}

/** [quiet]: only the admins are to see a line about it. Every member's phone hears it all the same, or it would go on writing to somebody who left; apps before 1.2 do not know the word and show their usual line. */
@Serializable @SerialName("leave") data class Leave(val quiet: Boolean = false) : Content
/** [default]: the sender's choice for every new chat, sent when the chat began; where both sides have one, the shorter counts. */
@Serializable @SerialName("timer") data class Timer(val seconds: Int, val default: Boolean = false) : Content

@Serializable @SerialName("call")
data class CallSignal(
    val call: String, val what: String, // ring, offer, answer, ice, accept, reject, busy, hangup, state
    val video: Boolean = false, val sdp: String = "", val ice: List<Ice> = emptyList(), val people: List<String> = emptyList(),
    /** Addresses one device, because every pair of phones in a call has its own connection. */
    val device: Long = 0, val muted: Boolean = false, val camera: Boolean = false,
    /** "table": a game table set up from the call, for everybody in it. */
    val table: GameInvite? = null,
    /** What the app that says this can do in a call; 0: version 1.1.0 or older, which holds up to six people and films with up to four; 2: it shows when what is said is written down as captions. */
    val can: Int = 0,
    /** The call waits at the one who says this, for instance behind an ordinary phone call. Older apps read [muted], which is said with it. */
    val held: Boolean = false,
) : Content

@Serializable data class Ice(val mid: String, val line: Int, val sdp: String)

@Serializable @SerialName("story") data class StoryPost(val text: String = "", val style: Int = 0, val file: FileRef? = null, val hours: Int = 24,
    /** It is for this person alone, see [OnePerson]. An older app shows it without saying so. */ val only: String? = null) : Content
@Serializable @SerialName("storySeen") data class StorySeen(val target: String) : Content

@Serializable @SerialName("place")
data class Place(val lat: Double, val lon: Double, val accuracy: Float = 0f, val label: String = "", /** Live sharing ends at this time. */ val until: Long = 0,
    /** A small map picture made by the sender's phone, so that the receiver asks no map server. */ val map: String = "",
    /** The middle of that picture; a shared position may have moved on since. */ val mapLat: Double = 0.0, val mapLon: Double = 0.0) : Content
@Serializable @SerialName("placeMove") data class PlaceMove(val target: String, val lat: Double, val lon: Double, val accuracy: Float, val until: Long) : Content

/** Somebody to write or call: from the phone's address book, from the circle, or both. With [person] the other side can connect right away. */
@Serializable @SerialName("card")
data class PersonCard(val name: String, val phones: List<String> = emptyList(), val mails: List<String> = emptyList(), val person: Person? = null) : Content

/** Something to meet for. The answers are votes: 0 comes, 1 perhaps, 2 cannot. */
@Serializable @SerialName("meet")
data class Meet(val title: String, val from: Long, val to: Long = 0, val where: String = "", val note: String = "", val place: Place? = null, val off: Boolean = false) : Content
@Serializable @SerialName("meetMove") data class MeetMove(val target: String, val meet: Meet) : Content

/** [clock]: seconds for a turn when the invitation was made, 0 no timer, -1 not told (older apps). */
@Serializable @SerialName("game") data class GameInvite(val room: String, val game: String, val secret: String, val clock: Int = -1) : Content
@Serializable @SerialName("poll") data class Poll(val question: String, val options: List<String>, val many: Boolean = false, /** Set on the phones when the poll was closed; never sent. */ val closed: Boolean = false, /** When it closes by itself, 0 never. An older app does not know it: a choice made there afterwards does not count here. */ val until: Long = 0) : Content {
    /** Whether nobody can choose any more at this moment. */
    fun over(at: Long) = closed || until in 1..at
}
@Serializable @SerialName("vote") data class Vote(val target: String, val picks: List<Int>) : Content
/** The one who asked closes the poll: no more votes count. */
@Serializable @SerialName("pollEnd") data class PollEnd(val target: String) : Content

/**
 * Shared lists: every item carries its own time and the newest change wins, so phones agree without a server.
 * [kind] ([Shared]) is null from older apps and never changes once known: an older app keeps a to-do or a note as a plain list.
 */
@Serializable @SerialName("list") data class ListState(val list: String, val title: String, val at: Long, val gone: Boolean = false, val kind: Int? = null) : Content
@Serializable @SerialName("item")
data class ListEntry(val list: String, val item: String, val text: String, val done: Boolean, val order: Double, val at: Long, val gone: Boolean = false, /** When it was ticked off; 0: not told, or not done. */ val doneAt: Long = 0) : Content

/**
 * The words of a shared note. [base] is the version it was written over. Two versions written over the same one are both kept:
 * the newer stays the note, what only the older one says is kept beside it ([other]) until somebody takes it in or leaves it out.
 */
@Serializable @SerialName("note")
data class NoteState(val list: String, val text: String, val at: Long, val base: Long, val other: String = "", val otherWho: String = "", val otherAt: Long = 0) : Content

/**
 * A reminder in a chat, for some or all of its people. Times are on the wall clock of each person reminded: [times] in minutes
 * of the day, [start] and [end] as days since 1970 ([end] 0: no end). The newest version ([at]) wins.
 */
@Serializable @SerialName("nudge")
data class NudgeState(val id: String, val text: String, val people: List<String>, val times: List<Int>, val repeat: Int, val days: Int, val start: Long, val end: Long,
    val at: Long, val by: String, val gone: Boolean = false) : Content

/** What a reminded phone tells about a reminder: which version it has, how the last time went ([slot], [state]) and what stops it ringing ([flags]). */
@Serializable @SerialName("nudgeMark")
data class NudgeMark(val id: String, val seen: Long, val slot: Long = 0, val state: Int = 0, val stateAt: Long = 0, val flags: Int = 0, val zone: String = "", val offset: Int = 0) : Content

/** The one who set reminder [id] asks that it rings once more for its time [slot], because it was not answered. Older apps leave it. */
@Serializable @SerialName("nudgeAgain") data class NudgeAgain(val id: String, val slot: Long, val at: Long) : Content

/**
 * One person asks to wake the other, see [Wakes]. [minute] of the day on the clock of the one who sleeps, [start] the day since 1970, [voice] the message
 * with the recording for the morning. The newest version ([at]) wins.
 */
@Serializable @SerialName("wake")
data class WakeState(val id: String, val minute: Int, val repeat: Int, val days: Int, val start: Long, val kind: Int = 0, val text: String = "", val voice: String = "", val at: Long, val gone: Boolean = false,
    /** See [WakeMore]. */ val call: Boolean = false, val alone: Boolean = false) : Content

/** What the phone that rings tells: whether its person agreed ([yes]) to the version [seen], how the last morning went, and what keeps it from ringing. */
@Serializable @SerialName("wakeMark")
data class WakeMark(val id: String, val seen: Long, val yes: Int = 0, val state: Int = 0, val stateAt: Long = 0, val until: Long = 0, val flags: Int = 0, val zone: String = "", val offset: Int = 0,
    val steps: Int = 0, val shares: Boolean = false, val said: Long = 0) : Content

/** Asks for everything shared in a chat: lists, notes and reminders. A newcomer asks, and a phone whose app was too old to keep them. */
@Serializable @SerialName("sharedAsk") data class SharedAsk(val all: Boolean = true) : Content

/** Asks the sender to send messages again that could not be opened. */
@Serializable @SerialName("resend") data class Resend(val ids: List<String>) : Content

/**
 * An old file that this phone misses; the service has forgotten it. With [device] 0 the question is who still has it,
 * otherwise that phone is asked to send it. [hash] names the file among those of the message [target].
 */
@Serializable @SerialName("want") data class Want(val target: String, val hash: String, val device: Int = 0) : Content
/** The answer to [device]: whether this phone has the file, and in [blob] where it lies once it was sent again. */
@Serializable @SerialName("have") data class Have(val target: String, val hash: String, val device: Int, val has: Boolean, val blob: String = "") : Content

/**
 * What two phones say to each other when a large file goes straight from one to the other, see [Straight]. [what]: "ask" (who has it?),
 * "here", "later" with [why], "none", "offer" and "answer" with the way to the phone in [sdp], "bye", "got". [device]: the phone it is for, 0 all.
 */
@Serializable @SerialName("hand")
data class Hand(val what: String, val target: String, val hash: String, val device: Int = 0, val line: String = "", val sdp: String = "", val why: String = "") : Content

/** Between the devices of one person. */
/** What a phone got or sent while the new one, [to], was being let in, as it was then: from [from], under the name [wire], with the service's time [at]. */
@Serializable @SerialName("past") data class Past(val from: String, val device: Int, val at: Long, val wire: String, val packet: Packet, val to: Int = 0) : Content
@Serializable @SerialName("syncRead") data class SyncRead(val chat: String, val at: Long) : Content
@Serializable @SerialName("syncErase") data class SyncErase(val ids: List<String> = emptyList(), val chat: String? = null, val whole: Boolean = false) : Content
@Serializable @SerialName("syncContact") data class SyncContact(val person: Person, val about: String, val state: Int, val alias: String? = null, /** Null: as before. */ val mark: String? = null,
    /** What somebody blocked was before, so that taking the block away on another phone makes them that again. Null: an app that does not say it. */ val was: Int? = null) : Content

object FileKind { const val IMAGE = 0; const val VIDEO = 1; const val VOICE = 2; const val AUDIO = 3; const val FILE = 4; const val STICKER = 5 }

val json = Json { ignoreUnknownKeys = true; classDiscriminator = "t"; explicitNulls = false; encodeDefaults = false }

private const val BLOCK = 160

/** Hides the exact length: every message is filled up to a multiple of 160 bytes. */
fun Packet.toBytes(): ByteArray {
    val raw = json.encodeToString(Packet.serializer(), outward()).encodeToByteArray()
    return raw.copyOf((raw.size / BLOCK + 1) * BLOCK).also { it[raw.size] = 0x80.toByte() }
}

/** Null when a newer app sent something this version does not know. Broken data throws. */
fun packetOf(bytes: ByteArray): Packet? {
    val end = bytes.indexOfLast { it != 0.toByte() }
    require(end >= 0 && bytes[end] == 0x80.toByte()) { "bad padding" }
    val text = bytes.decodeToString(0, end)
    return runCatching { json.decodeFromString(Packet.serializer(), text).inward() }.getOrElse {
        val o = json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject // not even JSON: throw
        fun f(k: String) = (o?.get(k) as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString || k == "at" || k == "shows" }?.content
        if (o == null || f("shows") != "true") return null
        Packet(f("id") ?: return null, f("at")?.toLongOrNull() ?: return null, Newer, f("group"), f("chat"), true)
    }
}

/** Large files stand apart on the way, so that an older app shows words that say what to do instead of a file it can never get. */
private fun Packet.outward(): Packet = when (val b = body) {
    is Past -> copy(body = b.copy(packet = b.packet.outward()))
    is Text -> if (b.play?.chain != null) copy(body = b.copy(text = b.play.plain, files = emptyList())) // words for an older app
    else if (b.world?.kind == WorldCard.THREAD) copy(body = b.copy(text = b.world.threadPlain))
    else {
        val (far, near) = b.files.partition { Straight.marked(it.blob) }
        if (far.isEmpty()) this else copy(body = b.copy(text = plainly(far, b.text), files = near, mentions = emptyList(), link = null, far = Far(b.text, far, b.mentions, b.link)))
    }
    else -> this
}

private fun Packet.inward(): Packet = when (val b = body) {
    is Past -> copy(body = b.copy(packet = b.packet.inward()))
    is Text -> b.far?.let { f -> copy(body = b.copy(text = f.text, files = f.files.filter { it.size in 1..Straight.MOST }.map { it.copy(blob = Straight.mark("", 0)) } + b.files, mentions = f.mentions, link = f.link, far = null)) } ?: this
    else -> this
}

/** For an app that cannot do this yet. */
internal fun plainly(files: List<FileRef>, text: String): String {
    val size = files.sumOf { it.size }.let { n -> if (n >= 1_000_000_000) "%.1f GB".format(java.util.Locale.ROOT, n / 1e9) else "${(n + 500_000) / 1_000_000} MB" }
    val what = files.singleOrNull()?.let { f -> (if (f.kind == FileKind.VIDEO) "A video" else "A file") + " of $size" + (if (f.name.isEmpty()) "" else " (${f.name.take(80)})") } ?: "${files.size} files of $size"
    return "$what. Something this large goes straight from phone to phone, and this version of the app cannot do that yet. Update the app, then ask for it once more." + if (text.isBlank()) "" else "\n\n$text"
}

private val random = SecureRandom()
fun randomBytes(n: Int) = ByteArray(n).also(random::nextBytes)
fun newId(): String = randomBytes(16).b64()

/** URL-safe Base64 without padding, for ids, keys and links. */
fun ByteArray.b64(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(this)
fun String.unb64(): ByteArray = Base64.getUrlDecoder().decode(this)

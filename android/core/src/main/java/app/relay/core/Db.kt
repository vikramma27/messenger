package app.relay.core

import androidx.paging.PagingSource
import androidx.room.*
import kotlinx.coroutines.flow.Flow

// One encrypted database holds everything except the private vault.
// Writes are blocking and happen on the engine's own thread; screens only observe.

@Entity class Kv(@PrimaryKey val k: String, val v: ByteArray)

object Bond { const val STRANGER = 0; const val ASKED = 1; const val ASKING = 2; const val FRIEND = 3; const val BLOCKED = 4; const val ME = 5 }

@Entity
data class Contact(
    @PrimaryKey val id: String,
    val name: String = "", val handle: String = "", val about: String = "", val avatar: String? = null,
    val alias: String? = null, val note: String = "", val favourite: Boolean = false, val labels: String = "",
    val bond: Int = Bond.STRANGER, val verified: Boolean = false, val changedAt: Long = 0, val profileAt: Long = 0, val seenAt: Long = 0,
    val hello: String = "", val hideStory: Boolean = false,
    /** Their colour and hand-drawn sign, see [Mark]. Empty: both follow from the id. */ val mark: String = "",
) {
    val shown: String get() = alias?.ifBlank { null } ?: name.ifBlank { handle.ifBlank { "Unknown contact" } }
}

object ChatKind { const val DIRECT = 0; const val GROUP = 1; const val SELF = 2 }

@Entity
data class Chat(
    @PrimaryKey val id: String,
    val kind: Int, val title: String = "", val about: String = "", val avatar: String? = null,
    val pinned: Long = 0, val mutedUntil: Long = 0, val archived: Boolean = false, val locked: Boolean = false, val markedUnread: Boolean = false,
    val unread: Int = 0, val mentions: Int = 0, val lastAt: Long = 0, val lastId: Long? = null,
    val draft: String = "", val timer: Int = 0, val until: Long = 0, val rev: Long = 0, val left: Boolean = false,
    /** The first folder it was put in; [InFolder] holds them all. */ val folder: Long = 0, /** Colour chosen on this phone, or -1. */ val dye: Int = -1, /** The group's own colour, the same for everybody in it, or -1. */ val hue: Int = -1,
    /** A sound of its own (see Tone in the app); empty: the one for all chats. */ @ColumnInfo(defaultValue = "''") val tone: String = "",
    /** Goes up with every new sound of its own: Android wants a new channel for it. */ @ColumnInfo(defaultValue = "0") val toneRound: Int = 0,
    /** Who made the group; empty when not known. */ @ColumnInfo(defaultValue = "''") val creator: String = "",
    /** Who may name everybody at once, see [Everyone]. */ @ColumnInfo(defaultValue = "0") val everyone: Int = 0,
)

/** A chat in a folder; a chat may be in several. */
@Entity(primaryKeys = ["chat", "folder"], indices = [Index("folder")]) data class InFolder(val chat: String, val folder: Long)

@Entity(primaryKeys = ["chat", "who"], indices = [Index("who")])
data class Member(val chat: String, val who: String, val admin: Boolean)

object MessageKind { const val TEXT = 0; const val NOTICE = 1; const val CALL = 2; const val PLACE = 3; const val GAME = 4; const val POLL = 5; const val LIST = 6; const val LOST = 7; const val CARD = 8; const val MEET = 9; const val NEWER = 10; const val WAKE = 11 }
object SendState { const val WAITING = 0; const val SENT = 1; const val DELIVERED = 2; const val READ = 3; const val FAILED = 4 }

@Entity(indices = [Index("guid", unique = true), Index("chat", "at", "id"), Index("chat", "read"), Index("expiresAt")])
data class Message(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val guid: String, val chat: String, val sender: String, val mine: Boolean, val at: Long,
    val kind: Int = MessageKind.TEXT, val body: String = "", val extra: String = "", val reply: String = "",
    val state: Int = SendState.WAITING, val read: Boolean = true, val edited: Long = 0, val deleted: Boolean = false,
    val starred: Boolean = false, val forwarded: Int = 0, val timer: Int = 0, val expiresAt: Long = 0, val pinned: Long = 0,
    /** The pin ends by itself at this time; 0: it stays. */ @ColumnInfo(defaultValue = "0") val pinUntil: Long = 0,
    /** Deleted for me at this time, and still to be had back for a moment; 0: shown. */ @ColumnInfo(defaultValue = "0") val away: Long = 0,
)

// Tamil vowel signs count as letters, otherwise words would be cut in pieces.
@Fts4(contentEntity = Message::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    tokenizerArgs = ["tokenchars=\u0B82\u0BBE\u0BBF\u0BC0\u0BC1\u0BC2\u0BC6\u0BC7\u0BC8\u0BCA\u0BCB\u0BCC\u0BCD\u0BD7"])
@Entity
class MessageText(val body: String)

/** A message that waits for its time. Its attachments already hang on [guid]. [failed] says why it could not go out. */
@Entity(indices = [Index("chat"), Index("at")])
data class Later(
    @PrimaryKey val guid: String, val chat: String, val at: Long, val body: String = "", val extra: String = "", val reply: String = "",
    val made: Long = 0, val failed: String = "",
)
class LaterItem(@Embedded val later: Later, @Relation(parentColumn = "guid", entityColumn = "message") val files: List<FileRow>)

/** Files under this name are the stickers a person kept; they belong to no message. */
const val SHELF = "shelf"

/** ASKED: not on the service any more, the other phones of the chat were asked for it. GONE: none of them has it. */
object FileState { const val REMOTE = 0; const val LOADING = 1; const val READY = 2; const val FAILED = 3; const val GONE = 4; const val ASKED = 5 }

/**
 * An attachment. [path] names the encrypted copy on this phone; the bytes there equal the uploaded ones. [blob] is its place
 * on the service: on the sender's phone until it is sent, on the others until they have it.
 */
@Entity(indices = [Index("message"), Index("state")])
data class FileRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val message: String, val kind: Int, val mime: String, val size: Long, val name: String = "",
    val width: Int = 0, val height: Int = 0, val millis: Long = 0, val wave: String = "", val thumb: ByteArray? = null,
    val blob: String = "", val key: String, val hash: String = "", val path: String? = null, val state: Int = FileState.REMOTE,
    val once: Boolean = false, val opened: Boolean = false,
) {
    override fun equals(other: Any?) = other is FileRow && other.id == id && other.state == state && other.path == path && other.blob == blob && other.opened == opened && other.wave == wave && other.millis == millis
    override fun hashCode() = id.hashCode()
}

/** A [FileRow] as far as [Attic] needs it. */
class Familiar(val id: Long, val guid: String)
class AtticFile(val id: Long, val hash: String, val path: String?, val size: Long, val state: Int, /** Of an own message, or a sticker this person kept. */ val mine: Boolean)
/** A file that may leave this phone, and the number of its message. */
class SpaceFile(@Embedded val file: FileRow, val number: Long, val at: Long, val chat: String)
/** How many files of a kind are on this phone, and how many bytes they take. */
class KindSize(val kind: Int, val bytes: Long, val count: Int)

/**
 * A question for file [file]. [asked]: accounts. [yes], [no]: phones ("account.device") that have it or do not.
 * [source]: the phone that was told to send it, at [since].
 */
@Entity data class Ask(@PrimaryKey val file: Long, val at: Long, val asked: String, val yes: String = "", val no: String = "", val source: String = "", val since: Long = 0)

/** A file on the service that this phone needs no longer; kept until the service has heard it. [everywhere]: ours, and nobody shall have it any more. */
@Entity data class Held(@PrimaryKey val blob: String, val everywhere: Boolean = false)

@Entity(primaryKeys = ["message", "who"]) data class Reaction(val message: String, val who: String, val emoji: String, val at: Long)
@Entity(primaryKeys = ["message", "who"]) data class Receipt(val message: String, val who: String, val delivered: Long, val read: Long)
@Entity(indices = [Index("message")]) data class OldText(@PrimaryKey(autoGenerate = true) val id: Long = 0, val message: String, val body: String, val at: Long)
@Entity(primaryKeys = ["message", "who"]) data class Ballot(val message: String, val who: String, val picks: String)

/** Work that must reach other people, in order, however long the phone is offline. */
@Entity(indices = [Index("guid")])
data class Outbox(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val guid: String, val wire: String, val packet: String, val targets: String, val ttl: Long = 0,
    val chat: String? = null, // where the sender's other devices file their copy; null: they get none
    val shows: Boolean = false, // the state of a visible message depends on it
    val ready: Boolean = true, // false while its attachments are still being uploaded
    val again: Boolean = false, // an old file for somebody who misses it: goes up beside new messages, never before them
    val tries: Int = 0, val nextAt: Long = 0,
) {
    companion object { const val NEVER = Long.MAX_VALUE }
}

/** What was sent lately, so that it can be sent again to a phone that could not open it. */
@Entity(indices = [Index("guid"), Index("at")])
data class Sent(@PrimaryKey val wire: String, val guid: String, val packet: String, val targets: String, val chat: String?, val at: Long)

/** Group messages that arrived before the news that their sender is a member. */
@Entity(indices = [Index("group")])
data class Parked(@PrimaryKey(autoGenerate = true) val id: Long = 0, val group: String, val who: String, val packet: String, val at: Long)

@Entity(primaryKeys = ["account", "device"]) class PeerDevice(val account: String, val device: Int, val registration: Int)
@Entity(primaryKeys = ["account", "device"]) class SessionRow(val account: String, val device: Int, val record: ByteArray)
@Entity(primaryKeys = ["type", "id"]) class KeyRow(val type: Int, val id: Int, val record: ByteArray, val at: Long, val last: Boolean = false)
@Entity class IdentityRow(@PrimaryKey val account: String, val key: ByteArray)

object CallEnd { const val MISSED = 0; const val DONE = 1; const val DECLINED = 2; const val UNANSWERED = 3; const val FAILED = 4; const val ELSEWHERE = 5 }

@Entity(indices = [Index("startedAt")])
data class CallRow(
    @PrimaryKey val id: String, val chat: String, val caller: String, val mine: Boolean, val video: Boolean,
    val startedAt: Long, val answeredAt: Long = 0, val endedAt: Long = 0, val end: Int = CallEnd.MISSED, val seen: Boolean = true,
)

/** [RUNNING]: being written now, or left so by an app that was ended. [GONE]: the file is no longer where it was. */
object RecordingState { const val RUNNING = 0; const val DONE = 1; const val GONE = 2 }

/**
 * A recorded call. The sound and the picture lie in a sealed file of its own ([uri]); [secret] is the key of that file. Never part of a backup or of
 * what a linked phone gets (Archive leaves the table out on purpose): after a new installation the list is read from the files themselves.
 */
@Entity(indices = [Index("startedAt"), Index("chat")])
data class Recording(
    @PrimaryKey val id: String, val call: String, val chat: String, val title: String, val grouped: Boolean, val uri: String, val file: String, val secret: String,
    val startedAt: Long, val millis: Long = 0, val video: Boolean = false, /** Accounts and names, in the order of the file; the first is this person. */ val people: String = "[]",
    val state: Int = RecordingState.RUNNING, val star: Boolean = false, val name: String = "", val note: String = "", val bytes: Long = 0,
    /** Who was loud when, in few steps, for the thread in the list. */
    val wave: String = "", /** Where listening stopped, in milliseconds. */ val heard: Long = 0,
    /** Which recovery key opens the file as well: a mark of it, never the key. Empty: none. */
    val sealedFor: String = "", val torn: Boolean = false,
)

@Entity(indices = [Index("who"), Index("expiresAt")])
data class Story(@PrimaryKey val guid: String, val who: String, val at: Long, val expiresAt: Long, val text: String, val style: Int, val seen: Boolean)
@Entity(primaryKeys = ["story", "who"]) data class StoryViewer(val story: String, val who: String, val at: Long)

@Entity data class Folder(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val position: Int)

/**
 * A shared list, to-do, bucket list or note ([kind], [Shared]). A note keeps its words in [body], written at [bodyAt] by [bodyWho];
 * [versions] are the last versions this phone has seen of them, [other] what a version written at the same time said besides.
 */
@Entity(indices = [Index("chat")]) data class ListRow(@PrimaryKey val id: String, val chat: String, val title: String, val at: Long, val gone: Boolean = false,
    @ColumnInfo(defaultValue = "0") val kind: Int = 0,
    @ColumnInfo(defaultValue = "") val body: String = "", @ColumnInfo(defaultValue = "0") val bodyAt: Long = 0, @ColumnInfo(defaultValue = "") val bodyWho: String = "",
    @ColumnInfo(defaultValue = "") val versions: String = "",
    @ColumnInfo(defaultValue = "") val other: String = "", @ColumnInfo(defaultValue = "") val otherWho: String = "", @ColumnInfo(defaultValue = "0") val otherAt: Long = 0)

object Shared {
    const val LIST = 0; const val TODO = 1; const val BUCKET = 2; const val NOTE = 3
    val KINDS = 0..3
}

/**
 * A reminder of a chat ([NudgeState]); [who] changed it last. The rest is this phone's own: [next] is the moment it rings here
 * (0: not here), for the wall-clock [slot] ([Nudges.slot]); [rang] the last slot that rang; [off] turned off on this phone.
 */
@Entity(indices = [Index("chat"), Index("next")])
data class Nudge(@PrimaryKey val id: String, val chat: String, val text: String, val people: String, val times: String, val repeat: Int, val days: Int, val start: Long, val end: Long,
    val at: Long, val maker: String, val who: String, val gone: Boolean = false, val made: Long = 0,
    val next: Long = 0, val slot: Long = 0, val rang: Long = 0, val off: Boolean = false, val snooze: Long = 0) {
    val folk: List<String> get() = people.split(',').filter { it.isNotEmpty() }
    val clock: List<Int> get() = times.split(',').mapNotNull { it.toIntOrNull() }
    fun forMe(me: String) = people.isEmpty() || me in folk
}

/**
 * One person wakes another, see [Wakes]. [yes]: whether the sleeper agreed; [here]: on this phone, which is the one that rings. On that phone [next] is
 * when it rings next for the wall-clock [slot], [rang] the last one that rang, [step], [round], [naps] and [napped] how far the morning has got.
 * [state] with [stateAt] is what came of the last one ([Woken]). On the other phone [until], [flags], [zone] and [offset] are what the first one told, last at [said].
 */
@Entity(indices = [Index("chat"), Index("next")])
data class WakeUp(@PrimaryKey val id: String, val chat: String, val maker: String, val sleeper: String, val minute: Int = 0, val repeat: Int = 0, val days: Int = 0, val start: Long = 0, val kind: Int = 0,
    val text: String = "", val voice: String = "", val at: Long = 0, val gone: Boolean = false, val made: Long = 0, val yes: Int = 0, val here: Boolean = false,
    val next: Long = 0, val slot: Long = 0, val rang: Long = 0, val step: Int = 0, val round: Int = 0, val naps: Int = 0, val napped: Int = 0,
    val state: Int = 0, val stateAt: Long = 0, val stateSlot: Long = 0, val until: Long = 0, val flags: Int = 0, val zone: String = "", val offset: Int = 0, val steps: Int = 0, val shares: Boolean = false, val said: Long = 0)

/** What the phone of [who] last told about reminder [nudge] ([NudgeMark]); [at] is when this phone heard it. */
@Entity(primaryKeys = ["nudge", "who"])
data class NudgeSeen(val nudge: String, val who: String, val seen: Long, val slot: Long, val state: Int, val stateAt: Long, val flags: Int, val zone: String, val offset: Int, val at: Long)
@Entity(indices = [Index("list")])
data class ListItem(@PrimaryKey val id: String, val list: String, val text: String, val done: Boolean, val position: Double, val at: Long, val who: String, val gone: Boolean = false,
    /** When it was ticked off; 0: not done, or by an app that did not write it down. */ @ColumnInfo(defaultValue = "0") val doneAt: Long = 0)

/** [missed]: it was due while the phone could not show it ([Missed]); it waits in the app. */
@Entity(indices = [Index("at")]) data class Reminder(@PrimaryKey(autoGenerate = true) val id: Long = 0, val text: String, val at: Long, val chat: String? = null, val message: String? = null, val done: Boolean = false,
    @ColumnInfo(defaultValue = "0") val missed: Int = 0)
object Missed { const val NO = 0; const val UNTOLD = 1; const val TOLD = 2 }

// ---- what screens read

/** A colour or a sign that differs from the one that follows from the id. */
data class Look(val id: String, val mark: String, val dye: Int)

data class ChatItem(
    @Embedded val chat: Chat,
    @Embedded(prefix = "c_") val contact: Contact?,
    @Embedded(prefix = "m_") val last: Message?,
    val lastFile: Int?, val lastName: String?,
) {
    val title: String get() = when (chat.kind) { ChatKind.DIRECT -> contact?.shown ?: "Unknown contact"; else -> chat.title }
    val avatar: String? get() = if (chat.kind == ChatKind.DIRECT) contact?.avatar else chat.avatar
}

data class MessageItem(
    @Embedded val message: Message,
    @Relation(parentColumn = "guid", entityColumn = "message") val files: List<FileRow>,
    @Relation(parentColumn = "guid", entityColumn = "message") val reactions: List<Reaction>,
    @Relation(parentColumn = "guid", entityColumn = "message") val ballots: List<Ballot>,
)

data class Hit(@Embedded val message: Message, val title: String, val senderName: String?)
object TraceKind { const val ZONE = 0; const val WROTE = 1; const val SHOWN = 2; const val TAKEN = 3; const val CHANGED = 4; const val REFUSED = 5; const val SINCE = 6 }

/**
 * What the suggestions above the text field cannot read from the messages: where a message was written ([place] of a [Spot], [fresh]: just come there),
 * what was offered, taken, changed or refused ([what]: marks that can be found again and not read back, never the words), the time zone since a moment,
 * and since when anything may be learned. It is in no backup, no copy in the cloud and on no linked phone.
 */
@Entity(indices = [Index("chat", "kind"), Index("message"), Index("kind", "at")])
data class Trace(@PrimaryKey(autoGenerate = true) val id: Long = 0, val kind: Int, val at: Long, val chat: String = "", val message: String = "", val what: String = "", val place: Int = 0, val fresh: Boolean = false)

/** A place without a name in which something was written. [wide]: known only roughly, as a part of the town. [since]: when this person last came there, [seen]: when they were last there. No list of visits is kept. */
@Entity
data class Spot(@PrimaryKey(autoGenerate = true) val id: Int = 0, val lat: Double, val lon: Double, val since: Long, val seen: Long, val wide: Boolean = false)

/** A message as the suggested replies read it. [body] is empty when nothing may be learned from it; [reply] is only the beginning, where the answered message stands. */
class SpokenRow(val id: Long, val guid: String, val sender: String, val mine: Boolean, val at: Long, val body: String, val reply: String)
/** A message that may still be learned from, and its words. */
class StandingRow(val id: Long, val body: String)
data class Person2(@Embedded val contact: Contact, val admin: Boolean)
data class FileItem(@Embedded val file: FileRow, val at: Long, val chat: String, val sender: String, val body: String)
data class StoryGroup(@Embedded val contact: Contact, val count: Int, val fresh: Int, val latest: Long)
data class CallItem(@Embedded val call: CallRow, val title: String, val avatar: String?)
/** Space a chat takes on this phone. */
data class ChatSize(val chat: String, val bytes: Long, val count: Int)
/** A chat that may appear in Android's share sheet. */
data class ShareChat(val id: String, val kind: Int, val title: String, val avatar: String?)
data class Seen(val id: String, val hidden: Boolean)

private const val NAME = "COALESCE(NULLIF(c.alias,''),NULLIF(c.name,''),c.handle,'')"

/**
 * The one rule for hidden chats: a column holding a chat id is followed by this, and nothing of a hidden chat
 * appears in lists that span all chats. Inside one chat, reached through the lock, everything shows.
 */
private const val SHOWN = "NOT IN (SELECT id FROM Chat WHERE locked=1)"
private const val HERE = "away=0"
private const val NOTE = "m.deleted=0 AND m.away=0 AND m.kind NOT IN (${MessageKind.NOTICE},${MessageKind.CALL})"
/** The kind of the first file of a message m; -1: none. */
private const val FIRST = "COALESCE((SELECT f.kind FROM FileRow f WHERE f.message=m.guid ORDER BY f.id LIMIT 1),-1)"
/** What may be learned from: written here by hand, there to stay, and not the words under something that opens once. */
private const val LEARN = "m.kind=0 AND m.deleted=0 AND m.away=0 AND m.timer=0 AND m.expiresAt=0 AND m.forwarded=0 AND NOT EXISTS(SELECT 1 FROM FileRow f WHERE f.message=m.guid AND f.once=1)"
private const val TIED = "EXISTS(SELECT 1 FROM Reaction r WHERE r.message=m.guid AND r.emoji='${Notes.DONE}')"

@androidx.room.Dao
interface Dao {
    // settings
    @Query("SELECT v FROM Kv WHERE k=:k") fun kv(k: String): ByteArray?
    @Query("SELECT v FROM Kv WHERE k=:k") fun kvFlow(k: String): Flow<ByteArray?>
    @Upsert fun put(x: Kv)
    @Query("DELETE FROM Kv WHERE k=:k") fun dropKv(k: String)
    @Query("DELETE FROM Kv WHERE substr(k, 1, length(:prefix))=:prefix") fun dropKvStarting(prefix: String)
    @Query("SELECT * FROM Kv WHERE substr(k, 1, length(:prefix))=:prefix") fun kvStarting(prefix: String): List<Kv>
    @Query("SELECT * FROM Kv WHERE k>=:from AND k<:to") fun kvBetween(from: String, to: String): Flow<List<Kv>>
    @Query("DELETE FROM Kv WHERE k>=:from AND k<:to") fun dropKvBetween(from: String, to: String)
    @Query("SELECT * FROM Kv WHERE substr(k, 1, length(:prefix))=:prefix") fun kvStartingFlow(prefix: String): Flow<List<Kv>>

    // people
    @Upsert fun put(x: Contact)
    @Query("SELECT * FROM Contact WHERE id=:id") fun contact(id: String): Contact?
    @Query("SELECT * FROM Contact WHERE id=:id") fun contactFlow(id: String): Flow<Contact?>
    @Query("SELECT * FROM Contact WHERE bond=3 ORDER BY favourite DESC, COALESCE(NULLIF(alias,''),NULLIF(name,''),handle) COLLATE NOCASE") fun friendsFlow(): Flow<List<Contact>>
    @Query("SELECT * FROM Contact WHERE bond=3") fun friends(): List<Contact>
    @Query("SELECT * FROM Contact WHERE bond=:bond ORDER BY profileAt DESC") fun bondFlow(bond: Int): Flow<List<Contact>>
    @Query("SELECT * FROM Contact") fun everyoneFlow(): Flow<List<Contact>>
    @Query("UPDATE Contact SET seenAt=:at WHERE id=:id AND seenAt<:at") fun seen(id: String, at: Long)
    /** What the service says counts, also when it is earlier than what was thought here. */
    @Query("UPDATE Contact SET seenAt=:at WHERE id=:id AND seenAt!=:at") fun seenIs(id: String, at: Long)
    @Query("UPDATE Contact SET seenAt=0") fun forgetSeen()
    @Query("DELETE FROM Contact WHERE id=:id") fun dropContact(id: String)

    // chats
    @Upsert fun put(x: Chat)
    @Query("SELECT * FROM Chat WHERE id=:id") fun chat(id: String): Chat?
    @Query("SELECT * FROM Chat") fun chats(): List<Chat>
    @Query("DELETE FROM Chat WHERE id=:id") fun dropChat(id: String)
    /** Every chat, and whether Android's launcher and share sheet must forget it: hidden, or with somebody blocked. */
    @Query("SELECT COUNT(*) FROM Chat WHERE locked=1") fun hiddenChats(): Int
    @Query("SELECT id FROM Chat WHERE locked=1") fun hiddenChatsFlow(): Flow<List<String>>
    @Query("SELECT h.id id, (h.locked=1 OR (h.kind=0 AND COALESCE((SELECT bond FROM Contact WHERE id=h.id),0)=4)) hidden FROM Chat h") fun seenFlow(): Flow<List<Seen>>
    /** The chats that may be offered in Android's share sheet: recent, open for writing, never hidden. */
    @Query("""SELECT h.id id, h.kind kind, CASE WHEN h.kind=0 THEN $NAME ELSE h.title END title, CASE WHEN h.kind=0 THEN c.avatar ELSE h.avatar END avatar
        FROM Chat h LEFT JOIN Contact c ON c.id=h.id AND h.kind=0 WHERE h.locked=0 AND h.`left`=0 AND h.archived=0 AND (h.kind=1 OR h.kind=0 AND c.bond=3)
        ORDER BY h.lastAt DESC LIMIT :n""") fun shareFlow(n: Int): Flow<List<ShareChat>>
    @Query("SELECT MIN(`until`) FROM Chat WHERE `until`>0") fun nextRoomEnd(): Long?
    @Query("SELECT avatar FROM Contact WHERE avatar IS NOT NULL UNION SELECT avatar FROM Chat WHERE avatar IS NOT NULL") fun pictures(): List<String>
    @Query("""SELECT Chat.*, c.id c_id,c.name c_name,c.handle c_handle,c.about c_about,c.avatar c_avatar,c.alias c_alias,c.note c_note,c.favourite c_favourite,
        c.labels c_labels,c.bond c_bond,c.verified c_verified,c.changedAt c_changedAt,c.profileAt c_profileAt,c.seenAt c_seenAt,c.hello c_hello,c.hideStory c_hideStory,c.mark c_mark,
        m.id m_id,m.guid m_guid,m.chat m_chat,m.sender m_sender,m.mine m_mine,m.at m_at,m.kind m_kind,m.body m_body,m.extra m_extra,m.reply m_reply,m.state m_state,m.read m_read,
        m.edited m_edited,m.deleted m_deleted,m.starred m_starred,m.forwarded m_forwarded,m.timer m_timer,m.expiresAt m_expiresAt,m.pinned m_pinned,m.pinUntil m_pinUntil,m.away m_away,
        (SELECT kind FROM FileRow WHERE message=m.guid LIMIT 1) lastFile, (SELECT COALESCE(NULLIF(alias,''),NULLIF(name,''),handle) FROM Contact WHERE id=m.sender) lastName
        FROM Chat LEFT JOIN Contact c ON c.id=Chat.id AND Chat.kind=0 LEFT JOIN Message m ON m.id=Chat.lastId
        WHERE (Chat.kind!=0 OR c.bond!=4) ORDER BY Chat.pinned DESC, Chat.lastAt DESC""")
    fun chatListFlow(): Flow<List<ChatItem>>
    @Query("""SELECT Chat.*, c.id c_id,c.name c_name,c.handle c_handle,c.about c_about,c.avatar c_avatar,c.alias c_alias,c.note c_note,c.favourite c_favourite,
        c.labels c_labels,c.bond c_bond,c.verified c_verified,c.changedAt c_changedAt,c.profileAt c_profileAt,c.seenAt c_seenAt,c.hello c_hello,c.hideStory c_hideStory,c.mark c_mark,
        NULL m_id,NULL m_guid,NULL m_chat,NULL m_sender,NULL m_mine,NULL m_at,NULL m_kind,NULL m_body,NULL m_extra,NULL m_reply,NULL m_state,NULL m_read,
        NULL m_edited,NULL m_deleted,NULL m_starred,NULL m_forwarded,NULL m_timer,NULL m_expiresAt,NULL m_pinned,NULL m_pinUntil,NULL m_away, NULL lastFile, NULL lastName
        FROM Chat LEFT JOIN Contact c ON c.id=Chat.id AND Chat.kind=0 WHERE Chat.id=:id""")
    fun chatFlow(id: String): Flow<ChatItem?>
    /** Recomputes the newest message and the counters from the messages themselves. */
    @Query("""UPDATE Chat SET lastId=(SELECT id FROM Message WHERE chat=:id AND $HERE ORDER BY at DESC, id DESC LIMIT 1),
        lastAt=MAX(CASE WHEN :keep THEN lastAt ELSE 0 END, COALESCE((SELECT at FROM Message WHERE chat=:id AND $HERE ORDER BY at DESC, id DESC LIMIT 1),lastAt)),
        unread=(SELECT COUNT(*) FROM Message WHERE chat=:id AND read=0 AND $HERE) WHERE id=:id""")
    fun refresh(id: String, keep: Boolean = false)
    @Query("SELECT COALESCE(SUM(unread),0) FROM Chat WHERE archived=0 AND mutedUntil<:now") fun unreadFlow(now: Long): Flow<Int>

    @Upsert fun put(x: Member)
    @Query("SELECT who FROM Member WHERE chat=:chat") fun members(chat: String): List<String>
    /** Says something whenever people, groups or connections change; the number itself means nothing. */
    @Query("SELECT (SELECT COUNT(*) FROM Member) + (SELECT COUNT(*) FROM Contact WHERE bond=3) + (SELECT COUNT(*) FROM Chat WHERE `left`=1)") fun circlesFlow(): Flow<Int>
    @Query("SELECT COUNT(*) FROM Member WHERE chat=:chat") fun countFlow(chat: String): Flow<Int>
    @Query("SELECT * FROM Member WHERE chat=:chat AND who=:who") fun member(chat: String, who: String): Member?
    @Query("SELECT COUNT(*) FROM Member m JOIN Chat c ON c.id=m.chat WHERE m.who=:who AND c.`left`=0") fun sharedGroups(who: String): Int
    @Query("SELECT c.*, m.admin admin FROM Member m JOIN Contact c ON c.id=m.who WHERE m.chat=:chat ORDER BY m.admin DESC, $NAME COLLATE NOCASE") fun peopleFlow(chat: String): Flow<List<Person2>>
    @Query("SELECT COUNT(*) FROM Member WHERE chat=:chat") fun memberCount(chat: String): Int
    @Query("DELETE FROM Member WHERE chat=:chat") fun dropMembers(chat: String)
    @Query("DELETE FROM Member WHERE chat=:chat AND who=:who") fun dropMember(chat: String, who: String)

    // messages
    @Insert(onConflict = OnConflictStrategy.IGNORE) fun add(x: Message): Long
    @Update fun update(x: Message)
    @Query("SELECT * FROM Message WHERE guid=:guid") fun message(guid: String): Message?
    /** The voice messages of [who] in [chat] after [at], oldest first: also far back in a long chat, and however much was written in between. */
    @Transaction @Query("SELECT * FROM Message WHERE chat=:chat AND sender=:who AND at>:at AND $HERE AND EXISTS (SELECT 1 FROM FileRow WHERE FileRow.message=Message.guid AND FileRow.kind=${FileKind.VOICE}) ORDER BY at, id LIMIT :n") fun saidAfter(chat: String, who: String, at: Long, n: Int): List<MessageItem>
    @Transaction @Query("SELECT * FROM Message WHERE guid=:guid") fun messageFlow(guid: String): Flow<MessageItem?>
    /** What was said in [chat] after the message [from], newest first: the words of a running call. Counted by arrival, for the other phone's clock may be wrong. */
    @Transaction @Query("SELECT * FROM Message WHERE chat=:chat AND id>:from AND deleted=0 AND $HERE AND kind NOT IN (${MessageKind.NOTICE},${MessageKind.CALL}) ORDER BY id DESC LIMIT 60") fun sinceFlow(chat: String, from: Long): Flow<List<MessageItem>>
    @Query("SELECT COALESCE(MAX(id),0) FROM Message WHERE chat=:chat") fun newestId(chat: String): Long
    /** What came after this one and is no news any more: read, or written by this person. */
    @Query("SELECT id,guid FROM Message WHERE chat=:chat AND id>:from AND (mine=1 OR read=1)") fun knownSince(chat: String, from: Long): List<Familiar>
    // ---- notes to oneself
    /** All of them, newest first; what is only told to the chat ("You pinned a message") is no note. */
    @Query("""SELECT m.guid guid, m.at at, m.kind kind, substr(m.body,1,120) start, CASE WHEN instr(m.body,'#')>0 THEN m.body ELSE '' END tagged, m.body LIKE '%http%://%' link,
        $FIRST file, m.pinned>0 pinned, $TIED done FROM Message m WHERE m.chat=:chat AND $NOTE ORDER BY m.at DESC, m.id DESC LIMIT 5000""") fun notesFlow(chat: String): Flow<List<NoteRow>>
    @Transaction @Query("""SELECT m.* FROM Message m WHERE m.chat=:chat AND $NOTE AND CASE :what WHEN ${Notes.OPEN} THEN NOT $TIED WHEN ${Notes.DONE_ONLY} THEN $TIED WHEN ${Notes.PINNED} THEN m.pinned>0
        WHEN ${Notes.WORDS} THEN $FIRST<0 AND m.kind=0 AND m.body NOT LIKE '%http%://%' WHEN ${Notes.LINKS} THEN $FIRST<0 AND m.kind=0 AND m.body LIKE '%http%://%'
        WHEN ${Notes.LOOKS} THEN $FIRST IN (0,1,5) WHEN ${Notes.SOUNDS} THEN $FIRST IN (2,3) WHEN ${Notes.FILES} THEN $FIRST=4 WHEN ${Notes.CARDS} THEN $FIRST<0 AND m.kind<>0
        ELSE 1 END ORDER BY m.at DESC, m.id DESC""") fun notesPage(chat: String, what: Int): PagingSource<Int, MessageItem>
    @Query("SELECT COUNT(*) FROM Message m WHERE m.chat=:chat AND $NOTE AND (m.at>:at OR (m.at=:at AND m.id>:id))") fun newerNotes(chat: String, at: Long, id: Long): Int
    @Query("SELECT * FROM Reminder WHERE done=0 AND chat=:chat AND message IS NOT NULL ORDER BY at DESC") fun bellsFlow(chat: String): Flow<List<Reminder>>
    @Transaction @Query("SELECT m.* FROM Message m WHERE m.chat=:chat AND $NOTE AND m.guid IN (:guids) ORDER BY m.at DESC, m.id DESC") fun notesNamed(chat: String, guids: List<String>): PagingSource<Int, MessageItem>
    /** A chat from its start, a part at a time: what comes after [at] and [id]. */
    @Transaction @Query("SELECT * FROM Message WHERE chat=:chat AND $HERE AND (at>:at OR at=:at AND id>:id) ORDER BY at, id LIMIT :n") fun onwards(chat: String, at: Long, id: Long, n: Int): List<MessageItem>
    @Transaction @Query("SELECT * FROM Message WHERE chat=:chat AND $HERE ORDER BY at DESC, id DESC") fun page(chat: String): PagingSource<Int, MessageItem>
    @Transaction @Query("SELECT * FROM Message WHERE chat=:chat AND $HERE ORDER BY at DESC, id DESC LIMIT :n") fun latest(chat: String, n: Int): List<MessageItem>
    /** The invitation that brought a game table into a chat. */
    @Query("SELECT * FROM Message WHERE chat=:chat AND kind=${MessageKind.PLACE} AND deleted=0 ORDER BY at DESC LIMIT 50") fun placesFlow(chat: String): Flow<List<Message>>
    @Query("SELECT * FROM Message WHERE kind=4 AND deleted=0 AND extra LIKE '%' || :room || '%' LIMIT 1") fun gameMessage(room: String): Message?
    @Query("SELECT COUNT(*) FROM Message WHERE chat=:chat AND $HERE AND (at>:at OR (at=:at AND id>:id))") fun newerThan(chat: String, at: Long, id: Long): Int
    @Query("SELECT * FROM Message WHERE chat=:chat AND read=0 ORDER BY at") fun unread(chat: String): List<Message>
    @Query("UPDATE Message SET read=1, expiresAt=CASE WHEN timer>0 AND expiresAt=0 THEN :now+timer*1000 ELSE expiresAt END WHERE chat=:chat AND read=0 AND at<=:upTo") fun markRead(chat: String, upTo: Long, now: Long)
    @Query("UPDATE Message SET state=:state WHERE guid=:guid AND mine=1 AND (state<:state OR state=4)") fun advance(guid: String, state: Int)
    @Query("UPDATE Message SET state=4 WHERE guid=:guid AND mine=1 AND state=0") fun failed(guid: String)
    @Query("UPDATE Message SET state=0 WHERE guid=:guid AND mine=1 AND state=4") fun waiting(guid: String)
    /** Sent to one person, never delivered, and older than what the service keeps: words, places, games, polls, cards and dates. Of a list only its first line is confirmed, so it is not judged. */
    @Query("SELECT guid FROM Message WHERE mine=1 AND state=1 AND kind IN (0,3,4,5,8,9) AND deleted=0 AND at<:before AND chat IN (SELECT id FROM Chat WHERE kind=0)") fun undelivered(before: Long): List<String>
    /** Accepted by the server: its clock orders the message the same way on every phone. */
    // The other phone may confirm a message before the server's [first] answer is written down: the state then stays, but the times are the server's all the same.
    @Query("""UPDATE Message SET at=CASE WHEN :first OR state IN (0,4) THEN :at ELSE at END, expiresAt=CASE WHEN timer>0 AND expiresAt=0 THEN :at+timer*1000 ELSE expiresAt END,
        state=CASE WHEN state IN (0,4) THEN 1 ELSE state END WHERE guid=:guid AND mine=1""") fun sentAt(guid: String, at: Long, first: Boolean)
    /** What was written after [guid] in the same chat and still waits stays below it: this phone's clock may lag a little behind the service's [at], which [guid] has now. */
    @Query("""UPDATE Message SET at=:at+id-(SELECT id FROM Message WHERE guid=:guid) WHERE chat=(SELECT chat FROM Message WHERE guid=:guid) AND id>(SELECT id FROM Message WHERE guid=:guid)
        AND mine=1 AND state=0 AND at<=:at AND guid IN (SELECT guid FROM Outbox WHERE shows=1)""") fun keepBelow(guid: String, at: Long)
    @Query("SELECT * FROM Message WHERE expiresAt>0 AND expiresAt<=:now") fun expired(now: Long): List<Message>
    @Query("SELECT MIN(expiresAt) FROM Message WHERE expiresAt>0") fun nextExpiry(): Long?
    @Query("DELETE FROM Message WHERE guid=:guid") fun dropMessage(guid: String)
    @Query("SELECT guid FROM Message WHERE chat=:chat") fun guids(chat: String): List<String>
    @Query("UPDATE Message SET away=:at WHERE guid IN (:guids)") fun away(guids: List<String>, at: Long)
    @Query("SELECT guid FROM Message WHERE away>0 AND away<=:before") fun goneAway(before: Long): List<String>
    @Query("SELECT DISTINCT chat FROM Message WHERE guid IN (:guids)") fun chatsOf(guids: List<String>): List<String>
    @Query("SELECT * FROM Message WHERE pinned>0 AND pinUntil>0 AND pinUntil<=:now") fun pinsOver(now: Long): List<Message>
    @Query("SELECT MIN(pinUntil) FROM Message WHERE pinned>0 AND pinUntil>0") fun nextPinEnd(): Long?
    /** Live locations this phone shares; their end is in the message. */
    @Query("SELECT * FROM Message WHERE mine=1 AND kind=${MessageKind.PLACE} AND deleted=0 AND at>:after") fun ownPlaces(after: Long): List<Message>
    /** In which quarters of an hour (since 1970) something was written: every time zone is whole quarters away from UTC. */
    @Query("SELECT DISTINCT at/900000 FROM Message WHERE chat=:chat AND $HERE AND kind!=${MessageKind.NOTICE}") fun quarters(chat: String): List<Long>
    /** The first message on or after a time, to jump to it. */
    @Query("SELECT COUNT(*) FROM Message WHERE chat=:chat AND mine=1 AND kind!=${MessageKind.NOTICE} AND at>=:at") fun wroteSince(chat: String, at: Long): Int
    @Query("SELECT guid FROM Message WHERE chat=:chat AND $HERE AND kind!=${MessageKind.NOTICE} AND at>=:at ORDER BY at, id LIMIT 1") fun firstFrom(chat: String, at: Long): String?
    @Transaction @Query("SELECT * FROM Message WHERE starred=1 AND deleted=0 AND $HERE AND chat $SHOWN ORDER BY at DESC") fun starredFlow(): Flow<List<MessageItem>>
    @Query("SELECT * FROM Message WHERE chat=:chat AND pinned>0 AND deleted=0 ORDER BY pinned DESC LIMIT 20") fun pinnedFlow(chat: String): Flow<List<Message>>
    @Query("""SELECT Message.*, CASE WHEN h.kind=0 THEN $NAME ELSE h.title END title, (SELECT COALESCE(NULLIF(alias,''),NULLIF(name,''),handle) FROM Contact WHERE id=Message.sender) senderName
        FROM MessageText JOIN Message ON Message.id=MessageText.rowid JOIN Chat h ON h.id=Message.chat LEFT JOIN Contact c ON c.id=h.id
        WHERE MessageText.body MATCH :match AND Message.deleted=0 AND Message.away=0 AND (:chat IS NULL AND h.locked=0 OR Message.chat=:chat)
        AND (:who IS NULL OR Message.sender=:who) ORDER BY Message.at DESC LIMIT :most""")
    fun search(match: String, chat: String?, who: String?, most: Int = 200): List<Hit>
    /** Everything somebody wrote, newest first, when no words are given. */
    @Query("""SELECT Message.*, CASE WHEN h.kind=0 THEN $NAME ELSE h.title END title, (SELECT COALESCE(NULLIF(alias,''),NULLIF(name,''),handle) FROM Contact WHERE id=Message.sender) senderName
        FROM Message JOIN Chat h ON h.id=Message.chat LEFT JOIN Contact c ON c.id=h.id
        WHERE Message.sender=:who AND Message.kind=0 AND Message.deleted=0 AND Message.away=0 AND (:chat IS NULL AND h.locked=0 OR Message.chat=:chat) ORDER BY Message.at DESC LIMIT 200""")
    fun bySender(who: String, chat: String?): List<Hit>
    /** Written words of a time, newest first: of one chat, or of all that are not hidden. */
    @Query("""SELECT Message.*, CASE WHEN h.kind=0 THEN $NAME ELSE h.title END title, (SELECT COALESCE(NULLIF(alias,''),NULLIF(name,''),handle) FROM Contact WHERE id=Message.sender) senderName
        FROM Message JOIN Chat h ON h.id=Message.chat LEFT JOIN Contact c ON c.id=h.id
        WHERE Message.kind=0 AND Message.body!='' AND Message.deleted=0 AND Message.away=0 AND (:chat IS NULL AND h.locked=0 OR Message.chat=:chat) AND Message.at>=:from AND Message.at<:until ORDER BY Message.at DESC, Message.id DESC LIMIT :most""")
    fun written(chat: String?, from: Long, until: Long, most: Int): List<Hit>
    /** The end of a chat as the suggested replies read it, newest first. */
    @Query("SELECT m.id id, m.guid guid, m.sender sender, m.mine mine, m.at at, CASE WHEN $LEARN THEN substr(m.body,1,300) ELSE '' END body, substr(m.reply,1,100) reply FROM Message m WHERE m.chat=:chat AND m.away=0 AND m.kind!=${MessageKind.NOTICE} ORDER BY m.at DESC, m.id DESC LIMIT :most")
    fun spoken(chat: String, most: Int): List<SpokenRow>
    /** The chat over a longer time, for the habits, newest first. */
    @Query("SELECT m.id id, m.guid guid, m.sender sender, m.mine mine, m.at at, CASE WHEN $LEARN THEN substr(m.body,1,300) ELSE '' END body, CASE WHEN m.mine THEN substr(m.reply,1,1) ELSE '' END reply FROM Message m WHERE m.chat=:chat AND m.away=0 AND m.kind!=${MessageKind.NOTICE} AND m.at>:since ORDER BY m.at DESC, m.id DESC LIMIT :most")
    fun written(chat: String, since: Long, most: Int): List<SpokenRow>
    /** Which of these messages still stand in an open chat with one person who is not blocked. */
    @Query("SELECT m.id id, substr(m.body,1,300) body FROM Message m JOIN Chat h ON h.id=m.chat JOIN Contact c ON c.id=h.id WHERE m.id IN (:ids) AND $LEARN AND h.kind=0 AND h.locked=0 AND h.timer=0 AND c.bond!=${Bond.BLOCKED}")
    fun standing(ids: List<Long>): List<StandingRow>
    /** What came right behind a message in its chat, and what was written as a reply to it until then. */
    @Query("""SELECT * FROM Message WHERE chat=:chat AND $HERE AND deleted=0 AND kind=0 AND body!='' AND (at>:at OR (at=:at AND id>:id)) AND at<:until ORDER BY reply LIKE '%' || :guid || '%' DESC, at, id LIMIT :most""")
    fun behind(chat: String, guid: String, at: Long, id: Long, until: Long, most: Int): List<Message>
    @Query("SELECT * FROM Contact") fun everybody(): List<Contact>

    @Upsert fun put(x: Reaction)
    @Query("SELECT * FROM Reaction WHERE message=:m AND who=:who") fun reaction(m: String, who: String): Reaction?
    @Query("DELETE FROM Reaction WHERE message=:m AND who=:who") fun dropReaction(m: String, who: String)
    @Upsert fun put(x: Receipt)
    @Query("SELECT * FROM Receipt WHERE message=:m AND who=:who") fun receipt(m: String, who: String): Receipt?
    @Query("SELECT * FROM Receipt WHERE message=:m") fun receipts(m: String): List<Receipt>
    @Query("SELECT * FROM Receipt WHERE message=:m") fun receiptsFlow(m: String): Flow<List<Receipt>>
    @Insert fun add(x: OldText)
    @Query("SELECT * FROM OldText WHERE message=:m ORDER BY at") fun oldTextFlow(m: String): Flow<List<OldText>>
    @Upsert fun put(x: Ballot)
    @Query("SELECT * FROM Ballot WHERE message=:m AND who=:who") fun ballot(m: String, who: String): Ballot?

    // attachments
    @Insert fun add(x: FileRow): Long
    @Update fun update(x: FileRow)
    @Query("SELECT * FROM FileRow WHERE id=:id") fun file(id: Long): FileRow?
    @Query("SELECT * FROM FileRow WHERE message=:m ORDER BY id") fun files(m: String): List<FileRow>
    @Query("UPDATE FileRow SET thumb=NULL WHERE once=1 AND thumb IS NOT NULL") fun dropOnceLooks()
    /** Answers with a small picture, where something to be seen once was ever sent. */
    @Query("SELECT * FROM Message WHERE INSTR(reply, '\"thumb\"')>0 AND EXISTS(SELECT 1 FROM FileRow WHERE once=1)") fun picturedQuotes(): List<Message>
    @Query("SELECT * FROM FileRow WHERE message=:m ORDER BY id") fun filesFlow(m: String): Flow<List<FileRow>>
    @Query("UPDATE FileRow SET state=:state WHERE id=:id") fun fileState(id: Long, state: Int)
    @Query("UPDATE FileRow SET wave=:wave WHERE id=:id") fun fileWave(id: Long, wave: String)
    @Query("UPDATE FileRow SET state=0 WHERE state=1") fun resetLoading()
    @Query("SELECT path FROM FileRow WHERE path IS NOT NULL") fun filePaths(): List<String>
    /** What belongs into the copy in the person's own cloud: not what is seen once, nor what goes by itself after a while. */
    @Query("""SELECT id, hash, path, size, state, (message='$SHELF' OR EXISTS(SELECT 1 FROM Message m WHERE m.guid=FileRow.message AND m.mine=1)) AS mine FROM FileRow WHERE hash!='' AND once=0
        AND (message='$SHELF' OR message IN (SELECT guid FROM Message WHERE deleted=0 AND timer=0))""") fun atticFiles(): List<AtticFile>
    @Query("SELECT COALESCE(MAX(id), 0) FROM Message") fun newest(): Long
    /**
     * What [Space] may take off this phone when its copy in the cloud is whole: nothing that is starred, stands in the journal of a list, passes by itself or is seen once,
     * and nothing that is still to be sent, to somebody or once more.
     */
    @Query("""SELECT f.*, m.id AS number, m.at AS at, m.chat AS chat FROM FileRow f JOIN Message m ON m.guid=f.message WHERE f.path IS NOT NULL AND f.state=2 AND f.once=0 AND f.hash!=''
        AND f.kind IN (:kinds) AND m.deleted=0 AND m.timer=0 AND m.starred=0 AND INSTR(m.extra, '"memory":{"list":"')=0 AND m.at<:before AND (m.mine=0 OR m.state NOT IN (0,4)) AND (:hidden OR m.chat $SHOWN)
        AND m.guid NOT IN (SELECT guid FROM Outbox) AND m.guid NOT IN (SELECT guid FROM Later) ORDER BY f.size DESC, f.id""") fun leaving(kinds: List<Int>, before: Long, hidden: Boolean): List<SpaceFile>
    @Query("""SELECT f.*, m.id AS number, m.at AS at, m.chat AS chat FROM FileRow f JOIN Message m ON m.guid=f.message WHERE f.id=:id AND f.path IS NOT NULL AND f.state=2 AND f.once=0 AND f.hash!=''
        AND m.deleted=0 AND m.timer=0 AND (m.mine=0 OR m.state NOT IN (0,4)) AND m.guid NOT IN (SELECT guid FROM Outbox) AND m.guid NOT IN (SELECT guid FROM Later)""") fun leavingOne(id: Long): SpaceFile?
    @Query("SELECT kind, SUM(size) bytes, COUNT(*) count FROM FileRow WHERE path IS NOT NULL AND state=2 GROUP BY kind") fun kindsFlow(): Flow<List<KindSize>>
    /** What came and went since [after], as far as it belongs into the copy in the cloud. */
    @Query("SELECT COALESCE(SUM(f.size),0) FROM FileRow f JOIN Message m ON m.guid=f.message WHERE f.once=0 AND m.deleted=0 AND m.timer=0 AND m.at>:after AND (:all OR m.mine=1)") fun grown(after: Long, all: Boolean): Long
    @Query("SELECT MIN(at) FROM Message") fun first(): Long?
    @Query("DELETE FROM Kv WHERE substr(k, 1, 7)='${Straight.GOT}' AND substr(k, 8, 22) NOT IN (SELECT guid FROM Message)") fun dropGotten()
    @Query("DELETE FROM Kv WHERE substr(k, 1, 8)='${Space.CLEARED}' AND substr(k, 9) NOT IN (SELECT hash FROM FileRow WHERE state!=2)") fun dropCleared()
    @Query("DELETE FROM Kv WHERE substr(k, 1, 7)='${Chats.ERASED}' AND CAST(CAST(v AS TEXT) AS INTEGER)<:before") fun dropErased(before: Long)
    /** Friends whose messages are here while the chat is in no list. */
    @Query("SELECT DISTINCT chat FROM Message WHERE deleted=0 AND $HERE AND kind NOT IN (${MessageKind.NOTICE},${MessageKind.CALL}) AND chat IN (SELECT id FROM Contact WHERE bond=${Bond.FRIEND} AND id NOT IN (SELECT id FROM Chat))") fun chatless(): List<String>
    /** What should have loaded by itself but did not, for example because the network went away. Not what was taken off this phone to make room. */
    @Query("SELECT f.id FROM FileRow f JOIN Message m ON m.guid=f.message WHERE f.state IN (0,3) AND f.once=0 AND m.deleted=0 AND m.at>:after AND f.hash NOT IN (SELECT substr(k, 9) FROM Kv WHERE substr(k, 1, 8)='${Space.CLEARED}') ORDER BY m.at DESC LIMIT 40") fun missing(after: Long): List<Long>
    @Upsert fun put(x: Ask)
    @Query("SELECT * FROM Ask WHERE file=:file") fun question(file: Long): Ask?
    @Query("SELECT Ask.* FROM Ask JOIN FileRow f ON f.id=file WHERE f.state=5 AND source!='' AND since<:before LIMIT 50") fun slowAsks(before: Long): List<Ask>
    @Query("SELECT Ask.* FROM Ask JOIN FileRow f ON f.id=file WHERE f.state=5 AND source='' AND at<:before LIMIT 50") fun oldAsks(before: Long): List<Ask>
    @Query("DELETE FROM Ask WHERE file=:file") fun dropAsk(file: Long)
    @Query("DELETE FROM Ask WHERE file NOT IN (SELECT id FROM FileRow WHERE state IN (4,5))") fun dropIdleAsks()
    @Upsert fun put(x: Held)
    @Query("SELECT * FROM Held LIMIT 100") fun held(): List<Held>
    @Query("DELETE FROM Held WHERE blob IN (:blobs)") fun dropHeld(blobs: List<String>)
    @Query("""SELECT f.*, m.at at, m.chat chat, m.sender sender, m.body body FROM FileRow f JOIN Message m ON m.guid=f.message
        WHERE m.deleted=0 AND m.away=0 AND f.once=0 AND (:chat IS NULL AND m.chat $SHOWN OR m.chat=:chat) AND f.kind IN (:kinds) ORDER BY m.at DESC""") fun gallery(chat: String?, kinds: List<Int>): PagingSource<Int, FileItem>
    @Query("""SELECT f.*, m.at at, m.chat chat, m.sender sender, m.body body FROM FileRow f JOIN Message m ON m.guid=f.message JOIN Chat h ON h.id=m.chat
        WHERE m.deleted=0 AND m.away=0 AND f.once=0 AND h.locked=0 AND INSTR(LOWER(f.name), LOWER(:text))>0 ORDER BY m.at DESC LIMIT :most""") fun findFiles(text: String, most: Int): List<FileItem>
    @Query("""SELECT f.*, m.at at, m.chat chat, m.sender sender, m.body body FROM FileRow f JOIN Message m ON m.guid=f.message
        WHERE m.deleted=0 AND m.away=0 AND f.once=0 AND m.chat=:chat AND f.kind IN (0,1) ORDER BY m.at, f.id""") fun looksFlow(chat: String): Flow<List<FileItem>>
    /** Received photos and videos that are on this phone, may be looked at more than once and stay. */
    @Query("""SELECT f.*, m.at at, m.chat chat, m.sender sender, m.body body FROM FileRow f JOIN Message m ON m.guid=f.message
        WHERE m.mine=0 AND m.deleted=0 AND m.away=0 AND m.timer=0 AND m.expiresAt=0 AND f.once=0 AND f.kind IN (0,1) AND f.state=2 AND m.at>=:since ORDER BY m.at, f.id""") fun arrivedFlow(since: Long): Flow<List<FileItem>>
    @Query("SELECT * FROM Message WHERE (:chat IS NULL AND chat $SHOWN OR chat=:chat) AND deleted=0 AND $HERE AND kind=0 AND body LIKE '%http%://%' ORDER BY at DESC LIMIT :most") fun linksFlow(chat: String?, most: Int): Flow<List<Message>>
    @Query("SELECT h.* FROM Chat h JOIN Member m ON m.chat=h.id WHERE m.who=:who AND h.`left`=0 AND h.locked=0") fun groupsWith(who: String): Flow<List<Chat>>
    @Query("SELECT * FROM FileRow WHERE id=:id") fun fileFlow(id: Long): Flow<FileRow?>
    @Query("SELECT COALESCE(SUM(size),0) FROM FileRow WHERE path IS NOT NULL AND state=2") fun storageFlow(): Flow<Long>
    /** Per chat, largest first; hidden chats only while they are open ([hidden]). Stickers kept on the shelf are not a chat's. */
    @Query("""SELECT m.chat chat, SUM(f.size) bytes, COUNT(*) count FROM FileRow f JOIN Message m ON m.guid=f.message
        WHERE f.path IS NOT NULL AND f.state=2 AND (:hidden OR m.chat $SHOWN) GROUP BY m.chat ORDER BY bytes DESC""") fun sizesFlow(hidden: Boolean): Flow<List<ChatSize>>
    /** Files on this phone of at least [least] bytes, or forwarded at least [forwards] times; in one chat or in all that are shown. */
    @Query("""SELECT f.*, m.at at, m.chat chat, m.sender sender, m.body body FROM FileRow f JOIN Message m ON m.guid=f.message
        WHERE f.path IS NOT NULL AND f.state=2 AND f.size>=:least AND m.forwarded>=:forwards AND (:chat IS NULL AND m.chat $SHOWN OR m.chat=:chat) ORDER BY f.size DESC LIMIT 500""")
    fun heavyFlow(chat: String?, least: Long, forwards: Int): Flow<List<FileItem>>

    // sending
    @Insert fun add(x: Outbox): Long
    @Update fun update(x: Outbox)
    @Query("SELECT * FROM Outbox WHERE ready=1 AND nextAt<=:now AND id>:after ORDER BY id LIMIT 1") fun nextOutbox(now: Long, after: Long): Outbox?
    @Query("SELECT MIN(nextAt) FROM Outbox WHERE ready=1 AND nextAt<9223372036854775807") fun nextOutboxAt(): Long?
    /** Until when something older for the same people, or of the same [chat], waits. Not asked by the clock: its time may have come since it was passed, and it still goes first. */
    @Query("SELECT MAX(nextAt) FROM Outbox WHERE id<:id AND ready=1 AND nextAt<9223372036854775807 AND (targets=:targets OR chat=:chat)") fun waitsBefore(id: Long, targets: String, chat: String?): Long?
    @Query("SELECT * FROM Outbox WHERE ready=0 AND again=:again AND nextAt<=:now ORDER BY id LIMIT 1") fun nextUpload(again: Boolean, now: Long): Outbox?
    @Query("SELECT MIN(nextAt) FROM Outbox WHERE ready=0 AND again=0 AND nextAt<9223372036854775807") fun nextUploadAt(): Long?
    @Query("SELECT * FROM Outbox WHERE again=1") fun againRows(): List<Outbox>
    @Query("SELECT * FROM Outbox WHERE id=:id") fun outboxRow(id: Long): Outbox?
    /** The person accepted a changed key: what was held back may go. */
    @Query("UPDATE Outbox SET nextAt=0 WHERE ready=1 AND targets LIKE '%' || :who || '%'") fun release(who: String)
    @Query("SELECT * FROM Outbox WHERE guid=:guid AND shows=1") fun outboxOf(guid: String): Outbox?
    @Query("DELETE FROM Outbox WHERE id=:id") fun dropOutbox(id: Long)
    @Query("SELECT COUNT(*) FROM Outbox WHERE guid=:guid") fun stillWaits(guid: String): Int
    /** How many letters of it have not gone at all: its file is on its way, or there is no line. One that only waits for somebody whose keys changed does not count. */
    @Query("SELECT COUNT(*) FROM Outbox WHERE guid=:guid AND (NOT ready OR nextAt<${Outbox.NEVER} AND wire NOT IN (SELECT wire FROM Sent))") fun unsent(guid: String): Int
    /** Positions of a live location that have not gone yet. */
    @Query("SELECT id FROM Outbox WHERE packet LIKE '%\"placeMove\"%' AND packet LIKE '%' || :target || '%'") fun outboxMoves(target: String): List<Long>
    /** Changes of groups that wait to be sent; what a person wrote cannot look like this, its quotes are written differently. */
    @Query("SELECT guid FROM Outbox WHERE ready=1 AND packet LIKE '%\"knows\":[%'") fun outboxGroups(): List<String>
    @Query("UPDATE Outbox SET nextAt=0 WHERE guid=:guid AND ready=1 AND nextAt<9223372036854775807") fun hurry(guid: String)
    @Query("SELECT COUNT(*) FROM Outbox") fun outboxFlow(): Flow<Int>
    @Query("UPDATE Outbox SET nextAt=0 WHERE nextAt<9223372036854775807") fun retryAll()
    @Upsert fun put(x: Sent)
    @Query("SELECT * FROM Sent WHERE wire=:wire") fun sent(wire: String): Sent?
    @Query("DELETE FROM Sent WHERE guid=:guid") fun dropSent(guid: String)
    @Query("DELETE FROM Sent WHERE at<:before") fun dropOldSent(before: Long)
    @Insert fun add(x: Parked)
    @Query("SELECT * FROM Parked WHERE `group`=:group ORDER BY id") fun parked(group: String): List<Parked>
    @Query("DELETE FROM Parked WHERE `group`=:group") fun dropParked(group: String)
    @Query("DELETE FROM Parked WHERE at<:before") fun dropOldParked(before: Long)

    // Signal protocol state
    @Upsert fun put(x: PeerDevice)
    @Query("SELECT * FROM PeerDevice WHERE account=:a") fun devices(a: String): List<PeerDevice>
    @Query("DELETE FROM PeerDevice WHERE account=:a AND device=:d") fun dropDevice(a: String, d: Int)
    @Upsert fun put(x: SessionRow)
    @Query("SELECT * FROM SessionRow WHERE account=:a AND device=:d") fun session(a: String, d: Int): SessionRow?
    @Query("SELECT device FROM SessionRow WHERE account=:a") fun sessionDevices(a: String): List<Int>
    @Query("DELETE FROM SessionRow WHERE account=:a AND device=:d") fun dropSession(a: String, d: Int)
    @Query("DELETE FROM SessionRow WHERE account=:a") fun dropSessions(a: String)
    @Query("DELETE FROM SessionRow") fun dropAllSessions()
    @Query("DELETE FROM KeyRow") fun dropAllKeys()
    @Query("DELETE FROM PeerDevice") fun dropAllPeers()
    @Upsert fun put(x: KeyRow)
    @Upsert fun putKeys(x: List<KeyRow>)
    @Query("SELECT * FROM KeyRow WHERE type=:type AND id=:id") fun key(type: Int, id: Int): KeyRow?
    @Query("SELECT * FROM KeyRow WHERE type=:type") fun keys(type: Int): List<KeyRow>
    @Query("DELETE FROM KeyRow WHERE type=:type AND id=:id") fun dropKey(type: Int, id: Int)
    @Upsert fun put(x: IdentityRow)
    @Query("SELECT `key` FROM IdentityRow WHERE account=:a") fun identity(a: String): ByteArray?

    // calls, stories, lists, folders, reminders
    @Upsert fun put(x: CallRow)
    @Query("SELECT * FROM CallRow WHERE id=:id") fun call(id: String): CallRow?
    /** The calls of a chat in which both spoke. */
    @Query("SELECT * FROM CallRow WHERE chat=:chat AND answeredAt>0 AND startedAt>:since ORDER BY startedAt") fun talks(chat: String, since: Long): List<CallRow>
    @Query("SELECT * FROM CallRow WHERE endedAt=0") fun openCalls(): List<CallRow>
    @Query("""SELECT CallRow.*, CASE WHEN h.kind=0 THEN $NAME ELSE h.title END title, CASE WHEN h.kind=0 THEN c.avatar ELSE h.avatar END avatar
        FROM CallRow JOIN Chat h ON h.id=CallRow.chat LEFT JOIN Contact c ON c.id=h.id WHERE h.locked=0 ORDER BY startedAt DESC LIMIT :most""") fun callsFlow(most: Int): Flow<List<CallItem>>
    @Query("""SELECT CallRow.*, CASE WHEN h.kind=0 THEN $NAME ELSE h.title END title, CASE WHEN h.kind=0 THEN c.avatar ELSE h.avatar END avatar
        FROM CallRow JOIN Chat h ON h.id=CallRow.chat LEFT JOIN Contact c ON c.id=h.id WHERE h.locked=0 AND CallRow.`end`=${CallEnd.MISSED} ORDER BY startedAt DESC LIMIT :most""") fun lostCallsFlow(most: Int): Flow<List<CallItem>>
    @Query("SELECT COUNT(*) FROM CallRow WHERE seen=0 AND chat $SHOWN") fun missedFlow(): Flow<Int>
    @Query("UPDATE CallRow SET seen=1") fun callsSeen()
    @Query("DELETE FROM CallRow") fun dropCalls()

    @Upsert fun put(x: WalkDay)
    @Query("SELECT * FROM WalkDay WHERE day=:day") fun walkDay(day: Long): WalkDay?
    @Query("SELECT * FROM WalkDay WHERE day BETWEEN :from AND :to ORDER BY day") fun walkFlow(from: Long, to: Long): Flow<List<WalkDay>>
    @Query("SELECT MIN(day) FROM WalkDay") fun walkFirstFlow(): Flow<Long?>
    @Query("DELETE FROM WalkDay") fun dropWalk()

    @Upsert fun put(x: Recording)
    @Query("SELECT * FROM Recording WHERE id=:id") fun recording(id: String): Recording?
    @Query("SELECT * FROM Recording WHERE id=:id") fun recordingFlow(id: String): Flow<Recording?>
    @Query("SELECT * FROM Recording") fun recordings(): List<Recording>
    @Query("SELECT * FROM Recording WHERE (:chat IS NULL AND chat $SHOWN OR chat=:chat) ORDER BY startedAt DESC") fun recordingsFlow(chat: String?): Flow<List<Recording>>
    @Query("DELETE FROM Recording WHERE id=:id") fun dropRecording(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE) fun add(x: Story): Long
    @Query("SELECT * FROM Story WHERE who=:who AND expiresAt>:now ORDER BY at") fun storiesFlow(who: String, now: Long): Flow<List<Story>>
    @Query("SELECT * FROM Story WHERE guid=:g") fun story(g: String): Story?
    @Query("SELECT DISTINCT who FROM Story WHERE seen=0") fun freshStatusFlow(): Flow<List<String>>
    @Query("SELECT guid FROM Later WHERE failed<>''") fun stuckFlow(): Flow<List<String>>
    @Query("SELECT * FROM Story WHERE expiresAt<=:now") fun oldStories(now: Long): List<Story>
    @Query("UPDATE Story SET seen=1 WHERE guid=:g") fun storySeen(g: String)
    @Query("DELETE FROM Story WHERE guid=:g") fun dropStory(g: String)
    @Query("DELETE FROM StoryViewer WHERE story=:g") fun dropViewers(g: String)
    @Query("SELECT MIN(expiresAt) FROM Story") fun nextStoryEnd(): Long?
    @Query("""SELECT c.*, COUNT(*) count, SUM(1-s.seen) fresh, MAX(s.at) latest FROM Story s JOIN Contact c ON c.id=s.who
        WHERE s.expiresAt>:now AND c.hideStory=0 AND c.bond<>4 GROUP BY c.id ORDER BY c.bond=5 DESC, MIN(s.seen), latest DESC""") fun storyGroupsFlow(now: Long): Flow<List<StoryGroup>>
    /** The same with the people whose status is muted, for the status place, which folds them in. */
    @Query("""SELECT c.*, COUNT(*) count, SUM(1-s.seen) fresh, MAX(s.at) latest FROM Story s JOIN Contact c ON c.id=s.who
        WHERE s.expiresAt>:now AND c.bond<>4 GROUP BY c.id ORDER BY latest DESC""") fun storyGroupsAllFlow(now: Long): Flow<List<StoryGroup>>
    @Query("SELECT * FROM Story WHERE who=:who AND expiresAt>:now ORDER BY at") fun storiesOf(who: String, now: Long): List<Story>
    @Upsert fun put(x: StoryViewer)
    @Query("SELECT c.*, 0 admin FROM StoryViewer v JOIN Contact c ON c.id=v.who WHERE v.story=:g ORDER BY v.at DESC") fun viewersFlow(g: String): Flow<List<Person2>>
    @Query("SELECT * FROM StoryViewer WHERE story=:g") fun viewers(g: String): List<StoryViewer>
    /** Everybody who saw a part of [me]'s status that is still up, the latest first: one row per person. */
    @Query("""SELECT c.*, 0 admin FROM StoryViewer v JOIN Story s ON s.guid=v.story JOIN Contact c ON c.id=v.who
        WHERE s.who=:me AND s.expiresAt>:now GROUP BY c.id ORDER BY MAX(v.at) DESC""") fun myViewersFlow(me: String, now: Long): Flow<List<Person2>>
    /** When somebody last saw a part of [me]'s status that is still up. */
    @Query("SELECT MAX(v.at) FROM StoryViewer v JOIN Story s ON s.guid=v.story WHERE s.who=:me AND s.expiresAt>:now") fun myLastViewFlow(me: String, now: Long): Flow<Long?>

    @Upsert fun put(x: Folder): Long
    @Query("SELECT id, mark, -1 dye FROM Contact WHERE mark!='' UNION ALL SELECT id, '' mark, CASE WHEN dye>=0 THEN dye ELSE hue END dye FROM Chat WHERE dye>=0 OR hue>=0") fun looksFlow(): Flow<List<Look>>
    @Query("SELECT * FROM Folder ORDER BY position, id") fun foldersFlow(): Flow<List<Folder>>
    @Query("SELECT * FROM Folder ORDER BY position, id") fun folders(): List<Folder>
    /** Of [ids], the files of messages, here or still to come; then those a new phone still has to get from the other one. */
    @Query("SELECT id FROM FileRow WHERE id IN (:ids) AND once=0 AND message IN (SELECT guid FROM Message WHERE deleted=0)") fun ofMessages(ids: List<Long>): List<Long>
    @Query("SELECT id FROM FileRow WHERE id IN (:ids) AND state IN (0,3) AND once=0 AND message IN (SELECT guid FROM Message WHERE deleted=0)") fun toCopy(ids: List<Long>): List<Long>
    @Query("SELECT COUNT(*) FROM FileRow WHERE id IN (:ids) AND state IN (0,1,3,5) AND once=0 AND message IN (SELECT guid FROM Message WHERE deleted=0)") fun leftToCopy(ids: List<Long>): Int
    @Query("DELETE FROM Folder WHERE id=:id") fun dropFolder(id: Long)
    @Query("UPDATE Chat SET folder=0 WHERE folder=:id") fun emptyFolder(id: Long)
    @Upsert fun put(x: InFolder)
    @Query("DELETE FROM InFolder WHERE folder=:id") fun dropInFolder(id: Long)
    @Query("SELECT chat FROM InFolder WHERE folder=:id") fun inFolder(id: Long): List<String>
    @Query("DELETE FROM InFolder WHERE chat=:chat") fun dropFoldersOf(chat: String)
    @Query("SELECT * FROM InFolder") fun inFoldersFlow(): Flow<List<InFolder>>
    @Query("SELECT folder FROM InFolder WHERE chat=:chat") fun foldersOf(chat: String): List<Long>

    @Upsert fun put(x: ListRow)
    @Upsert fun put(x: ListItem)
    @Query("SELECT * FROM ListRow WHERE id=:id") fun list(id: String): ListRow?
    @Query("SELECT * FROM ListItem WHERE id=:id") fun item(id: String): ListItem?
    @Query("SELECT * FROM ListRow WHERE gone=0 AND (:chat IS NULL AND chat $SHOWN OR chat=:chat) ORDER BY at DESC") fun listsFlow(chat: String?): Flow<List<ListRow>>
    @Query("SELECT * FROM ListRow WHERE id=:id") fun listFlow(id: String): Flow<ListRow?>
    @Query("SELECT * FROM ListItem WHERE list=:id AND gone=0 ORDER BY done, position") fun itemsFlow(id: String): Flow<List<ListItem>>
    /** One thing of a list, also one that was taken out: its journal still names it. */
    @Query("SELECT * FROM ListItem WHERE list=:id") fun everyItemFlow(id: String): Flow<List<ListItem>>
    /** The journal of a list, oldest first. [mark]: [Memory.MARK] with the name of the list. */
    @Transaction @Query("SELECT * FROM Message WHERE chat=:chat AND kind=0 AND deleted=0 AND away=0 AND extra!='' AND INSTR(extra, :mark)>0 ORDER BY at, id") fun memoriesFlow(chat: String, mark: String): Flow<List<MessageItem>>
    /** The pictures of all these journals, newest first; what the message carries stands in [FileItem.body]. */
    @Query("""SELECT f.*, m.at at, m.chat chat, m.sender sender, m.extra body FROM Message m JOIN FileRow f ON f.message=m.guid
        WHERE (:chat IS NULL AND m.chat $SHOWN OR m.chat=:chat) AND m.kind=0 AND m.deleted=0 AND m.away=0 AND m.extra!='' AND INSTR(m.extra, :mark)>0 AND f.once=0 AND f.kind IN (0,1) ORDER BY m.at DESC, f.id LIMIT 600""") fun memoryLooksFlow(chat: String?, mark: String): Flow<List<FileItem>>
    @Query("SELECT * FROM ListRow WHERE chat=:chat") fun listsOf(chat: String): List<ListRow>
    @Query("SELECT * FROM ListItem WHERE list=:id") fun allItems(id: String): List<ListItem>
    @Query("SELECT * FROM ListItem WHERE list IN (SELECT id FROM ListRow WHERE chat=:chat AND gone=0) AND gone=0") fun itemsOfChatFlow(chat: String): Flow<List<ListItem>>

    // reminders of a chat
    @Upsert fun put(x: Nudge)
    @Upsert fun put(x: NudgeSeen)
    @Upsert fun put(x: WakeUp)
    @Query("SELECT * FROM WakeUp WHERE id=:id") fun wake(id: String): WakeUp?
    @Query("SELECT * FROM WakeUp WHERE id=:id") fun wakeFlow(id: String): Flow<WakeUp?>
    @Query("SELECT * FROM WakeUp WHERE chat=:chat") fun wakesOf(chat: String): List<WakeUp>
    @Query("SELECT * FROM WakeUp WHERE chat=:chat AND gone=0 ORDER BY start, minute") fun wakesOfFlow(chat: String): Flow<List<WakeUp>>
    @Query("SELECT * FROM WakeUp WHERE gone=0") fun liveWakes(): List<WakeUp>
    @Query("SELECT MIN(next) FROM WakeUp WHERE gone=0 AND here=1 AND next>0") fun nextWake(): Long?
    @Query("DELETE FROM WakeUp WHERE chat=:chat") fun dropWakesOf(chat: String)
    @Query("SELECT * FROM Nudge WHERE id=:id") fun nudge(id: String): Nudge?
    @Query("SELECT * FROM Nudge WHERE id=:id") fun nudgeFlow(id: String): Flow<Nudge?>
    @Query("SELECT * FROM Nudge WHERE chat=:chat") fun nudgesOf(chat: String): List<Nudge>
    @Query("SELECT * FROM Nudge WHERE chat=:chat AND gone=0 ORDER BY made") fun nudgesFlow(chat: String): Flow<List<Nudge>>
    @Query("SELECT * FROM Nudge WHERE gone=0") fun liveNudges(): List<Nudge>
    @Query("SELECT MIN(t) FROM (SELECT next AS t FROM Nudge WHERE gone=0 AND off=0 AND next>0 UNION ALL SELECT snooze AS t FROM Nudge WHERE gone=0 AND off=0 AND snooze>0)") fun nextNudge(): Long?
    @Query("SELECT * FROM NudgeSeen WHERE nudge=:id") fun seenOf(id: String): List<NudgeSeen>
    @Query("SELECT * FROM NudgeSeen WHERE nudge IN (SELECT id FROM Nudge WHERE chat=:chat)") fun seenOfChatFlow(chat: String): Flow<List<NudgeSeen>>
    @Query("SELECT * FROM NudgeSeen WHERE nudge=:id") fun seenFlow(id: String): Flow<List<NudgeSeen>>
    @Query("DELETE FROM NudgeSeen WHERE nudge IN (SELECT id FROM Nudge WHERE chat=:chat)") fun dropSeenOf(chat: String)
    @Query("DELETE FROM Nudge WHERE chat=:chat") fun dropNudgesOf(chat: String)

    @Upsert fun put(x: Reminder): Long
    @Query("SELECT * FROM Reminder WHERE done=0 AND (chat IS NULL OR chat $SHOWN) ORDER BY missed=0, at") fun remindersFlow(): Flow<List<Reminder>>
    @Query("SELECT * FROM Reminder WHERE done=0 AND missed=0 AND at<=:now") fun dueReminders(now: Long): List<Reminder>
    @Query("SELECT MIN(at) FROM Reminder WHERE done=0 AND missed=0") fun nextReminder(): Long?
    @Query("SELECT * FROM Reminder WHERE id=:id") fun reminder(id: Long): Reminder?
    @Query("SELECT * FROM Reminder WHERE message=:m AND done=0") fun remindersOf(m: String): List<Reminder>
    @Query("DELETE FROM Reminder WHERE message=:m") fun dropRemindersOfMessage(m: String): Int
    @Query("SELECT COUNT(*) FROM Reminder WHERE done=0 AND missed=1") fun untoldFlow(): Flow<Int>
    /** Those of hidden chats: shown only after the person confirmed it is them. */
    @Query("SELECT * FROM Reminder WHERE done=0 AND chat IN (SELECT id FROM Chat WHERE locked=1) ORDER BY missed=0, at") fun hiddenRemindersFlow(): Flow<List<Reminder>>
    @Query("UPDATE Reminder SET missed=2 WHERE missed=1") fun told()
    @Query("DELETE FROM Reminder WHERE id=:id") fun dropReminder(id: Long)

    @Query("SELECT * FROM FileRow WHERE message='$SHELF' ORDER BY id DESC") fun shelfFlow(): Flow<List<FileRow>>
    @Query("SELECT * FROM FileRow WHERE message='$SHELF' ORDER BY id DESC") fun shelf(): List<FileRow>
    @Query("SELECT COUNT(*) FROM FileRow WHERE message='$SHELF' AND name=:hash") fun onShelf(hash: String): Int
    @Query("DELETE FROM FileRow WHERE id=:id") fun dropFile(id: Long)
    @Upsert fun put(x: Later)
    @Query("SELECT * FROM Later WHERE guid=:guid") fun later(guid: String): Later?
    @Query("SELECT * FROM Later WHERE at<=:now AND failed='' ORDER BY at, made") fun dueLater(now: Long): List<Later>
    @Query("SELECT MIN(at) FROM Later WHERE failed=''") fun nextLater(): Long?
    @Query("SELECT * FROM Later WHERE failed=:why ORDER BY at, made") fun laterFailed(why: String): List<Later>
    @Query("SELECT * FROM Later WHERE chat=:chat") fun laterOf(chat: String): List<Later>
    @Transaction @Query("SELECT * FROM Later WHERE (:chat IS NULL AND chat $SHOWN OR chat=:chat) ORDER BY at, made") fun laterFlow(chat: String?): Flow<List<LaterItem>>
    @Query("DELETE FROM Later WHERE guid=:guid") fun dropLater(guid: String)

    // what the suggestions noted, see [Trace]
    @Insert fun add(x: Trace): Long
    @Query("SELECT * FROM Trace WHERE chat=:chat AND kind IN (:kinds) ORDER BY id DESC LIMIT 1500") fun traces(chat: String, kinds: List<Int>): List<Trace>
    @Query("SELECT * FROM Trace WHERE kind=:kind ORDER BY at") fun tracesOf(kind: Int): List<Trace>
    @Query("SELECT * FROM Trace WHERE kind=${TraceKind.WROTE} AND place>0 AND at>:since ORDER BY at DESC LIMIT 1500") fun places(since: Long): List<Trace>
    @Query("SELECT COUNT(*) FROM Trace WHERE message=:m AND kind=:kind") fun traced(m: String, kind: Int): Int
    @Query("DELETE FROM Trace WHERE chat=:chat") fun dropTracesOf(chat: String)
    @Query("DELETE FROM Trace WHERE message=:m") fun dropTracesOfMessage(m: String)
    @Query("DELETE FROM Trace WHERE kind=${TraceKind.WROTE}") fun dropPlaces()
    @Query("DELETE FROM Trace") fun dropTraces()
    /** The oldest go; what was refused, the time zones and the beginning stay. */
    @Query("DELETE FROM Trace WHERE kind IN (${TraceKind.WROTE},${TraceKind.SHOWN},${TraceKind.TAKEN},${TraceKind.CHANGED}) AND id NOT IN (SELECT id FROM Trace ORDER BY id DESC LIMIT :most)") fun trimTraces(most: Int)
    @Query("SELECT COUNT(*) FROM Trace") fun countTraces(): Int
    @Query("SELECT * FROM Spot") fun spots(): List<Spot>
    @Upsert fun put(x: Spot): Long
    @Query("DELETE FROM Spot WHERE id=:id") fun dropSpot(id: Int)
    @Query("DELETE FROM Spot") fun dropSpots()
    /** A place nothing points to any more is forgotten. */
    @Query("DELETE FROM Spot WHERE seen<:before AND id NOT IN (SELECT place FROM Trace WHERE kind=${TraceKind.WROTE})") fun dropIdleSpots(before: Long)

    // erasing what belongs to a message
    @Query("DELETE FROM Reaction WHERE message=:m") fun dropReactions(m: String)
    @Query("DELETE FROM Receipt WHERE message=:m") fun dropReceipts(m: String)
    @Query("DELETE FROM OldText WHERE message=:m") fun dropOldText(m: String)
    @Query("DELETE FROM Ballot WHERE message=:m") fun dropBallots(m: String)
    @Query("DELETE FROM FileRow WHERE message=:m") fun dropFiles(m: String)
    @Query("DELETE FROM Outbox WHERE guid=:m") fun dropOutboxOf(m: String)
    @Query("DELETE FROM ListRow WHERE chat=:chat") fun dropLists(chat: String)
    @Query("DELETE FROM ListItem WHERE list IN (SELECT id FROM ListRow WHERE chat=:chat)") fun dropItems(chat: String)
    @Query("DELETE FROM CallRow WHERE chat=:chat") fun dropCallsOf(chat: String)
    @Query("DELETE FROM Reminder WHERE chat=:chat") fun dropRemindersOf(chat: String)
}

@Database(
    version = 8, exportSchema = true,
    entities = [Kv::class, Contact::class, Chat::class, Member::class, Message::class, MessageText::class, FileRow::class, Reaction::class, Receipt::class,
        OldText::class, Ballot::class, Outbox::class, Sent::class, Parked::class, PeerDevice::class, SessionRow::class, KeyRow::class, IdentityRow::class, CallRow::class, Story::class,
        StoryViewer::class, Folder::class, ListRow::class, ListItem::class, Reminder::class, Later::class, Ask::class, Held::class, InFolder::class,
        Nudge::class, NudgeSeen::class, Recording::class, WalkDay::class, Trace::class, Spot::class, WakeUp::class],
    autoMigrations = [AutoMigration(from = 1, to = 2, spec = Db.Two::class), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8)],
)
abstract class Db : RoomDatabase() {
    abstract fun dao(): Dao

    /** 8: one person wakes another ([WakeUp]). */
    /** 7: when a thing of a list was done. */
    /** 6: what the suggestions noted ([Trace], [Spot]). */
    /** 5: the steps of the days ([WalkDay]). */
    /** 4: recorded calls ([Recording]). */
    /** 3: notes, to-dos and bucket lists among the shared lists; reminders of a chat ([Nudge], [NudgeSeen]). */
    /** 2: several folders per chat, own sounds, the creator of a group, pins that end, deleting with a way back, missed reminders. */
    class Two : androidx.room.migration.AutoMigrationSpec {
        override fun onPostMigrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("INSERT OR IGNORE INTO InFolder(chat, folder) SELECT id, folder FROM Chat WHERE folder>0")
        }
    }

    companion object {
        /**
         * One for every step from a version to the next. A new version of a table needs its step here, and its schema file in
         * `schemas/` must be kept: `TakeOverTest` opens a database of every stored version with the current code.
         */
        val MIGRATIONS: Array<androidx.room.migration.Migration> = arrayOf()
    }
}

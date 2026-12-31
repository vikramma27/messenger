package app.relay.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resumeWithException

/** What a service says that does not know the question whose app is too old for a large group: it is one from before. */
internal fun beforeLarge(x: Refused) = if (x.status == 404) Refused(404, "small_groups") else x

/** The server answered, but said no. [code] is stable and is translated for people in the app. */
class Refused(val status: Int, val code: String, val detail: JsonElement? = null) : IOException(code)

// ---- what travels in requests. Byte arrays are standard Base64, as the server writes them.

@Serializable data class WireKey(val id: Int, val key: String, val sig: String? = null)

@Serializable
data class NewDevice(val name: String, val authKey: String, val registrationId: Int, val signedPreKey: WireKey, val kyberPreKey: WireKey, val preKeys: List<WireKey>, val kyberPreKeys: List<WireKey>)

@Serializable data class Session(val accountId: String, val deviceId: Int, val handle: String, val token: String, val expiresAt: Long, val serverTime: Long)
@Serializable data class ServerInfo(val name: String, val version: String, val protocol: Int, val openSignup: Boolean, val maxBlob: Long, val blobDays: Int, val turn: Boolean, val powDifficulty: Int = 0)
/** Work the phone does once before it may open an account, so that nobody can open thousands. */
@Serializable data class Riddle(val nonce: String, val difficulty: Int)
@Serializable data class AccountInfo(val accountId: String, val handle: String, val discoverable: Boolean, val admin: Boolean)
@Serializable data class DeviceInfo(val id: Int, val name: String, val created: Long, val seenDay: Long)
@Serializable data class DeviceList(val devices: List<DeviceInfo>, val current: Int)
@Serializable data class Found(val accountId: String, val handle: String, val identityKey: String) {
    /** The key as an invitation names it. The service writes keys in the ordinary alphabet, not in the one for addresses. */
    val fingerprint get() = Crypto.fingerprint(identityKey.unstd())
}
@Serializable data class FoundMany(val people: List<Found> = emptyList())
@Serializable data class NewInvite(val code: String, val days: Int)
@Serializable data class Turn(val urls: List<String>, val username: String = "", val credential: String = "", val ttl: Long = 0)
@Serializable data class KeyCounts(val preKeys: Int, val kyberPreKeys: Int)
@Serializable data class KeyUpload(val signedPreKey: WireKey? = null, val kyberPreKey: WireKey? = null, val preKeys: List<WireKey> = emptyList(), val kyberPreKeys: List<WireKey> = emptyList())
@Serializable data class DeviceBundle(val device: Int, val registrationId: Int, val signedPreKey: WireKey, val kyberPreKey: WireKey, val preKey: WireKey? = null)
@Serializable data class Bundles(val identityKey: String, val devices: List<DeviceBundle>? = null)
@Serializable data class Envelope(val guid: String, val to: String, val device: Int, val registrationId: Int, val kind: String, val body: String, val ephemeral: Boolean = false, val ttl: Long = 0, /** See [Wake]. */ val wake: Int = Wake.YES)
@Serializable data class Mismatch(val account: String, val missing: List<Int> = emptyList(), val extra: List<Int> = emptyList(), val stale: List<Int> = emptyList(), val gone: Boolean = false)
@Serializable data class Delivery(val id: Long = 0, val guid: String, val from: String, val fromDevice: Int, val kind: String, val body: String, val ts: Long)
@Serializable data class PairBox(val id: String, val seconds: Int)
@Serializable data class Frame(
    @SerialName("t") val type: String, val msgs: List<Delivery> = emptyList(), val room: Room? = null, val ids: List<String> = emptyList(),
    // the answer to one message sent over the live connection
    val n: Long = 0, val ts: Long = 0, val status: Int = 0, val error: String = "", val detail: JsonElement? = null,
    // a fleeting signal from somebody at a table ("live"): table, seat, what and one small number
    val id: String = "", val seat: Int = -1, val what: String = "", val value: Int = 0,
    // "wake": whether the service can wake this phone through Google
    val known: Boolean = false,
    // "last": when those of one's contacts were last here who let one know; "busy": how much longer they are taken to be in another call, in ms
    val of: Map<String, Long> = emptyMap(),
)

/** A clock that only goes forward, in ms: the phone's own time of day may be wrong or change, this one does not. */
fun mono(): Long = System.nanoTime() / 1_000_000L

@Serializable data class GameKind(val id: String, val minSeats: Int, val maxSeats: Int)
@Serializable data class Rooms(val rooms: List<Room>, val kinds: List<GameKind>)
/** [played]: turns in a row the app played for this person; [again]: this person asks for another round. */
@Serializable data class Seat(val account: String = "", val bot: Boolean = false, val left: Boolean = false, val online: Boolean = false, val played: Int = 0, val again: Boolean = false,
    /** The app plays for this person at once (three turns ran out) until they are back: a touch of the table, or a move. */
    val auto: Boolean = false,
    /** At a table of Hushword: this person's app knows the game with four words. */
    val four: Boolean = false,
    /** And also for one person alone. */
    val alone: Boolean = false,
    /** And as it is played today: one guesses at a time, on more rows, and the words have four to six letters. */
    val turns: Boolean = false)
@Serializable data class GameEvent(val type: String, val seat: Int = -1, val data: JsonElement = JsonNull)
/** What two people have made of one game so far, from this side. [past]: the last results (at most 20), the newest at the end: w, l or d. */
@Serializable data class Duel(val with: String, val kind: String, val won: Int = 0, val lost: Int = 0, val drawn: Int = 0, val past: String = "")
@Serializable data class Duels(val duels: List<Duel>)
/**
 * [duels]: the score with each other person at the table, before the start and at the end (then the new result is already in it).
 * [plays]: the kind as the service says it; [kind]: the game it belongs to, by which it is named, drawn and counted.
 */
@Serializable
data class Room(
    val id: String, @SerialName("kind") val plays: String, val secret: String, val host: Int, val status: String, val rev: Long, val seats: List<Seat>? = null, val you: Int,
    val minSeats: Int, val maxSeats: Int, val timeLeft: Long = 0, val twist: Boolean? = null, val game: JsonObject? = null, val events: List<GameEvent>? = null,
    val duels: List<Duel>? = null,
    /** [quick]: for older apps, true when there is a timer; [until]: when the service removes the table if nothing happens (0: not told). */
    val quick: Boolean = false, val until: Long = 0,
    /**
     * The turn timer: [clock] seconds for a turn, 0 none; [timeLeft] runs only while it does. [away]: the one on turn has no
     * connection, their time starts when they are back. Without a timer, after a long wait: [canNudge], [canPlayFor] (host);
     * [nudged]: how often the one waited for was nudged.
     */
    val clock: Int = 0, val away: Boolean = false, val canNudge: Boolean = false, val canPlayFor: Boolean = false, val nudged: Int = 0,
    /** Live: [here] the seats whose person has this table open right now; [startsIn] ms of the common count-in before the first turn. */
    val here: List<Int> = emptyList(), val startsIn: Long = 0,
    /**
     * [beginsAt]: the same moment by the service's time, one for all phones. [opens]: how long the common opening is in all, whose end
     * that moment is; 0: only a count-in. Before the start, [gathers]: the host has started it, and it begins when everybody is [here];
     * [stopped]: the last opening was broken off, because somebody went "away" from the table or "left" it.
     */
    val beginsAt: Long = 0, val opens: Long = 0, val gathers: Boolean = false, val stopped: String = "",
    /** The app would play for everybody: the table waits, without moves and without time, until one of them is back. */
    val resting: Boolean = false,
    /**
     * What makes news of this table, by the service's time, 0 when there is none: since when it is this person's turn, when they
     * were last nudged, when the others called them back. [left]: this person left the table on another of their phones.
     */
    val turnAt: Long = 0, val nudgeAt: Long = 0, val calledAt: Long = 0, val left: Boolean = false,
    /** Twofold: two that differ lie open and fold back by themselves in so many ms; until then nothing can be done. 0: nothing waits. */
    val settlesIn: Long = 0,
    /** When this phone heard it, by [mono], less the time the news was on its way: [timeLeft], [startsIn] and [settlesIn] count from here. 0: not known. */
    @Transient val got: Long = 0,
    /** Hushword: whether four words are played, one after the other (the host chooses before the start); null from a service that does not know it. */
    val four: Boolean? = null,
    /** Hushword: what the host chose for the four words: 5, each has five letters; 0, they are mixed; null from a service that knows only five. */
    val letters: Int? = null,
) {
    /**
     * While Hushword is played with four words the service says so in place of the kind, so that an older app says "unknown game" instead
     * of drawing them wrongly. For one person alone they have a name of their own: the first apps with four words know them only for several.
     */
    val fourWords: Boolean get() = plays == FOUR_WORDS || plays == FOUR_ALONE
    val kind: String get() = if (fourWords) "words" else plays
    /** When the first turn begins, by [mono] of this phone; 0: nothing is counted in. */
    val starts: Long get() = if (startsIn <= 0 || got <= 0) 0L else got + startsIn
}

private const val FOUR_WORDS = "words4"
private const val FOUR_ALONE = "words4alone"

private val JSON = "application/json".toMediaType()
private val BYTES = "application/octet-stream".toMediaType()

fun ByteArray.std(): String = java.util.Base64.getEncoder().encodeToString(this)
fun String.unstd(): ByteArray = java.util.Base64.getDecoder().decode(this)

/** The newest version of the protocol this app speaks. */
const val PROTOCOL = 1

/** Everything the app asks of one relay server. Signs in by itself when a token runs out. */
class Api(val server: ServerRef, private val signIn: suspend (Api) -> String) {
    private val http = client(server)
    private val tokenLock = Mutex()
    @Volatile var token: String? = null
    @Volatile internal var live: Socket? = null
    /** The table this phone has open right now ("" none); said again on every new connection. */
    @Volatile private var at = ""
    /** Half the last round trip over the live connection, in ms: how long news from the service is on its way. */
    @Volatile var delay = 0L
        private set

    /** This phone has the table [room] open now ("" when it does not): the others see that this person is at the table. */
    fun at(room: String) { at = room; live?.at(room) }

    /** A fleeting signal for the others at a table; dropped when there is no connection. Never stored, never queued. */
    fun tell(room: String, what: String, value: Int): Boolean = live?.tell(room, what, value) ?: false

    suspend fun info(): ServerInfo = get<ServerInfo>("/v1/server", false).also { if (it.protocol > PROTOCOL) throw Refused(426, "old_app") }
    suspend fun register(handle: String, identityKey: ByteArray, recoveryKey: ByteArray, invite: String, device: NewDevice, pow: Pair<String, String>? = null): Session =
        ask("POST", "/v1/accounts", buildJsonObject {
            put("handle", handle); put("identityKey", identityKey.std()); put("recoveryKey", recoveryKey.std()); put("invite", invite)
            if (pow != null) put("pow", buildJsonObject { put("nonce", pow.first); put("solution", pow.second) })
            put("device", json.encodeToJsonElement(NewDevice.serializer(), device))
        }, false)

    suspend fun riddle(): Riddle = get("/v1/accounts/challenge", false)

    /** Whether the service still has [account]. An older service cannot say: then the answer is true, so nothing is done. */
    suspend fun known(account: String): Boolean = try {
        get<JsonObject>("/v1/accounts/$account/known", false)["known"]?.jsonPrimitive?.content != "false"
    } catch (x: Refused) {
        if (x.status == 404) true else throw x
    }
    suspend fun nonce(): String = ask<JsonObject>("POST", "/v1/auth/challenge", null, false).getValue("nonce").jsonPrimitive.content
    suspend fun token(account: String, device: Int, nonce: String, signature: ByteArray): Session =
        ask("POST", "/v1/auth/token", buildJsonObject { put("accountId", account); put("deviceId", device); put("nonce", nonce); put("signature", signature.std()) }, false)
    suspend fun recover(account: String, nonce: String, signature: ByteArray, replace: Boolean, device: NewDevice): Session =
        ask("POST", "/v1/auth/recover", buildJsonObject {
            put("accountId", account); put("nonce", nonce); put("signature", signature.std()); put("replace", replace)
            put("device", json.encodeToJsonElement(NewDevice.serializer(), device))
        }, false)

    suspend fun me(): AccountInfo = get("/v1/accounts/me")
    suspend fun update(handle: String, discoverable: Boolean): AccountInfo = ask("PATCH", "/v1/accounts/me", buildJsonObject { put("handle", handle); put("discoverable", discoverable) })
    suspend fun deleteAccount() { ask<JsonObject>("DELETE", "/v1/accounts/me") }
    suspend fun devices(): DeviceList = get("/v1/devices")
    suspend fun removeDevice(id: Int) { ask<JsonObject>("DELETE", "/v1/devices/$id") }
    suspend fun find(handle: String): Found = get("/v1/handles/$handle")
    /** [number] in the form +914412345678; "": not to be found by a number any more. */
    suspend fun phone(number: String) { ask<JsonObject>("PUT", "/v1/phone", buildJsonObject { put("number", number) }) }
    suspend fun findPhone(number: String): FoundMany = ask("POST", "/v1/phone/find", buildJsonObject { put("number", number) })
    suspend fun invite(): NewInvite = ask("POST", "/v1/invites")
    /** [reserve]: the small relay for a voice call that finds no other way. */
    suspend fun turn(reserve: Boolean = false): Turn = get(if (reserve) "/v1/turn?reserve=1" else "/v1/turn")
    /** Where Google can wake this phone; the service checks it with Google first. */
    suspend fun wakeAt(address: String) { ask<JsonObject>("PUT", "/v1/wake", buildJsonObject { put("address", address) }) }
    suspend fun noWake() { ask<JsonObject>("DELETE", "/v1/wake") }

    /** Those of [accounts] with a phone whose app is too old for a group of more than fifty people, or was not opened since it was updated. A service from before can not say. */
    suspend fun older(accounts: Collection<String>): List<String> = try {
        json.decodeFromJsonElement(ListSerializer(String.serializer()), ask<JsonObject>("POST", "/v1/older", buildJsonObject { put("accounts", json.encodeToJsonElement(ListSerializer(String.serializer()), accounts.toList())) }).getValue("older"))
    } catch (x: Refused) { throw beforeLarge(x) }

    suspend fun keyCounts(): KeyCounts = get("/v1/keys")
    suspend fun putKeys(k: KeyUpload): KeyCounts = ask("PUT", "/v1/keys", json.encodeToJsonElement(KeyUpload.serializer(), k))
    suspend fun bundles(account: String, devices: List<Int>): Bundles = get("/v1/keys/$account" + devices.joinToString("&", if (devices.isEmpty()) "" else "?") { "device=$it" })

    /**
     * Returns the server time of acceptance. [blobs] are the files that belong to this message: the service forgets them
     * once every phone it went to has them. Goes over the live connection when there is one, which costs the service
     * next to nothing; if that breaks, the same ids make sure that nothing arrives twice.
     */
    suspend fun send(envelopes: List<Envelope>, blobs: List<String> = emptyList()): Long {
        val body = buildJsonObject {
            put("envelopes", json.encodeToJsonElement(ListSerializer(Envelope.serializer()), envelopes))
            if (blobs.isNotEmpty()) put("blobs", json.encodeToJsonElement(ListSerializer(String.serializer()), blobs))
        }
        live?.let { s ->
            val text = body.toString()
            if (text.length < LIVE_MAX) try { return s.send(text) } catch (x: Refused) { throw x } catch (_: IOException) { }
        }
        return ask<JsonObject>("POST", "/v1/messages", body).getValue("ts").jsonPrimitive.content.toLong()
    }

    // ---- pairing with a new phone
    suspend fun openPair(): PairBox = ask("POST", "/v1/pair")
    suspend fun putPair(id: String, slot: String, note: ByteArray) { call(request("/v1/pair/$id/$slot").put(note.toRequestBody(BYTES)), false).close() }
    /** The box stays open for its whole time again, as long as the new phone waits in it. An older service does not know this and says 404. */
    suspend fun keepPair(id: String) { call(request("/v1/pair/$id/keep").post(ByteArray(0).toRequestBody(BYTES))).close() }
    /** Null when nothing has arrived within the server's waiting time. */
    suspend fun getPair(id: String, slot: String): ByteArray? = call(request("/v1/pair/$id/$slot").get(), false).use { r -> if (r.code == 204) null else r.read { it.bytes() } }

    // ---- the half that opens the copy in the person's own cloud, see [Attic]
    suspend fun putHalf(proof: ByteArray, half: ByteArray): String = ask<JsonObject>("POST", "/v1/halves", buildJsonObject { put("proof", proof.std()); put("half", half.std()) }).getValue("id").jsonPrimitive.content
    /** How many wrong codes are still allowed. Null: too many were typed, the half is gone. */
    suspend fun halfLeft(id: String): Int? = try { get<JsonObject>("/v1/halves/$id").getValue("left").jsonPrimitive.content.toInt() } catch (x: Refused) { if (x.status == 404) null else throw x }
    suspend fun dropHalves(but: String = "") { call(request("/v1/halves" + if (but.isEmpty()) "" else "?but=$but").delete()).close() }
    suspend fun openHalf(id: String, proof: ByteArray): ByteArray = java.util.Base64.getDecoder().decode(ask<JsonObject>("POST", "/v1/halves/$id/open", buildJsonObject { put("proof", proof.std()) }, false).getValue("half").jsonPrimitive.content)

    // ---- games
    suspend fun rooms(): Rooms = get("/v1/rooms")
    suspend fun duels(): List<Duel> = get<Duels>("/v1/duels").duels
    /** [clock]: seconds for a turn, 0 no timer ("quick" for a service that does not know the timer yet). */
    suspend fun createRoom(kind: String, clock: Int = 0, letters: Int = 0): Room = ask("POST", "/v1/rooms", buildJsonObject { put("kind", kind); if (kind == "words") { put("four", true); put("alone", true); put("turns", true); put("letters", letters) }; if (clock > 0) { put("clock", clock); put("quick", true) } })
    suspend fun room(id: String): Room = get("/v1/rooms/$id")
    /** [four]: this app knows Hushword with four words, [turns]: as they are played today; the service plays each only when everybody's app does (an older one says nothing of it). */
    suspend fun joinRoom(id: String, secret: String, four: Boolean = true, turns: Boolean = four): Room = ask("POST", "/v1/rooms/$id/join", buildJsonObject { put("secret", secret); if (four) { put("four", true); put("alone", true) }; if (turns) put("turns", true) })
    suspend fun roomOp(id: String, op: String, seat: Int = 0): Room = ask("POST", "/v1/rooms/$id/$op", buildJsonObject { put("seat", seat) })
    /** The host starts the game: it begins when everybody who sits there has the table open, with one opening for all. [call]: whoever has not is called. */
    suspend fun startTogether(id: String, call: Boolean): Room = ask("POST", "/v1/rooms/$id/start", buildJsonObject { put("seat", 0); put("together", true); if (call) put("call", true) })
    /** With the helpers and the twist of this game, or by the plain rules. Only before the start. */
    suspend fun setRoom(id: String, twist: Boolean): Room = ask("POST", "/v1/rooms/$id/set", buildJsonObject { put("twist", twist) })
    suspend fun setFour(id: String, four: Boolean): Room = ask("POST", "/v1/rooms/$id/set", buildJsonObject { put("four", four) })
    suspend fun setLetters(id: String, letters: Int): Room = ask("POST", "/v1/rooms/$id/set", buildJsonObject { put("letters", letters) })
    suspend fun setClock(id: String, clock: Int): Room = ask("POST", "/v1/rooms/$id/set", buildJsonObject { put("clock", clock); put("quick", clock > 0) })
    suspend fun leaveRoom(id: String) { ask<JsonObject>("POST", "/v1/rooms/$id/leave", buildJsonObject { }) }
    /** [key]: the same move sent again (after a lost answer) counts once. */
    suspend fun play(id: String, action: JsonObject, key: String = ""): Room = ask("POST", "/v1/rooms/$id/action", buildJsonObject { put("action", action); if (key.isNotEmpty()) put("key", key) })

    // ---- attachments; both directions continue where they stopped

    /** [to] and [device]: the one phone it is for, when no message names it. The service forgets it once that one has it. */
    suspend fun createBlob(size: Long, to: String = "", device: Int = 0): String =
        ask<JsonObject>("POST", "/v1/blobs", buildJsonObject { put("size", size); if (to.isNotEmpty()) { put("to", to); put("device", device) } }).getValue("id").jsonPrimitive.content
    suspend fun dropBlob(id: String) { ask<JsonObject>("DELETE", "/v1/blobs/$id") }

    /** The [size] bytes of [file] after the first [skip]. */
    suspend fun upload(id: String, file: File, skip: Long = 0, size: Long = file.length() - skip, progress: (Long) -> Unit) {
        suspend fun place() = call(request("/v1/blobs/$id").head()).use { it.header("Upload-Offset")!!.toLong() }
        var offset = place()
        var again = 0
        while (offset < size) {
            val start = offset
            val trip = Trip()
            val body = object : RequestBody() {
                override fun contentType() = BYTES
                override fun contentLength() = minOf(size - start, CHUNK)
                override fun isOneShot() = true // else the library sends all of it once more from the old place when the connection breaks
                override fun writeTo(sink: BufferedSink) {
                    RandomAccessFile(file, "r").use { f ->
                        f.seek(skip + start)
                        val buf = ByteArray(64 shl 10)
                        var left = contentLength()
                        while (left > 0) {
                            val n = f.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                            if (n < 0) throw IOException("file became shorter")
                            sink.write(buf, 0, n)
                            left -= n
                            trip.moved = mono()
                            progress(start + contentLength() - left)
                        }
                    }
                }
            }
            offset = try {
                call(request("/v1/blobs/$id").patch(body).header("Upload-Offset", "$start"), trip = trip).use { it.header("Upload-Offset")!!.toLong() }
            } catch (x: Refused) {
                // More of it, or less, had come over a connection that broke than this phone knew: that is no fault of the file.
                if (x.status != 409 && x.code != "upload_interrupted") throw x
                if (++again > 5) throw IOException("its place keeps changing")
                kotlinx.coroutines.delay(again * 500L)
                place()
            } catch (x: IOException) {
                // Broken off in the middle: what has arrived is asked for over a new connection. Without a network that question fails too, and the message waits.
                if (++again > 5) throw x
                kotlinx.coroutines.delay(again * 500L)
                place()
            }
            if (offset > start) again = 0
        }
    }

    suspend fun download(id: String, to: File, progress: (Long) -> Unit) {
        if (!BLOB.matches(id)) throw Refused(404, "not_found") // it comes from somebody else's phone and becomes part of an address
        val have = if (to.exists()) to.length() else 0
        val trip = Trip()
        call(request("/v1/blobs/$id").apply { if (have > 0) header("Range", "bytes=$have-") }, accept = 416, trip = trip).use { r ->
            if (r.code == 416) return // nothing left to fetch; the checksum decides
            r.read { body ->
                java.io.FileOutputStream(to, r.code == 206).use { out ->
                    val input = body.byteStream()
                    val buf = ByteArray(64 shl 10)
                    var done = if (r.code == 206) have else 0
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        trip.moved = mono()
                        progress(done)
                    }
                }
            }
        }
    }

    // ---- live connection

    inner class Socket internal constructor(val frames: ReceiveChannel<Frame>, private val ws: WebSocket, private val answers: ConcurrentHashMap<Long, CompletableDeferred<Frame>>, private val heard: MutableStateFlow<Long>) {
        private val count = AtomicLong()

        fun ack(ids: List<Long>) = ws.send("""{"t":"ack","ids":[${ids.joinToString(",")}]}""")
        internal fun at(room: String) = ws.send(buildJsonObject { put("t", "at"); put("room", room) }.toString())
        internal fun tell(room: String, what: String, value: Int) = ws.send(buildJsonObject { put("t", "tell"); put("room", room); put("what", what); put("value", value) }.toString())
        /** The app came on the screen, or left it; [to]: who may know when that was last. The answer to coming is a frame "last". */
        internal fun seen(on: Boolean, to: Collection<String>) = ws.send(buildJsonObject { put("t", "seen"); put("on", on); put("to", kotlinx.serialization.json.JsonArray(to.map { kotlinx.serialization.json.JsonPrimitive(it) })) }.toString())
        /** This phone's person is in another call, for so many [seconds] unless it is said again; 0: is not, below 0: does not let it be known. */
        internal fun busy(seconds: Int) = ws.send("""{"t":"busy","for":$seconds}""")
        /** Is this contact in another call? The answer is a frame "busy", or nothing. */
        internal fun askBusy(who: String) = ws.send(buildJsonObject { put("t", "ask"); put("who", who) }.toString())
        private var asked = 0L
        private var lately = 0L
        private val trips = ArrayDeque<Long>()
        /**
         * Measures how long news is on its way: the service answers {"t":"clock"} at once. Three round trips one after the other
         * at the start, then one now and then; the shortest of the last few is the one least held up, and half of it is taken.
         */
        internal fun clock() { if (asked == 0L) { asked = mono(); lately = asked; ws.send("""{"t":"clock","n":1}""") } }
        internal fun clocked() {
            if (asked == 0L) return
            trips.addLast(mono() - asked); asked = 0
            while (trips.size > 6) trips.removeFirst()
            delay = (trips.min() / 2).coerceIn(0, 2_000)
            if (trips.size < 3) clock()
        }
        /** Measures again when the last time is a while ago. */
        internal fun fresh() { if (mono() - lately > 30_000) clock() }
        fun close() { if (live === this) live = null; ws.close(1000, null) }

        /** Whether the other end still answers within [ms]. Anything that comes counts. */
        internal suspend fun answers(ms: Long): Boolean {
            val before = heard.value
            return ws.send("""{"t":"clock","n":$PROBE}""") && withTimeoutOrNull(ms) { heard.first { it != before } } != null
        }

        /**
         * A line that is dead: ended at once, without a farewell nobody hears. What else was connected then is just as dead: what was
         * asked before [since] and has no answer yet is given up, and asked again by whoever needs it. A file of which something moved
         * since then is left alone; one that stands still goes on over a new connection, where it stopped.
         */
        internal fun cut(since: Long) {
            if (live === this) live = null
            ws.cancel()
            http.connectionPool.evictAll()
            asking.forEach { if (it.trip.moved <= since) it.call.cancel() }
        }

        /** These files are not needed here any more; a frame "got" confirms it. */
        internal fun got(list: List<Held>) {
            fun ids(x: List<Held>) = json.encodeToString(ListSerializer(String.serializer()), x.map { it.blob })
            val (everywhere, here) = list.partition { it.everywhere }
            ws.send("""{"t":"got","ids":${ids(here)},"drop":${ids(everywhere)}}""")
        }

        internal suspend fun send(body: String): Long {
            val n = count.incrementAndGet()
            val answer = CompletableDeferred<Frame>()
            answers[n] = answer
            try {
                if (!ws.send("{\"t\":\"send\",\"n\":$n," + body.substring(1))) throw IOException("closed")
                val f = withTimeoutOrNull(20_000) { answer.await() }
                if (f == null) { ws.cancel(); throw IOException("no answer") } // a connection that looks alive but is not
                if (f.type != "sent") throw Refused(f.status, f.error, f.detail)
                return f.ts
            } finally {
                answers.remove(n)
            }
        }
    }

    /** [Socket.frames] ends, with the reason, when the connection does. */
    /** [knows]: this app takes news of groups of more than fifty people, and says so. */
    suspend fun connect(knows: Boolean = true): Socket {
        val t = bearer()
        val frames = Channel<Frame>(Channel.UNLIMITED)
        val opened = Channel<Unit>(1)
        val answers = ConcurrentHashMap<Long, CompletableDeferred<Frame>>()
        val heard = MutableStateFlow(0L)
        val ws = http.newWebSocket(request(if (knows) "/v1/ws?can=1" else "/v1/ws").header("Authorization", "Bearer $t").build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { opened.trySend(Unit) }
            override fun onMessage(webSocket: WebSocket, text: String) {
                heard.update { it + 1 }
                runCatching { json.decodeFromString(Frame.serializer(), text) }.onSuccess { f ->
                    // Answers do not queue up behind messages that are still being opened.
                    if (f.type == "sent" || f.type == "no") answers.remove(f.n)?.complete(f) else frames.trySend(f)
                }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); end(IOException("closed")) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = end(IOException("closed"))
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (response?.code == 401) token = null
                end(if (response != null) Refused(response.code, "unauthorized") else t)
            }
            private fun end(why: Throwable) {
                opened.close(why)
                frames.close(why)
                if (live?.frames === frames) live = null
                answers.values.forEach { it.completeExceptionally(IOException("closed")) }
            }
        })
        try {
            opened.receive()
        } catch (e: Throwable) {
            ws.cancel()
            throw e
        }
        return Socket(frames, ws, answers, heard).also { live = it; if (at.isNotEmpty()) it.at(at); it.clock() }
    }

    // ---- plumbing

    private suspend inline fun <reified T> get(path: String, auth: Boolean = true): T = ask("GET", path, null, auth)

    private suspend inline fun <reified T> ask(method: String, path: String, body: JsonElement? = null, auth: Boolean = true): T {
        val b = if (method == "GET") null else (body?.toString() ?: "").toRequestBody(JSON)
        return call(request(path).method(method, b), auth).use { r -> json.decodeFromString<T>(r.read { it.string() }) }
    }

    private fun request(path: String) = Request.Builder().url(server.url + path)

    private suspend fun bearer(): String = token ?: tokenLock.withLock { token ?: signIn(this).also { token = it } }

    /** What was asked and is not answered to its end yet. */
    private val asking: MutableSet<Asked> = ConcurrentHashMap.newKeySet()

    /** When something last [moved]: a question when it was asked, a file with each part of it. */
    private class Trip { @Volatile var moved = mono() }

    /** One question to the service, and its answer once that has begun to come. */
    private inner class Asked(val call: Call, val trip: Trip) : java.io.Closeable {
        private var r: Response? = null
        val code get() = r!!.code
        fun header(name: String) = r!!.header(name)
        /** Waits for the answer to begin. */
        suspend fun begin(): Asked { asking += this; try { r = call.await() } catch (x: Throwable) { asking -= this; throw x }; return this }
        /**
         * Reads the answer. When whoever asked is cancelled meanwhile, the connection is cut as well: a read from one that has died
         * would hold up everybody who waits for the end of it, for as long as the read may last.
         */
        suspend fun <T> read(block: (ResponseBody) -> T): T = coroutineScope {
            var done = false
            val cutter = launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { if (!done) call.cancel() } }
            try { withContext(Dispatchers.IO) { block(r!!.body).also { done = true } } } finally { done = true; cutter.cancel() }
        }
        override fun close() { asking -= this; r?.close() }
    }

    private suspend fun call(b: Request.Builder, auth: Boolean = true, accept: Int = 0, trip: Trip = Trip()): Asked {
        var again = auth
        while (true) {
            val used = if (auth) bearer() else null
            if (used != null) b.header("Authorization", "Bearer $used")
            val r = Asked(http.newCall(b.build()), trip).begin()
            if (r.code in 200..299 || r.code == accept) return r
            val text = r.use { it.read { body -> body.string() } }
            if (r.code == 401 && again) {
                again = false
                if (token == used) token = null
                continue
            }
            val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            throw Refused(r.code, (o?.get("error") as? JsonPrimitive)?.content ?: "http_${r.code}", o?.get("detail"))
        }
    }

    companion object {
        private const val CHUNK = 8L shl 20
        private const val LIVE_MAX = 400_000
        /** The number of a clock question that only asks "are you there". */
        internal const val PROBE = 2L
        internal val BLOB = Regex("[A-Za-z0-9_-]{8,64}")

        fun mismatches(e: Refused): List<Mismatch> = json.decodeFromJsonElement(e.detail ?: return emptyList())

        internal suspend fun Call.await(): Response = suspendCancellableCoroutine { c ->
            c.invokeOnCancellation { cancel() }
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = c.resumeWithException(e)
                // Nobody waits for it any more: it is let go on a thread of its own, for that may write to the line, and here it can be the one that draws.
                override fun onResponse(call: Call, response: Response) = c.resume(response) { _, r, _ -> Dispatchers.IO.asExecutor().execute { r.close() } }
            })
        }

        private fun client(s: ServerRef): OkHttpClient = OkHttpClient.Builder().run {
            connectTimeout(15, TimeUnit.SECONDS)
            readTimeout(40, TimeUnit.SECONDS)
            writeTimeout(40, TimeUnit.SECONDS)
            pingInterval(45, TimeUnit.SECONDS)
            followRedirects(false)
            s.pin?.let { pin ->
                val trust = PinTrust(pin)
                sslSocketFactory(SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }.socketFactory, trust)
                hostnameVerifier { _, _ -> true } // the key itself was checked, which is stronger than a name
            }
            build()
        }
    }
}

/** Trusts exactly one server key: the one named in the invitation. */
internal class PinTrust(private val pin: String) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("no clients")
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val got = MessageDigest.getInstance("SHA-256").digest(chain[0].publicKey.encoded)
        if (!MessageDigest.isEqual(got, pin.unb64())) throw CertificateException("the server's key is not the one in the invitation")
    }
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

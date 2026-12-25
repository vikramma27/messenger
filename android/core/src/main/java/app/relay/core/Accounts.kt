package app.relay.core

import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Joining, restoring, linking a second phone, profile and devices. */
class Accounts internal constructor(private val e: Engine) {

    private fun api(server: ServerRef) = Api(server) { throw Refused(401, "unauthorized") }

    /** Looks at the server behind an invitation without joining it. A wrong key fails here. */
    suspend fun look(server: ServerRef): ServerInfo = api(server).info()

    // ---- join

    /** Opens an account. An invitation is not needed for that; it only says who becomes the first contact. */
    suspend fun join(invite: Invite, handle: String, name: String, mark: String = ""): Me = join(invite.server, handle, name, mark, invite)

    suspend fun join(server: ServerRef, handle: String, name: String, mark: String = "", invite: Invite? = null): Me {
        check(e.me.value == null) { "already_joined" }
        val a = api(server)
        val info = a.info()
        val s = open(a, info, handle, invite?.code.orEmpty()) { forgetAccount(); e.crypto.createIdentity() }
        e.setServerTime(s.serverTime)
        val m = Me(s.accountId, s.deviceId, server.copy(name = info.name), s.handle, name.trim().take(60), mark = Mark.checked(mark))
        e.tx { settle(m) }
        // The person who sent the link becomes the first contact. If that fails now, the link still works later.
        // A group's link asks to be let into the group.
        if (invite?.group != null) e.attempt { e.joins.ask(invite) }
        else if (invite?.user != null) e.attempt { e.chats.ask(invite.user, invite.who, key = invite.key, secret = invite.secret) }
        return m
    }

    /** What was sent to open an account, kept until the answer is here. */
    @Serializable private data class Begun(val host: String, val handle: String, val device: NewDevice)
    private fun Tx.begun(host: String) = kv(SIGNUP)?.let { json.decodeFromString(Begun.serializer(), it.decodeToString()) }?.takeIf { it.host == host && it.device.authKey == e.secrets.authKey().std() }

    /** Called right before the request that opens an account. */
    internal var beforeOpen: suspend () -> Unit = {}

    /**
     * Opens an account. When the answer to that is lost, the account may be there all the same, and its name would be taken by itself: the same
     * request again, with the same keys, finds it. With another name chosen meanwhile it is renamed. [clear] makes room for the new keys.
     */
    private suspend fun open(a: Api, info: ServerInfo, handle: String, code: String, clear: Tx.() -> Unit): Session {
        // Refused: that one was never opened, and this one is an ordinary sign-up.
        val found = e.tx { begun(a.server.host) }?.let { try { request(a, it, code, null) } catch (x: Refused) { if (x.status >= 500 || x.status == 429) throw x else null } }
        if (found != null) return if (found.handle == handle) found else found.copy(handle = Api(a.server) { found.token }.update(handle, false).handle)
        val (pow, next) = coroutineScope { // the riddle is solved while the keys are made
            val riddle = async { if (info.powDifficulty == 0) null else a.riddle().let { it.nonce to solve(it, handle) } }
            val old = e.tx { begun(a.server.host) }
            if (old == null) e.secrets.newAuthKey()
            val b = e.tx {
                val device = old?.device ?: run { clear(); e.crypto.newDevice(e.deviceName, e.secrets.authKey()) }
                Begun(a.server.host, handle, device).also { put(Kv(SIGNUP, json.encodeToString(Begun.serializer(), it).encodeToByteArray())) }
            }
            riddle.await() to b
        }
        return request(a, next, code, pow) ?: throw Refused(403, "pow_required")
    }

    /** One request to open an account, or the way into the one it opened before. Null: there is none, and the riddle has to be solved first. */
    private suspend fun request(a: Api, b: Begun, code: String, pow: Pair<String, String>?): Session? {
        val (key, recovery) = e.tx { e.crypto.identityKey to e.crypto.recoveryPublic }
        beforeOpen()
        return try { a.register(b.handle, key, recovery, code, b.device, pow) } catch (x: Refused) {
            if (x.code == "already_yours") {
                val id = x.detail!!.jsonPrimitive.content
                val nonce = a.nonce()
                return a.token(id, 1, nonce, e.secrets.sign("relay-auth-v1|token|$nonce|$id|1".encodeToByteArray()))
            }
            if (pow == null && x.code == "pow_required") return null
            // Refused for good: nothing was opened, and the next try begins from new. A busy or broken service says nothing about that.
            if (x.status < 500 && x.status != 429) e.tx { dropKv(SIGNUP) }
            throw x
        }
    }

    private suspend fun solve(r: Riddle, handle: String): String {
        require(r.difficulty <= 26) { "bad_riddle" } // more would keep a phone busy for minutes
        val lanes = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        return coroutineScope {
            val found = CompletableDeferred<String>()
            val work = List(lanes) { i -> launch(Dispatchers.Default) { found.complete(Pow.solve(r.nonce, handle, r.difficulty, i, lanes) { ensureActive() }) } }
            found.await().also { work.forEach { it.cancel() } }
        }
    }

    private fun Tx.settle(m: Me) {
        put(Contact(m.id, m.name, m.handle, m.about, m.picture, bond = Bond.ME, mark = m.mark))
        with(e) { saveMe(m) }
        dropKv(Engine.OUT); dropKv(SIGNUP)
        after { e.signedOut.value = 0 }
    }

    private fun Tx.forgetAccount() {
        listOf(Engine.ME, Crypto.IDENTITY, Crypto.RECOVERY, Crypto.RECOVERY_PUBLIC, SIGNUP).forEach { dropKv(it) }
        dropAllSessions(); dropAllKeys(); dropAllPeers()
    }

    // ---- codes for friends

    /** [all]: codes and until when they work. [used]: code and who came with it, so that their phones may ask again. */
    @Serializable private data class Codes(val all: Map<String, Long> = emptyMap(), val used: Map<String, String> = emptyMap())

    private fun Tx.codes() = kv(CODES)?.let { json.decodeFromString(Codes.serializer(), it.decodeToString()) } ?: Codes()
    private fun Tx.save(c: Codes) = put(Kv(CODES, json.encodeToString(Codes.serializer(), c).encodeToByteArray()))

    /**
     * Good for one person, as the invitation page says: whoever comes with it later is a request like any other. Every phone of
     * this person knows the codes, so the one that is on answers.
     */
    internal fun Tx.redeem(secret: String, from: String): Boolean {
        fun same(k: String) = MessageDigest.isEqual(k.encodeToByteArray(), secret.encodeToByteArray())
        val c = codes()
        c.used.entries.firstOrNull { same(it.key) }?.let { return it.value == from }
        val hit = c.all.entries.firstOrNull { same(it.key) } ?: return false
        if (hit.value <= e.now()) return false
        save(Codes(c.all.filterKeys { it != hit.key }.filterValues { it > e.now() }, (c.used + (hit.key to from)).entries.toList().takeLast(MAX_USED).associate { it.key to it.value }))
        with(e.chats) { sync(SyncLooks(usedCodes = mapOf(hit.key to from))) }
        return true
    }

    /** From another phone of this person. */
    internal fun Tx.takeCodes(all: Map<String, Long>, used: Map<String, String>) {
        if (all.isEmpty() && used.isEmpty()) return
        val c = codes()
        val u = (c.used + used).entries.toList().takeLast(MAX_USED).associate { it.key to it.value }
        save(Codes((c.all + all).filterKeys { it !in u }.filterValues { it > e.now() }, u))
    }

    /**
     * A code that opens the server's door for one new person and connects them with this one.
     * [door] false: only for people who already use this server.
     */
    suspend fun friendCode(door: Boolean): Invite {
        val m = e.need()
        val code = if (door) e.net().invite().code else null
        return e.tx {
            val secret = randomBytes(16).b64()
            val until = e.now() + 7 * Engine.DAY
            codes().let { save(it.copy(all = it.all.filterValues { t -> t > e.now() } + (secret to until))) }
            with(e.chats) { sync(SyncLooks(codes = mapOf(secret to until))) }
            Invite(m.server, code, m.id, m.name, Crypto.fingerprint(e.crypto.identityKey), secret)
        }
    }

    // ---- profile and account

    /** See [Media.renew]. */
    internal suspend fun renewPictures() {
        val t = e.now()
        if (t - (e.tx { kv(PICTURES) }?.decodeToString()?.toLongOrNull() ?: 0) < 20 * Engine.DAY) return
        val me = e.need()
        e.media.renew(me.picture, me.avatar)?.let { r -> e.tx { if (e.need().avatar?.hash == r.hash) with(e) { saveMe(need().copy(avatar = r)) } } }
        for (c in e.tx { chats().filter { it.kind == ChatKind.GROUP && !it.left && member(it.id, me.id)?.admin == true } }) {
            val key = "picture/${c.id}"
            fun Tx.ref() = kv(key)?.let { json.decodeFromString(FileRef.serializer(), it.decodeToString()) }
            e.media.renew(c.avatar, e.tx { ref() })?.let { r -> e.tx { if (ref()?.hash == r.hash) put(Kv(key, json.encodeToString(FileRef.serializer(), r).encodeToByteArray())) } }
        }
        e.tx { put(Kv(PICTURES, t.toString().encodeToByteArray())) }
    }

    suspend fun setProfile(name: String, about: String, picture: FileRow? = null, dropPicture: Boolean = false, mark: String? = null) = e.tx {
        val m = e.need()
        val next = m.copy(mark = mark?.let(Mark::checked) ?: m.mark, name = name.trim().take(60), about = about.trim().take(200),
            avatar = if (dropPicture) null else m.avatar, picture = picture?.let { "${it.path}:${it.key}" } ?: if (dropPicture) null else m.picture)
        with(e) { saveMe(next) }
        contact(m.id)?.let { put(it.copy(name = next.name, about = next.about, avatar = next.picture, mark = next.mark)) }
        val guid = newId()
        val card = ProfileCard(next.name, next.handle, next.about, picture?.ref() ?: next.avatar, next.mark)
        with(e) { post(card, friends().map { it.id }, guid, ready = picture == null) }
        if (picture != null) add(picture.copy(id = 0, message = guid, state = FileState.READY))
        with(e.chats) { if (picture == null) sync(card) }
        after { e.media.resume() }
    }

    suspend fun setHandle(handle: String, discoverable: Boolean) {
        val a = e.net().update(handle, discoverable)
        e.tx {
            val next = e.need().copy(handle = a.handle, discoverable = a.discoverable)
            with(e) { saveMe(next) }
            contact(next.id)?.let { put(it.copy(handle = next.handle)) }
            with(e) { post(e.chats.card().copy(handle = next.handle), friends().map { it.id }) }
        }
    }

    internal suspend fun syncAccount() {
        val a = e.net().me()
        val m = e.need()
        if (a.handle != m.handle || a.discoverable != m.discoverable || a.admin != m.admin) e.tx { with(e) { saveMe(need().copy(handle = a.handle, discoverable = a.discoverable, admin = a.admin)) } }
    }

    suspend fun devices(): DeviceList = e.net().devices()

    suspend fun removeDevice(id: Int) {
        e.net().removeDevice(id)
        e.tx { e.crypto.forget(e.need().id, id); dropKv(COPIED + id) }
    }

    /** Whether this person's other phones were asked for since the connection came up. */
    @Volatile internal var known = false
    private val asking = Mutex()
    internal suspend fun knowDevices() = asking.withLock { if (!known) learnDevices() }

    /** Learns about this person's other phones, so that they get copies of what is sent. */
    internal suspend fun syncDevices() = asking.withLock { learnDevices() }

    private suspend fun learnDevices() {
        val m = e.need()
        val ids = e.net().devices().devices.map { it.id }.filter { it != m.device }
        val (gone, new) = e.tx { val have = devices(m.id).map { it.device }; (have - ids.toSet()) to ids.filter { it !in have || !e.crypto.ready(m.id, it) } }
        if (gone.isNotEmpty()) e.tx { gone.forEach { e.crypto.forget(m.id, it) } }
        if (new.isEmpty()) { known = true; return }
        // Only devices that still have no session: one that wrote meanwhile keeps its own, or its next message could not be read.
        val b = e.net().bundles(m.id, new)
        e.tx { e.crypto.meet(m.id, m.device, m.id, b.copy(devices = b.devices?.filter { !e.crypto.ready(m.id, it.device) })) }
        known = true
    }

    /**
     * The service says this phone no longer belongs to the account, or it does not know the account any more. Both look the same
     * from here. The chats stay readable; the phone does not try again until the person links it again or erases it.
     */
    internal suspend fun removed() {
        e.wanted.value = false
        if (signOut()) e.emit(Event.Removed)
    }

    /** True the first time. */
    private suspend fun signOut(): Boolean = e.tx {
        if (kv(Engine.OUT) != null) return@tx false
        val t = e.now()
        put(Kv(Engine.OUT, t.toString().encodeToByteArray()))
        after { e.signedOut.value = t }
        true
    }

    /**
     * A signed-out phone is to be linked to the account again: it forgets the account, keeps its chats, and [link] brings
     * the account back together with what the other phone has.
     */
    suspend fun forgetHere() = e.tx {
        forgetAccount()
        dropKv(Engine.OUT)
        after { e.me.value = null; e.signedOut.value = 0 }
    }

    suspend fun deleteAccount() {
        e.tx { friends().map { it.id } }.let { if (it.isNotEmpty()) e.attempt { e.express(it, Bye, ttl = 7 * 86_400) } }
        e.net().deleteAccount()
    }

    // ---- backup

    /** 30 letters and digits, about 150 bits. No confusing characters. */
    fun newRecoveryKey(): String = buildString { randomBytes(KEY_LENGTH).forEach { append(ALPHABET[it.toInt() and 31]) } }

    suspend fun setRecoveryKey(key: String) = e.tx { put(Kv(BACKUP_KEY, tidy(key)!!.encodeToByteArray())) }
    suspend fun recoveryKey(): String? = e.tx { kv(BACKUP_KEY)?.decodeToString() }

    /** Accepts what people type: any case, spaces and dashes. Null when it cannot be a key. */
    fun tidy(typed: String): String? = typed.uppercase().filter { it.isLetterOrDigit() }.replace('O', '0').replace('I', '1').replace('L', '1').replace('U', 'V')
        .takeIf { k -> k.length == KEY_LENGTH && k.all { it in ALPHABET } }

    suspend fun backup(out: OutputStream, media: Boolean) {
        val key = recoveryKey() ?: throw IllegalStateException("no_key")
        withContext(Dispatchers.IO) { Archive(e).write(out, key.encodeToByteArray(), media) }
    }

    /**
     * Brings an account back. This phone takes the place of all earlier ones, because a backup is
     * used when they are lost; they can be linked again afterwards.
     */
    suspend fun restore(input: InputStream, typed: String): Me {
        check(e.me.value == null) { "already_joined" }
        val key = tidy(typed) ?: throw IllegalArgumentException("wrong_key")
        withContext(Dispatchers.IO) { Archive(e).read(input, key.encodeToByteArray()) }
        e.tx { put(Kv(BACKUP_KEY, key.encodeToByteArray())) }
        return try {
            enter(replace = true)
        } catch (x: Exception) {
            if (x is kotlinx.coroutines.CancellationException) throw x
            // The backup was opened: its chats stay readable on this phone, also when the service does not know the account
            // or cannot be reached. The page for a signed-out phone says what can be done.
            val old = e.tx { kv(Engine.ME) }?.let { json.decodeFromString(Me.serializer(), it.decodeToString()) } ?: throw x
            val m = old.copy(device = 0)
            e.save { it.copy(backupFolder = "", backupLast = 0, backupError = "", backupNoted = false) }
            e.tx { settle(m) }
            signOut()
            m
        }
    }

    /** Whether the service no longer has this phone's account: then [reopen] is possible. Null when that cannot be told now. */
    suspend fun accountGone(): Boolean? {
        val m = e.me.value ?: return null
        return try { !api(m.server).known(m.id) } catch (x: java.io.IOException) { null }
    }

    /**
     * The service no longer has the account: it was deleted, or the service lost it. A new account with the identity key this
     * phone already has; chats, contacts and groups stay. Contacts and groups learn the new account by themselves (see [Moves]).
     * Refused while the old account still exists, for example when only this phone was removed from it.
     */
    suspend fun reopen(): Me {
        val old = e.need()
        check(e.signedOut.value > 0) { "not_signed_out" }
        val a = api(old.server)
        check(!a.known(old.id)) { "still_there" }
        val info = a.info()
        suspend fun open(handle: String) = open(a, info, handle, "") { dropAllSessions(); dropAllKeys(); dropAllPeers() }
        // An answer that was lost: the account that was opened then, under the name it got.
        val s = try { open(e.tx { begun(old.server.host) }?.handle ?: old.handle) } catch (x: Refused) { if (x.code != "handle_taken") throw x; open(old.handle.take(20) + (10..99).random()) }
        e.setServerTime(s.serverTime)
        val m = old.copy(id = s.accountId, device = s.deviceId, handle = s.handle)
        val sig = e.tx { e.crypto.signMove(old.id, m.id) }.b64()
        e.tx {
            with(Moves.Companion) { rename(old.id, m.id, e) }
            settle(m)
            val friends = friends().map { it.id }.filter { it != m.id }
            val told = (friends + chats().filter { it.kind == ChatKind.GROUP && !it.left }.flatMap { members(it.id) }).distinct().filter { it != m.id }
            if (told.isNotEmpty()) with(e) { post(Moved(old.id, sig), told) }
            with(e.chats) { friends.forEach { if (chat(it) != null) notice(it, Notice("moved", listOf(m.id))) } }
        }
        e.wanted.value = true
        return m
    }

    /** A restored backup whose account the service did not take: "Try again" on the page of a signed-out phone. */
    suspend fun enterAgain(): Me {
        check(e.signedOut.value > 0 && e.me.value?.device == 0) { "not_restored" }
        return enter(replace = true).also { e.wanted.value = true } // it was switched off when the service said no
    }

    private suspend fun enter(replace: Boolean, chats: Pending? = null): Me {
        val old = e.tx { kv(Engine.ME) }?.let { json.decodeFromString(Me.serializer(), it.decodeToString()) } ?: throw IllegalArgumentException("wrong_file")
        val had = e.tx { chats().isNotEmpty() && !replace }
        try {
            val a = api(old.server)
            e.secrets.newAuthKey()
            val device = e.tx { dropAllSessions(); dropAllKeys(); dropAllPeers(); e.crypto.newDevice(e.deviceName, e.secrets.authKey()) }
            val nonce = a.nonce()
            val s = a.recover(old.id, nonce, e.tx { e.crypto.signRecovery("relay-auth-v1|recover|$nonce|${old.id}|0") }, replace, device)
            e.setServerTime(s.serverTime)
            val m = old.copy(device = s.deviceId, handle = s.handle)
            // The choices of the person come along; what belongs to the old phone does not: its permissions and its folder for backups.
            val kept = e.tx { kv(Engine.SETTINGS) }?.let { json.decodeFromString(Settings.serializer(), it.decodeToString()) } ?: Settings()
            e.save { kept.copy(introDone = false, backupFolder = "", backupLast = 0, backupError = "", backupNoted = false) }
            // From here on this phone belongs to the account. The chats follow; if the connection breaks or the app is closed now,
            // they come with the next connection (see [handOver]), while the service still keeps the copy.
            e.tx { if (chats != null) put(Kv(HANDING, json.encodeToString(Pending.serializer(), chats).encodeToByteArray())); settle(m) }
            return m
        } catch (x: Exception) {
            // Never half an account behind. A restore keeps what it read (see [restore]); a phone linked again keeps its own chats.
            if (!replace) { if (had) e.tx { forgetAccount() } else withContext(Dispatchers.IO) { Archive(e).clear() } }
            throw x
        }
    }

    // ---- a second phone

    /** Shown by the old phone, scanned by the new one. Useless after five minutes or one use. */
    data class LinkCode(val server: ServerRef, val box: String, val key: String) {
        fun text(scheme: String) = "$scheme://link?h=${java.net.URLEncoder.encode(server.host, "UTF-8")}&p=${server.pin.orEmpty()}&b=$box&k=$key"

        companion object {
            fun parse(text: String, scheme: String): LinkCode? = runCatching {
                val u = java.net.URI(text.trim())
                require(u.scheme.equals(scheme, true) && u.host.equals("link", true))
                val i = Invite.parse(text.trim().replaceFirst("link?", "join?"), scheme)!!
                val q = u.rawQuery.split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
                LinkCode(i.server, q.getValue("b"), q.getValue("k")).also { require(it.key.unb64().size == 32) }
            }.getOrNull()
        }
    }

    @Serializable private data class Handover(val blob: String, val key: String, val hash: String, val size: Long, val me: Me, val identity: String, val recovery: String, val recoveryPublic: String)

    suspend fun openLink(): LinkCode = LinkCode(e.need().server, e.net().openPair().id, randomBytes(32).b64())

    /** The new phone has scanned the code. [name] and [check] are shown on both phones and must agree. */
    class Newcomer internal constructor(val name: String, val check: String, internal val publicKey: ByteArray)

    /** Old phone: waits for the new one. Null when the time is over. */
    suspend fun awaitNewcomer(c: LinkCode): Newcomer? {
        val a = e.net()
        while (true) {
            val note = try { a.getPair(c.box, "new") } catch (x: Refused) { if (x.status == 404) return null else throw x } ?: continue
            val plain = runCatching { AesGcmJce(c.key.unb64()).decrypt(note, HELLO) }.getOrNull() ?: return null
            val pub = plain.copyOf(32)
            return Newcomer(plain.decodeToString(32, plain.size).take(60), checkCode(c, pub), pub)
        }
    }

    /** Old phone: the person has compared the codes and agrees. [history] sends the messages along. */
    suspend fun admit(c: LinkCode, n: Newcomer, history: Boolean) {
        val key = randomBytes(32)
        val file = java.io.File.createTempFile("handover", null, e.files.dir.parentFile)
        val t0 = e.now()
        val gap = Gap()
        val had = e.tx { gaps.add(gap); devices(e.need().id).map { it.device }.toSet() }
        try {
            withContext(Dispatchers.IO) { file.outputStream().use { Archive(e).write(it, key, media = false, messages = history) } }
            val a = e.net()
            val blob = a.createBlob(file.length())
            a.upload(blob, file) {}
            val hash = withContext(Dispatchers.IO) { sha(file) }
            val h = e.tx {
                Handover(blob, key.b64(), hash, file.length(), e.need(), kv(Crypto.IDENTITY)!!.b64(), kv(Crypto.RECOVERY)!!.b64(), kv(Crypto.RECOVERY_PUBLIC)!!.b64())
            }
            val mine = X25519.generatePrivateKey()
            val shared = Hkdf.computeHkdf("HmacSha256", X25519.computeSharedSecret(mine, n.publicKey), c.key.unb64(), HANDOVER, 32)
            a.putPair(c.box, "old", X25519.publicFromPrivate(mine) + AesGcmJce(shared).encrypt(json.encodeToString(Handover.serializer(), h).encodeToByteArray(), HANDOVER))
        } catch (x: Throwable) {
            gaps.remove(gap)
            throw x
        } finally {
            file.delete()
        }
        meetNewPhone(t0, had, gap)
    }

    /**
     * What came, was written or done here since the chats were copied for a new phone. It is not in the copy, and nobody sends it to
     * the new phone either before it has signed in. One list for each phone that is being let in; filled and emptied inside transactions.
     */
    private class Gap { val all = ArrayList<Past>() }
    private val gaps = java.util.concurrent.CopyOnWriteArrayList<Gap>()

    internal fun Tx.missed(from: String, device: Int, at: Long, wire: String, p: Packet) {
        if (gaps.isEmpty()) return
        when (p.body) { is Past, is CallSignal, is Typing, is Presence, is Resend, is Want, is Have -> return; else -> Unit } // for this moment only, or not for another phone
        gaps.forEach { if (it.all.size < 5_000) it.all.add(Past(from, device, at, wire, p)) }
    }

    private fun Tx.pass(gap: Gap, to: List<Int>) {
        for (d in to) with(e) { gap.all.forEach { if (it.from != need().id || it.device != d) post(it.copy(to = d), listOf(need().id)) } }
        gap.all.clear()
    }

    /** The new phone signs in a moment later. Until this phone knows it, what is changed here would not reach it. */
    private fun meetNewPhone(t0: Long, had: Set<Int>, gap: Gap) = e.scope.launch {
        val m = e.me.value ?: return@launch
        repeat(30) {
            kotlinx.coroutines.delay(2_000)
            val now = try { e.net().devices().devices.map { it.id } } catch (x: java.io.IOException) { return@repeat }
            val new = now.filter { it != m.device && it !in had }
            if (new.isNotEmpty()) {
                try { syncDevices() } catch (x: java.io.IOException) { return@repeat }
                e.tx { with(e.mirror) { since(t0) }; pass(gap, new) } // what changed here meanwhile
                kotlinx.coroutines.delay(5_000) // and what was just on its way
                e.tx { pass(gap, new); gaps.remove(gap) }
                return@launch
            }
        }
        gaps.remove(gap)
    }

    /** Old phone: the person stopped. The new phone hears it at once, instead of waiting out its five minutes. */
    suspend fun refuse(c: LinkCode) {
        try { e.net().putPair(c.box, "old", STOP) } catch (x: Refused) { if (x.status != 404 && x.status != 409) throw x } // gone, or answered already
    }

    /** New phone: [show] displays the check code while the old phone decides. */
    suspend fun link(c: LinkCode, show: (String) -> Unit): Me {
        check(e.me.value == null) { "already_joined" }
        val a = api(c.server)
        val mine = X25519.generatePrivateKey()
        val pub = X25519.publicFromPrivate(mine)
        a.putPair(c.box, "new", AesGcmJce(c.key.unb64()).encrypt(pub + e.deviceName.encodeToByteArray(), HELLO))
        show(checkCode(c, pub))
        val note = withTimeout(300_000) { var n: ByteArray? = null; while (n == null) n = a.getPair(c.box, "old"); n }
        check(note.size != STOP.size || !note.contentEquals(STOP)) { "link_stopped" }
        val shared = Hkdf.computeHkdf("HmacSha256", X25519.computeSharedSecret(mine, note.copyOf(32)), c.key.unb64(), HANDOVER, 32)
        val h = json.decodeFromString(Handover.serializer(), AesGcmJce(shared).decrypt(note.copyOfRange(32, note.size), HANDOVER).decodeToString())
        e.tx {
            put(Kv(Engine.ME, json.encodeToString(Me.serializer(), h.me).encodeToByteArray()))
            put(Kv(Crypto.IDENTITY, h.identity.unb64()))
            put(Kv(Crypto.RECOVERY, h.recovery.unb64()))
            put(Kv(Crypto.RECOVERY_PUBLIC, h.recoveryPublic.unb64()))
        }
        val m = enter(replace = false, Pending(h.blob, h.key, h.hash))
        try { handOver(wait = true) } catch (x: java.io.IOException) { e.fault("chats of a linked phone wait", x) }
        return m
    }

    @Serializable private data class Pending(val blob: String, val key: String, val hash: String)
    private val handing = Mutex()
    /** Tests break the copy on its way. */
    internal var beforeHandOver: suspend () -> Unit = {}

    /** A linked phone brings in the chats the other phone sent along, once. */
    internal suspend fun handOver(wait: Boolean = false) {
        val p = e.tx { kv(HANDING) }?.let { runCatching { json.decodeFromString(Pending.serializer(), it.decodeToString()) }.getOrNull() } ?: return
        if (wait) handing.lock() else if (!handing.tryLock()) return
        try {
            if (e.tx { kv(HANDING) } == null) return
            val file = java.io.File.createTempFile("handover", null, e.files.dir.parentFile)
            try {
                beforeHandOver()
                try { e.net().download(p.blob, file) {} } catch (x: Refused) { if (x.status == 404) { e.tx { dropKv(HANDING) }; return }; throw x }
                withContext(Dispatchers.IO) {
                    if (!MessageDigest.isEqual(sha(file).unb64(), p.hash.unb64())) { e.tx { dropKv(HANDING) }; throw IllegalStateException("damaged") }
                    file.inputStream().use { Archive(e).read(it, p.key.unb64(), keepAccount = true) }
                }
                e.tx { dropKv(HANDING); settle(e.need()); chats().forEach { refresh(it.id, true) } }
                e.attempt { e.net().dropBlob(p.blob) }
            } finally {
                file.delete()
            }
        } finally {
            handing.unlock()
        }
    }

    // ---- the files of a new phone

    /** How far a new phone is with getting the photos, videos and files of its chats. Null: nothing to do. */
    data class Copying(val done: Int, val all: Int)
    val copying = kotlinx.coroutines.flow.MutableStateFlow<Copying?>(null)
    private val copyLock = kotlinx.coroutines.sync.Mutex()

    /** The same of the other phones of this account, by their number: they need this one until they have everything. */
    val others: kotlinx.coroutines.flow.Flow<Map<Int, Copying>> get() = e.dao.kvStartingFlow(COPIED).map { all ->
        all.mapNotNull { kv -> (kv.k.removePrefix(COPIED).toIntOrNull() ?: return@mapNotNull null) to (copied(kv.v) ?: return@mapNotNull null) }
            // One that says nothing for days gave up or is switched off; it says so again when it goes on.
            .filter { (_, c) -> c.done < c.all && e.now() - c.at < 3 * Engine.DAY }.associate { (id, c) -> id to Copying(c.done, c.all) }
    }
    private fun copied(v: ByteArray) = runCatching { json.decodeFromString(Copied.serializer(), v.decodeToString()) }.getOrNull()

    /** Another phone of this person says how far it is. What it said later counts, whatever comes last. */
    internal fun Tx.heard(device: Int, c: Copied) {
        if (c.all < 0 || c.done < 0 || (kv(COPIED + device)?.let(::copied)?.at ?: 0) > c.at) return
        put(Kv(COPIED + device, json.encodeToString(Copied.serializer(), c).encodeToByteArray()))
    }

    private var told: Copied? = null
    /** Says it to the other phones: at the beginning, about every tenth, once in a while when it is slow, and at the end. */
    private suspend fun tell(done: Int, all: Int) {
        val t = told
        if (t != null && t.all == all && done < all && done - t.done < maxOf(1, all / 10) && e.now() - t.at < Engine.DAY / 2) return
        val c = Copied(done, all, e.now())
        e.tx { with(e.chats) { sync(SyncLooks(copied = c)) } }
        told = c
    }

    /**
     * A linked phone, or one restored from a backup without photos, gets the files the other phone had, in the background, a few at
     * a time: from the service while it still has them, otherwise from the other phone of the account or of the chat. Newest first,
     * as people look at those first. It goes on after a break, and stops when all are here or none is left to get.
     */
    internal suspend fun copyFiles() {
        val listed = e.tx { kv(COPY) }?.decodeToString()?.split(',')?.mapNotNull { it.toLongOrNull() } ?: return
        if (!copyLock.tryLock()) return
        try {
            val ids = e.tx { listed.chunked(500).flatMap { ofMessages(it) } } // not profile pictures, nor what was deleted meanwhile
            val all = ids.size
            val tried = HashMap<Long, Int>()
            var since = e.now()
            while (true) {
                val left = e.tx { ids.chunked(500).sumOf { leftToCopy(it) } }
                val done = (all - left).coerceIn(0, all)
                copying.value = Copying(done, all)
                if (done < all) tell(done, all)
                val next = e.tx { ids.chunked(500).flatMap { toCopy(it) } }.sortedDescending().filter { (tried[it] ?: 0) < 2 }.take(4)
                if (next.isEmpty()) {
                    // The rest was asked of the other phone, or failed twice: after a day of waiting it is left to a tap.
                    if (left == 0 || e.now() - since > Engine.DAY) break
                    kotlinx.coroutines.delay(5_000)
                    continue
                }
                for (id in next) {
                    tried[id] = (tried[id] ?: 0) + 1
                    if (e.media.fetch(id) == FileState.FAILED && e.online.value != Online.ON) return // a break: the next connection goes on
                }
                since = e.now()
            }
            e.tx { dropKv(COPY) }
            copying.value = null
            tell(all, all) // also when some cannot be had any more: the other phone is not needed for them
        } catch (x: Exception) {
            if (x is kotlinx.coroutines.CancellationException || x is java.io.IOException) throw x
            e.fault("copying files", x)
        } finally {
            copyLock.unlock()
        }
    }

    private fun checkCode(c: LinkCode, pub: ByteArray): String {
        val d = Hkdf.computeHkdf("HmacSha256", pub, c.key.unb64(), "check".encodeToByteArray(), 4)
        val n = ((d[0].toInt() and 0x7f) shl 24 or ((d[1].toInt() and 0xff) shl 16) or ((d[2].toInt() and 0xff) shl 8) or (d[3].toInt() and 0xff)) % 1_000_000
        return "%06d".format(java.util.Locale.ROOT, n)
    }

    private fun sha(f: java.io.File): String = MessageDigest.getInstance("SHA-256").let { d ->
        f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; d.update(b, 0, n) } }
        d.digest().b64()
    }

    internal companion object {
        const val PICTURES = "pictures"
        const val CODES = "codes"
        const val SIGNUP = "signup"
        const val BACKUP_KEY = "backupKey"
        const val COPY = "copyFiles"
        const val COPIED = "copied/"
        const val MAX_USED = 200
        const val HANDING = "handover"
        const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ" // Crockford's Base32
        const val KEY_LENGTH = 30
        val HELLO = "relay-link-hello".encodeToByteArray()
        /** The old phone's "no": one byte, where a real answer has more than a hundred. */
        val STOP = byteArrayOf(0)
        val HANDOVER = "relay-link-handover".encodeToByteArray()
    }
}

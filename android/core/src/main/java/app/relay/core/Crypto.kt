package app.relay.core

import org.signal.libsignal.protocol.DuplicateMessageException
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.fingerprint.NumericFingerprintGenerator
import org.signal.libsignal.protocol.groups.state.SenderKeyRecord
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.kem.KEMPublicKey
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SignalProtocolStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.util.KeyHelper
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.UUID

/**
 * End-to-end encryption, done entirely by libsignal (PQXDH and the Double Ratchet).
 * This class only keeps its state in the database. Every method that changes state
 * must run inside a database transaction of the engine.
 */
class Crypto(private val dao: Dao, private val now: () -> Long, private val onNewIdentity: (account: String) -> Unit) {

    internal object Type { const val ONE_TIME = 0; const val SIGNED = 1; const val KYBER_ONCE = 2; const val KYBER_LAST = 3 }

    // ---- this account

    fun createIdentity() {
        dao.put(Kv(IDENTITY, IdentityKeyPair.generate().serialize()))
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        dao.put(Kv(RECOVERY, pair.private.encoded))
        dao.put(Kv(RECOVERY_PUBLIC, pair.public.encoded))
    }

    val identityKey: ByteArray get() = identity.publicKey.serialize()
    val recoveryPublic: ByteArray get() = dao.kv(RECOVERY_PUBLIC)!!
    private val identity: IdentityKeyPair get() = IdentityKeyPair(dao.kv(IDENTITY)!!)
    private val registration: Int get() = dao.kv(REGISTRATION)!!.decodeToString().toInt()

    /** The same person under a new account: signed with the identity key that the contacts already know. */
    fun signMove(old: String, new: String): ByteArray = identity.privateKey.calculateSignature(moveText(old, new))

    /** Proves ownership of the account when a device is added. */
    fun signRecovery(text: String): ByteArray = Signature.getInstance("SHA256withECDSA").run {
        initSign(KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(dao.kv(RECOVERY)!!)))
        update(text.encodeToByteArray())
        sign()
    }

    /** Fresh keys for this phone; the identity stays. */
    fun newDevice(name: String, authKey: ByteArray): NewDevice {
        val reg = KeyHelper.generateRegistrationId(false)
        dao.put(Kv(REGISTRATION, reg.toString().encodeToByteArray()))
        dao.dropKv(OFFERED) // for a device that is no more
        return batch { NewDevice(name, authKey.std(), reg, signed(), kyber(true), List(ONE_TIME_KEYS) { oneTime() }, List(ONE_TIME_KEYS) { kyber(false) }) }
    }

    /**
     * Keys the server is running out of, and new medium-term keys once a week. They are remembered until it has them ([accepted]):
     * when the connection breaks before that, the same ones are offered again.
     */
    fun topUp(counts: KeyCounts): KeyUpload? {
        fun need(have: Int) = if (have < ONE_TIME_KEYS / 3) ONE_TIME_KEYS - have else 0
        dao.kv(OFFERED)?.let { runCatching { json.decodeFromString(KeyUpload.serializer(), it.decodeToString()) }.getOrNull() }?.let { up ->
            // Of the one-time keys only what is still missing there: they may have arrived, and only the answer was lost.
            val again = up.copy(preKeys = up.preKeys.takeIf { need(counts.preKeys) > 0 }.orEmpty(), kyberPreKeys = up.kyberPreKeys.takeIf { need(counts.kyberPreKeys) > 0 }.orEmpty())
            if (again != KeyUpload()) return again
        }
        val rotate = now() - (dao.keys(Type.SIGNED).maxOfOrNull { it.at } ?: 0) > ROTATE
        val up = batch { KeyUpload(if (rotate) signed() else null, if (rotate) kyber(true) else null, List(need(counts.preKeys)) { oneTime() }, List(need(counts.kyberPreKeys)) { kyber(false) }) }
        if (up == KeyUpload()) return null
        dao.put(Kv(OFFERED, json.encodeToString(KeyUpload.serializer(), up).encodeToByteArray()))
        return up
    }

    /** The service gives out [up] from now on. The keys before them stay for as long as something written with them can still be on its way. */
    fun accepted(up: KeyUpload) {
        dao.dropKv(OFFERED)
        for ((type, new) in listOf(Type.SIGNED to up.signedPreKey, Type.KYBER_LAST to up.kyberPreKey)) {
            dao.key(type, new?.id ?: continue)?.let { dao.put(KeyRow(type, it.id, it.record, now(), it.last)) }
            dao.keys(type).sortedBy { it.at }.zipWithNext { old, next -> if (now() - next.at > KEEP) { dao.dropKey(type, old.id); if (type == Type.KYBER_LAST) dao.dropKvStarting("used/${old.id}/") } }
        }
    }

    /** The service does not take them: the next time others are made. */
    fun refused() = dao.dropKv(OFFERED)

    /** Makes keys and writes them at the end in one go: one by one, two hundred of them kept a slow phone busy for ten seconds. */
    private inner class Batch {
        private val me = identity.privateKey
        private val rows = ArrayList<KeyRow>()
        private var id = dao.kv(COUNTER)?.decodeToString()?.toInt() ?: 0

        private fun nextId(): Int { id = id % 0xFFFFFE + 1; return id }

        fun oneTime(): WireKey {
            val r = PreKeyRecord(nextId(), ECKeyPair.generate())
            rows += KeyRow(Type.ONE_TIME, r.id, r.serialize(), now())
            return WireKey(r.id, r.keyPair.publicKey.serialize().std())
        }

        fun signed(): WireKey {
            val pair = ECKeyPair.generate()
            val sig = me.calculateSignature(pair.publicKey.serialize())
            val r = SignedPreKeyRecord(nextId(), now(), pair, sig)
            rows += KeyRow(Type.SIGNED, r.id, r.serialize(), now())
            return WireKey(r.id, pair.publicKey.serialize().std(), sig.std())
        }

        fun kyber(last: Boolean): WireKey {
            val pair = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
            val sig = me.calculateSignature(pair.publicKey.serialize())
            val r = KyberPreKeyRecord(nextId(), now(), pair, sig)
            rows += KeyRow(if (last) Type.KYBER_LAST else Type.KYBER_ONCE, r.id, r.serialize(), now(), last)
            return WireKey(r.id, pair.publicKey.serialize().std(), sig.std())
        }

        fun save() {
            if (rows.isEmpty()) return
            dao.put(Kv(COUNTER, id.toString().encodeToByteArray()))
            dao.putKeys(rows)
        }
    }

    private fun <T> batch(work: Batch.() -> T): T = Batch().run { work().also { save() } }

    // ---- other people

    fun identityOf(account: String): ByteArray? = dao.identity(account)

    /** Remembers a key that came through a trusted path, unless one is known already. */
    fun learn(account: String, key: ByteArray) {
        if (dao.identity(account) == null) dao.put(IdentityRow(account, IdentityKey(key).serialize()))
    }

    /**
     * Starts sessions with devices. An earlier session stays readable beside the new one: the other phone may have written under it
     * already, and when both start at the same moment the library lets one of the two win and expects that nobody threw it away.
     */
    fun meet(me: String, myDevice: Int, account: String, b: Bundles) {
        val key = IdentityKey(b.identityKey.unstd())
        for (d in b.devices.orEmpty()) {
            val to = SignalProtocolAddress(account, d.device)
            SessionBuilder(store, to, SignalProtocolAddress(me, myDevice)).process(PreKeyBundle(
                d.registrationId, d.device,
                d.preKey?.id ?: PreKeyBundle.NULL_PRE_KEY_ID, d.preKey?.let { ECPublicKey(it.key.unstd()) },
                d.signedPreKey.id, ECPublicKey(d.signedPreKey.key.unstd()), d.signedPreKey.sig!!.unstd(), key,
                d.kyberPreKey.id, KEMPublicKey(d.kyberPreKey.key.unstd()), d.kyberPreKey.sig!!.unstd(),
            ))
            dao.put(PeerDevice(account, d.device, d.registrationId))
        }
    }

    /** Whether something can be encrypted for this device now. The library retires a session by itself when two phones keep using different ones. */
    fun ready(account: String, device: Int) = runCatching { dao.session(account, device)?.let { SessionRecord(it.record).hasSenderChain() } == true }.getOrDefault(false)

    /** The next message starts a new session. What is on its way under the old one can still be opened. */
    fun renew(account: String, device: Int) {
        val old = dao.session(account, device) ?: return
        val r = try { SessionRecord(old.record).also { it.archiveCurrentState() } } catch (_: Exception) { return dao.dropSession(account, device) } // damaged
        dao.put(SessionRow(account, device, r.serialize()))
    }

    fun forget(account: String, device: Int) {
        dao.dropSession(account, device)
        dao.dropDevice(account, device)
    }

    class Sealed(val kind: String, val body: ByteArray)

    fun seal(me: String, myDevice: Int, account: String, device: Int, plain: ByteArray): Sealed {
        val m = SessionCipher(store, SignalProtocolAddress(me, myDevice), SignalProtocolAddress(account, device)).encrypt(plain)
        return Sealed(if (m.type == CiphertextMessage.PREKEY_TYPE) "pre" else "msg", m.serialize())
    }

    /** Thrown when the same message arrived twice; it was handled the first time. */
    class Seen : Exception()

    /** The message cannot be opened: the sender has to start again. */
    class Broken(why: Throwable) : Exception(why.javaClass.simpleName, why)

    fun open(me: String, myDevice: Int, d: Delivery): ByteArray {
        val cipher = SessionCipher(store, SignalProtocolAddress(me, myDevice), SignalProtocolAddress(d.from, d.fromDevice)) // here the own address comes first
        try {
            if (d.kind != "pre") return cipher.decrypt(SignalMessage(d.body.unstd()))
            val m = PreKeySignalMessage(d.body.unstd())
            return cipher.decrypt(m).also { dao.put(PeerDevice(d.from, d.fromDevice, m.registrationId)) }
        } catch (_: DuplicateMessageException) {
            throw Seen()
        } catch (x: Exception) {
            throw Broken(x)
        }
    }

    // ---- checking that nobody sits in between

    /** The 60 digits both people see, and the bytes behind the code they can scan. */
    class Safety(val digits: String, val code: ByteArray)

    fun safety(me: String, account: String): Safety? {
        val theirs = dao.identity(account) ?: return null
        val f = NumericFingerprintGenerator(5200).createFor(2, me.encodeToByteArray(), identity.publicKey, account.encodeToByteArray(), IdentityKey(theirs))
        return Safety(f.displayableFingerprint.displayText, f.scannableFingerprint.serialized)
    }

    fun safetyMatches(me: String, account: String, scanned: ByteArray): Boolean {
        val theirs = dao.identity(account) ?: return false
        val f = NumericFingerprintGenerator(5200).createFor(2, me.encodeToByteArray(), identity.publicKey, account.encodeToByteArray(), IdentityKey(theirs))
        return runCatching { f.scannableFingerprint.compareTo(scanned) }.getOrDefault(false)
    }

    // ---- what libsignal needs to remember

    private val store = object : SignalProtocolStore {
        override fun getIdentityKeyPair() = identity
        override fun getLocalRegistrationId() = registration
        override fun getIdentity(a: SignalProtocolAddress): IdentityKey? = dao.identity(a.name)?.let { IdentityKey(it) }

        override fun saveIdentity(a: SignalProtocolAddress, key: IdentityKey): IdentityKeyStore.IdentityChange {
            val old = dao.identity(a.name)
            if (old != null && old.contentEquals(key.serialize())) return IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
            dao.put(IdentityRow(a.name, key.serialize()))
            if (old == null) return IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
            onNewIdentity(a.name)
            return IdentityKeyStore.IdentityChange.REPLACED_EXISTING
        }

        // A changed key is accepted and shown to the person at once. For contacts that were
        // checked in person the engine holds back everything outgoing until they decide.
        // Another device of this account must have this account's key.
        override fun isTrustedIdentity(a: SignalProtocolAddress, key: IdentityKey, d: IdentityKeyStore.Direction) =
            a.name != ownAccount || key == identity.publicKey

        override fun loadSession(a: SignalProtocolAddress) = dao.session(a.name, a.deviceId)?.let { SessionRecord(it.record) } ?: SessionRecord()
        override fun loadExistingSessions(all: List<SignalProtocolAddress>) =
            all.map { a -> SessionRecord((dao.session(a.name, a.deviceId) ?: throw NoSessionException("no session")).record) }
        override fun getSubDeviceSessions(name: String): List<Int> = dao.sessionDevices(name)
        override fun storeSession(a: SignalProtocolAddress, r: SessionRecord) = dao.put(SessionRow(a.name, a.deviceId, r.serialize()))
        override fun containsSession(a: SignalProtocolAddress) = dao.session(a.name, a.deviceId) != null
        override fun deleteSession(a: SignalProtocolAddress) = dao.dropSession(a.name, a.deviceId)
        override fun deleteAllSessions(name: String) = dao.dropSessions(name)

        override fun loadPreKey(id: Int) = PreKeyRecord(key(Type.ONE_TIME, id))
        override fun storePreKey(id: Int, r: PreKeyRecord) = dao.put(KeyRow(Type.ONE_TIME, id, r.serialize(), now()))
        override fun containsPreKey(id: Int) = dao.key(Type.ONE_TIME, id) != null
        override fun removePreKey(id: Int) = dao.dropKey(Type.ONE_TIME, id)

        override fun loadSignedPreKey(id: Int) = SignedPreKeyRecord(key(Type.SIGNED, id))
        override fun loadSignedPreKeys() = dao.keys(Type.SIGNED).map { SignedPreKeyRecord(it.record) }
        override fun storeSignedPreKey(id: Int, r: SignedPreKeyRecord) = dao.put(KeyRow(Type.SIGNED, id, r.serialize(), now()))
        override fun containsSignedPreKey(id: Int) = dao.key(Type.SIGNED, id) != null
        override fun removeSignedPreKey(id: Int) = dao.dropKey(Type.SIGNED, id)

        override fun loadKyberPreKey(id: Int) = KyberPreKeyRecord((dao.key(Type.KYBER_ONCE, id) ?: dao.key(Type.KYBER_LAST, id) ?: throw InvalidKeyIdException("no key")).record)
        override fun loadKyberPreKeys() = (dao.keys(Type.KYBER_ONCE) + dao.keys(Type.KYBER_LAST)).map { KyberPreKeyRecord(it.record) }
        override fun storeKyberPreKey(id: Int, r: KyberPreKeyRecord) = dao.put(KeyRow(Type.KYBER_ONCE, id, r.serialize(), now()))
        override fun containsKyberPreKey(id: Int) = dao.key(Type.KYBER_ONCE, id) != null || dao.key(Type.KYBER_LAST, id) != null

        override fun markKyberPreKeyUsed(kyberId: Int, signedId: Int, baseKey: ECPublicKey) {
            if (dao.key(Type.KYBER_ONCE, kyberId) != null) return dao.dropKey(Type.KYBER_ONCE, kyberId)
            // The key of last resort may serve many people, but the same greeting only once.
            val seen = "used/$kyberId/$signedId/${MessageDigest.getInstance("SHA-256").digest(baseKey.serialize()).b64()}"
            if (dao.kv(seen) != null) throw ReusedBaseKeyException()
            dao.put(Kv(seen, now().toString().encodeToByteArray()))
        }

        // Groups use one encrypted copy per person, so there are no sender keys.
        override fun storeSenderKey(a: SignalProtocolAddress, id: UUID, r: SenderKeyRecord) = throw UnsupportedOperationException()
        override fun loadSenderKey(a: SignalProtocolAddress, id: UUID): SenderKeyRecord? = null

        private fun key(type: Int, id: Int) = (dao.key(type, id) ?: throw InvalidKeyIdException("no key $id")).record
    }

    var ownAccount: String = ""

    companion object {
        const val IDENTITY = "identity"
        const val RECOVERY = "recovery"
        const val RECOVERY_PUBLIC = "recoveryPublic"
        private const val REGISTRATION = "registration"
        private const val COUNTER = "keyCounter"
        private const val OFFERED = "keysOffered"
        const val ONE_TIME_KEYS = 100
        private const val DAY = 86_400_000L
        private const val ROTATE = 7 * DAY
        private const val KEEP = 30 * DAY

        /** Short form of a public key, carried in friend codes. */
        fun fingerprint(key: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(key).b64()
    }
}

internal fun moveText(old: String, new: String) = "relay-move-v1|$old|$new".encodeToByteArray()

/** True when [sig] is the statement "[old] is now [new]", signed by the identity [key] known for [old]. */
fun verifyMove(key: ByteArray, old: String, new: String, sig: ByteArray): Boolean =
    runCatching { IdentityKey(key).publicKey.verifySignature(moveText(old, new), sig) }.getOrDefault(false)

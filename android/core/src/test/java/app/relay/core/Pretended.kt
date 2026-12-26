package app.relay.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.kem.KEMPublicKey
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore
import org.signal.libsignal.protocol.util.KeyHelper

/**
 * A pretended member of a group: a real account with real keys at the real service, but no app behind it, only what is needed to read and to write.
 * So a hundred of them fit into one test. [older]: its app does not say that it takes groups of more than fifty people, as 1.1.0.
 */
internal class Pretended private constructor(private val api: Api, val name: String, private val session: Session, private val store: InMemorySignalProtocolStore) {
    val id get() = session.accountId
    val key: ByteArray get() = store.identityKeyPair.publicKey.serialize()
    private val self = SignalProtocolAddress(id, session.deviceId)
    /** Everything that could be read, in order. */
    val got = ArrayList<Packet>()
    /** So many could not be read. */
    var unread = 0
    val texts get() = got.mapNotNull { (it.body as? Text)?.text }
    val news get() = got.mapNotNull { it.body as? GroupState }

    /** Connects, takes everything that waits, and goes again. */
    suspend fun fetch(older: Boolean = false): Pretended {
        val s = api.connect(knows = !older)
        try {
            withTimeout(60_000) {
                for (f in s.frames) {
                    if (f.type == "msgs") {
                        for (d in f.msgs) {
                            val c = SessionCipher(store, self, SignalProtocolAddress(d.from, d.fromDevice))
                            val plain = try { if (d.kind == "pre") c.decrypt(PreKeySignalMessage(d.body.unstd())) else c.decrypt(SignalMessage(d.body.unstd())) } catch (_: Exception) { unread++; continue }
                            got += checkNotNull(packetOf(plain))
                        }
                        s.ack(f.msgs.map { it.id }.filter { it > 0 })
                    }
                    if (f.type == "idle") break
                }
            }
        } finally {
            s.close()
        }
        return this
    }

    /** Writes a copy for each phone of [to], as every app does. */
    suspend fun tell(body: Content, to: List<Phone>, group: String? = null): String {
        val guid = newId()
        val plain = Packet(guid, System.currentTimeMillis(), body, group, shows = body is Text).toBytes()
        api.send(to.flatMap { p ->
            val b = api.bundles(p.id, emptyList())
            b.devices.orEmpty().map { d ->
                val at = SignalProtocolAddress(p.id, d.device)
                if (!store.containsSession(at)) SessionBuilder(store, at, self).process(PreKeyBundle(d.registrationId, d.device,
                    d.preKey?.id ?: PreKeyBundle.NULL_PRE_KEY_ID, d.preKey?.let { ECPublicKey(it.key.unstd()) }, d.signedPreKey.id, ECPublicKey(d.signedPreKey.key.unstd()), d.signedPreKey.sig!!.unstd(),
                    IdentityKey(b.identityKey.unstd()), d.kyberPreKey.id, KEMPublicKey(d.kyberPreKey.key.unstd()), d.kyberPreKey.sig!!.unstd()))
                val m = SessionCipher(store, self, at).encrypt(plain)
                Envelope(guid, p.id, d.device, d.registrationId, if (m.type == CiphertextMessage.PREKEY_TYPE) "pre" else "msg", m.serialize().std())
            }
        })
        return guid
    }

    companion object {
        /** [good]: false when what the service has of its keys does not fit together. */
        suspend fun join(relay: Relay, name: String, older: Boolean = false, good: Boolean = true): Pretended {
            val me = IdentityKeyPair.generate()
            val registration = KeyHelper.generateRegistrationId(false)
            val store = InMemorySignalProtocolStore(me, registration)
            var id = 0
            val signed = ECKeyPair.generate().let { k -> SignedPreKeyRecord(++id, System.currentTimeMillis(), k, me.privateKey.calculateSignature(k.publicKey.serialize())) }
            store.storeSignedPreKey(signed.id, signed)
            val kyber = KEMKeyPair.generate(KEMKeyType.KYBER_1024).let { k -> KyberPreKeyRecord(++id, System.currentTimeMillis(), k, me.privateKey.calculateSignature(k.publicKey.serialize())) }
            store.storeKyberPreKey(kyber.id, kyber)
            val once = List(8) { PreKeyRecord(++id, ECKeyPair.generate()).also { store.storePreKey(it.id, it) } }
            val secrets = SoftSecrets()
            val device = NewDevice("$name phone", secrets.authKey().std(), registration, WireKey(signed.id, signed.keyPair.publicKey.serialize().std(), (if (good) signed.signature else ByteArray(64) { 7 }).std()),
                WireKey(kyber.id, kyber.keyPair.publicKey.serialize().std(), kyber.signature.std()), once.map { WireKey(it.id, it.keyPair.publicKey.serialize().std()) }, emptyList())
            lateinit var s: Session
            val api = Api(relay.door()) { s.token }
            s = api.register(name.lowercase(), me.publicKey.serialize(), secrets.authKey(), "", device)
            api.token = s.token
            return Pretended(api, name, s, store).fetch(older) // with that the service knows what its app can
        }

        /** [n] of them, some at a time. */
        suspend fun crowd(relay: Relay, n: Int, name: String = "player"): List<Pretended> = (0 until n).toList().some { join(relay, "${name}_$it") }

        suspend fun List<Pretended>.fetchAll(): List<Pretended> = some { it.fetch() }

        suspend fun <T, R> List<T>.some(run: suspend (T) -> R): List<R> = chunked(10).flatMap { part -> coroutineScope { part.map { async(Dispatchers.IO) { run(it) } }.awaitAll() } }

        /** They are contacts of [p], as after an invitation. */
        suspend fun List<Pretended>.knownTo(p: Phone) = p.e.tx { forEach { x -> p.e.crypto.learn(x.id, x.key); put(Contact(x.id, x.name, x.name.lowercase(), bond = Bond.FRIEND)) } }
    }
}

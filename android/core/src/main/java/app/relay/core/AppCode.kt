package app.relay.core

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.security.MessageDigest

/**
 * The person's own code for the whole app, for those who do not want the phone's PIN to open it.
 * Only a value made from the code and a secret in the phone's security chip is kept, on this phone and in no backup.
 * It keeps people out of the app; what encrypts the data is the key in the chip.
 */
class AppCode(private val file: File, private val secrets: Secrets, private val now: () -> Long = SystemClock::elapsedRealtime) {
    @Serializable private data class Head(val salt: String, val proof: String, val tries: Tries = Tries())

    private val lock = Mutex()
    private val there = MutableStateFlow(file.exists())
    val on: StateFlow<Boolean> get() = there

    private fun save(h: Head) {
        val t = File(file.path + ".new")
        t.writeText(json.encodeToString(Head.serializer(), h))
        check(t.renameTo(file) || file.delete() && t.renameTo(file)) { "cannot save" }
    }

    suspend fun set(code: String) = work {
        require(code.length in 4..64) { "short_pin" }
        val salt = randomBytes(16)
        save(Head(salt.b64(), stretch(secrets, code, salt).b64()))
        there.value = true
    }

    suspend fun check(code: String): Vault.Answer = work {
        val h = json.decodeFromString(Head.serializer(), file.readText())
        h.tries.left(now()).let { if (it > 0) return@work Vault.Answer.Wrong(it) }
        // Counted before trying, so that switching the phone off does not give a free guess.
        val tries = h.tries.another(now())
        save(h.copy(tries = tries))
        if (!MessageDigest.isEqual(stretch(secrets, code, h.salt.unb64()), h.proof.unb64())) return@work Vault.Answer.Wrong(tries.wait)
        runCatching { save(h.copy(tries = Tries())) } // the right code opens, also when the phone has just become full
        Vault.Answer.Open
    }

    suspend fun off() = work { file.delete(); there.value = false }

    private suspend fun <T> work(block: suspend () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }
}

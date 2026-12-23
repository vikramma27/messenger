package app.relay.core

import java.security.MessageDigest

/** Finds a word whose hash begins with [difficulty] zero bits. The server checks it with a single hash. */
object Pow {
    fun solve(nonce: String, handle: String, difficulty: Int, beat: () -> Unit = {}): String {
        val sha = MessageDigest.getInstance("SHA-256")
        val head = "relay-signup-v1|$nonce|$handle|".toByteArray()
        var n = 0L
        while (true) {
            if (n and 0xFFF == 0L) beat()
            val word = n.toString(36)
            sha.update(head)
            if (zeros(sha.digest(word.toByteArray())) >= difficulty) return word
            n++
        }
    }

    fun zeros(hash: ByteArray): Int {
        var n = 0
        for (b in hash) { val x = b.toInt() and 0xFF; if (x == 0) n += 8 else return n + Integer.numberOfLeadingZeros(x) - 24 }
        return n
    }
}

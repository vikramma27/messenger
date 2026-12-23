package app.relay.core

import java.security.MessageDigest

/** Finds a word whose hash begins with [difficulty] zero bits. The service checks it with a single hash. Several lanes share the search. */
object Pow {
    fun solve(nonce: String, handle: String, difficulty: Int, lane: Int = 0, lanes: Int = 1, beat: () -> Unit = {}): String {
        val sha = MessageDigest.getInstance("SHA-256")
        val head = "relay-signup-v1|$nonce|$handle|".toByteArray()
        var n = lane.toLong()
        var tries = 0
        while (true) {
            if (tries++ and 0xFFF == 0) beat()
            val word = n.toString(36)
            if (zeros(sha.digest(head + word.toByteArray())) >= difficulty) return word
            n += lanes
        }
    }

    fun zeros(hash: ByteArray): Int {
        var n = 0
        for (b in hash) { val x = b.toInt() and 0xFF; if (x == 0) n += 8 else return n + Integer.numberOfLeadingZeros(x) - 24 }
        return n
    }
}

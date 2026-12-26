package app.relay.core

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.channels.SeekableByteChannel
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/**
 * Attachments are encrypted once, with a key of their own, and stay that way: the copy on
 * the phone, the upload and the copy on the server are the same bytes. Opening a
 * file decrypts it as a stream, so nothing readable is ever written to storage.
 */
class Files(val dir: File) {
    init { dir.mkdirs() }

    class Stored(val path: String, val key: String, val hash: String, val size: Long)

    fun file(path: String): File {
        require(path.matches(NAME)) { "bad file name" } // names come from the database, but never trust a path
        return File(dir, path)
    }

    fun newPath() = newId()

    /** [write] gets a stream that encrypts. The size is that of the encrypted file. */
    fun store(write: (OutputStream) -> Unit): Stored {
        val key = randomBytes(32)
        val path = newPath()
        val part = File(dir, "$path.part")
        try {
            val sha = MessageDigest.getInstance("SHA-256")
            DigestOutputStream(part.outputStream().buffered(1 shl 16), sha).use { raw -> cipher(key).newEncryptingStream(raw, NONE).use(write) }
            val size = part.length()
            if (!part.renameTo(file(path))) throw IOException("cannot store file")
            return Stored(path, key.b64(), sha.digest().b64(), size)
        } finally {
            part.delete()
        }
    }

    fun open(path: String, key: String): InputStream = cipher(key.unb64()).newDecryptingStream(file(path).inputStream().buffered(1 shl 16), NONE)

    /** For video and long recordings: any position without reading what comes before. */
    fun seek(path: String, key: String): SeekableByteChannel =
        cipher(key.unb64()).newSeekableDecryptingChannel(RandomAccessFile(file(path), "r").channel, NONE)

    fun part(path: String) = File(dir, "$path.part")

    /** Accepts a finished download only when it is exactly what the sender described. */
    fun accept(path: String, hash: String): Boolean {
        val part = part(path)
        val sha = MessageDigest.getInstance("SHA-256")
        DigestInputStream(part.inputStream().buffered(1 shl 16), sha).use { s -> val b = ByteArray(1 shl 16); while (s.read(b) >= 0) Unit }
        if (!MessageDigest.isEqual(sha.digest(), hash.unb64())) { part.delete(); return false }
        return part.renameTo(file(path))
    }

    /** The finished download takes its place. It was compared before. */
    fun take(path: String) = part(path).renameTo(file(path))

    /** The content is unreadable without its key, which the caller deletes from the database. */
    fun drop(path: String?) { if (path != null) { file(path).delete(); part(path).delete() } }

    /** Removes files that no message refers to any more. */
    fun sweep(known: Set<String>, olderThan: Long) = dir.listFiles().orEmpty().forEach {
        if (it.name.removeSuffix(".part") !in known && it.lastModified() < olderThan) it.delete()
    }

    companion object {
        private val NAME = Regex("[A-Za-z0-9_-]{16,64}")
        private val NONE = ByteArray(0)
        private const val SEGMENT = 1 shl 16

        fun cipher(key: ByteArray) = AesGcmHkdfStreaming(key, "HmacSha256", 32, SEGMENT, 0)
    }
}

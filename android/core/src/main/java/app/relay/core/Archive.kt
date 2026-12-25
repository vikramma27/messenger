package app.relay.core

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.crypto.tink.subtle.Hkdf
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The backup file: a short header, then one encrypted stream with the rows of the database and,
 * if wanted, the attachments (which are encrypted a second time by it). The key is long and random,
 * so no slow password hashing is needed. Any changed byte makes the whole file fail.
 *
 * Never included: the state of encrypted sessions and this phone's own keys. A backup that
 * leaks together with its key shows old messages, but does not open future ones.
 */
internal class Archive(private val e: Engine) {
    private val db: SupportSQLiteDatabase get() = e.db.openHelper.writableDatabase

    fun write(out: OutputStream, key: ByteArray, media: Boolean, messages: Boolean = true) {
        val salt = randomBytes(32)
        out.write(MAGIC)
        out.write(salt)
        val files = ArrayList<String>()
        DataOutputStream(cipher(key, salt).newEncryptingStream(out, MAGIC).buffered(1 shl 16)).use { d ->
            d.writeInt(db.version)
            e.db.runInTransaction { // one consistent picture of the database
                for (t in TABLES) {
                    if (!messages && t in HISTORY) continue
                    val where = if (t == "Kv") " WHERE k IN (${KV.joinToString(",") { "'$it'" }}) OR k LIKE 'picture/%'" else ""
                    db.query("SELECT * FROM `$t`$where").use { c -> table(d, t, c) }
                }
                if (media) db.query("SELECT path FROM FileRow WHERE path IS NOT NULL AND state=${FileState.READY}").use { c -> while (c.moveToNext()) files += c.getString(0) }
                files += e.dao.pictures().map { it.substringBefore(':') }
            }
            d.writeUTF("")
            for (f in files.distinct()) {
                val file = e.files.file(f)
                if (!file.exists()) continue // deleted a moment ago
                val size = file.length()
                d.writeUTF(f)
                d.writeLong(size)
                file.inputStream().use { copy(it, d, size) }
            }
            d.writeUTF("")
        }
    }

    private fun table(d: DataOutputStream, name: String, c: Cursor) {
        d.writeUTF(name)
        d.writeInt(c.columnCount)
        c.columnNames.forEach(d::writeUTF)
        while (c.moveToNext()) {
            d.writeBoolean(true)
            for (i in 0 until c.columnCount) when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> d.writeByte(0)
                Cursor.FIELD_TYPE_INTEGER -> { d.writeByte(1); d.writeLong(c.getLong(i)) }
                Cursor.FIELD_TYPE_FLOAT -> { d.writeByte(2); d.writeDouble(c.getDouble(i)) }
                Cursor.FIELD_TYPE_STRING -> { d.writeByte(3); bytes(d, c.getString(i).encodeToByteArray()) }
                else -> { d.writeByte(4); bytes(d, c.getBlob(i)) }
            }
        }
        d.writeBoolean(false)
    }

    private fun bytes(d: DataOutputStream, b: ByteArray) { d.writeInt(b.size); d.write(b) }

    /** Remembers that reading itself failed. So a damaged file is told apart from a place that stopped giving, such as a cloud folder without a connection. */
    private class Watched(from: InputStream) : FilterInputStream(from) {
        var broke: IOException? = null
        private inline fun <T> look(read: () -> T): T = try { read() } catch (x: IOException) { broke = x; throw x }
        override fun read(): Int = look { super.read() }
        override fun read(b: ByteArray, off: Int, len: Int): Int = look { super.read(b, off, len) }
    }

    /**
     * All or nothing. [keepAccount]: this phone has signed in already and only wants the content.
     * Throws "wrong_file" for what is no backup, is damaged or cut off, "wrong_key", "newer_app", and else what really went wrong.
     */
    fun read(input: InputStream, key: ByteArray, keepAccount: Boolean = false) {
        val from = Watched(input)
        var inside: Watched? = null
        try { read(from, { inside = it }, key, keepAccount) } catch (x: IOException) {
            from.broke?.let { throw it }
            throw if (x is EOFException || inside?.broke != null) IllegalArgumentException("wrong_file", x) else x
        } catch (x: IllegalArgumentException) { throw from.broke ?: x }
    }

    private fun read(input: InputStream, opened: (Watched) -> Unit, key: ByteArray, keepAccount: Boolean) {
        val head = ByteArray(MAGIC.size + 32)
        DataInputStream(input).readFully(head)
        require(head.copyOf(MAGIC.size).contentEquals(MAGIC)) { "wrong_file" }
        val stored = ArrayList<File>()
        try {
            val d = DataInputStream(Watched(cipher(key, head.copyOfRange(MAGIC.size, head.size)).newDecryptingStream(input, MAGIC)).also(opened).buffered(1 shl 16))
            val version = try { d.readInt() } catch (x: IOException) { throw IllegalArgumentException("wrong_key", x) }
            require(version <= db.version) { "newer_app" }
            e.db.runInTransaction {
                if (!keepAccount) wipe()
                // A phone that is linked again keeps its chats: what it has of the same messages stays, and the numbers of its rows are its own.
                if (keepAccount) db.query("SELECT message,hash FROM FileRow").use { c -> while (c.moveToNext()) had += c.getString(0) + "/" + c.getString(1) }
                if (keepAccount) db.query("SELECT message,at FROM OldText").use { c -> while (c.moveToNext()) had += c.getString(0) + "/" + c.getLong(1) }
                val merge = keepAccount && db.query("SELECT 1 FROM Message LIMIT 1").use { it.moveToNext() }
                while (true) {
                    val t = d.readUTF()
                    if (t.isEmpty()) break
                    require(t in TABLES) { "wrong_file" }
                    rows(d, t, keepAccount && t == "Kv", merge && t in setOf("Message", "FileRow", "OldText"))
                }
                while (true) {
                    val f = d.readUTF()
                    if (f.isEmpty()) break
                    val size = d.readLong()
                    val file = e.files.file(f)
                    stored += file
                    file.outputStream().use { copy(d, it, size) }
                }
                require(d.read() < 0) { "wrong_file" } // reaching the end proves that nothing was cut off
                // Attachments that were left out come from the service or from another phone of the chat.
                val here = stored.map { it.name }.toSet()
                val missing = db.query("SELECT id,path FROM FileRow WHERE path IS NOT NULL").use { c -> buildList { while (c.moveToNext()) if (c.getString(1) !in here) add(c.getLong(0)) } }
                for (id in missing) db.execSQL("UPDATE FileRow SET state=CASE WHEN once=1 AND blob='' THEN ${FileState.GONE} ELSE ${FileState.REMOTE} END, path=NULL WHERE id=$id")
                // What the other phone had is fetched in the background: see [Accounts.copyFiles].
                if (missing.isNotEmpty()) db.execSQL("INSERT OR REPLACE INTO Kv(k,v) VALUES(?,?)", arrayOf<Any>(Accounts.COPY, missing.joinToString(",").encodeToByteArray()))
                db.execSQL("UPDATE FileRow SET state=${FileState.REMOTE} WHERE state IN (${FileState.LOADING},${FileState.ASKED})") // this phone asks for itself
                // Nothing waits to be sent any more on this phone: a message that had not gone yet shows "Send again" instead of waiting for ever.
                if (!keepAccount) db.execSQL("UPDATE Message SET state=${SendState.FAILED} WHERE mine=1 AND state=${SendState.WAITING}")
            }
        } catch (x: Exception) {
            stored.forEach(File::delete)
            throw x
        }
    }

    /** Files and old wordings this phone had before the copy came, by message. */
    private val had = HashSet<String>()

    private fun rows(d: DataInputStream, table: String, addOnly: Boolean, merge: Boolean) {
        val columns = List(d.readInt()) { d.readUTF() }
        val here = HashMap<String, Pair<String, Boolean>>() // name -> type, must not be null
        db.query("PRAGMA table_info(`$table`)").use { c -> while (c.moveToNext()) here[c.getString(1)] = c.getString(2) to (c.getInt(3) == 1) }
        while (d.readBoolean()) {
            val v = ContentValues(columns.size)
            for (name in columns) {
                val known = name in here
                when (d.readByte().toInt()) {
                    0 -> if (known) v.putNull("`$name`")
                    1 -> d.readLong().let { if (known) v.put("`$name`", it) }
                    2 -> d.readDouble().let { if (known) v.put("`$name`", it) }
                    3 -> bytes(d).let { if (known) v.put("`$name`", it.decodeToString()) }
                    4 -> bytes(d).let { if (known) v.put("`$name`", it) }
                    else -> throw IllegalArgumentException("wrong_file")
                }
            }
            // A backup from an older version lacks newer columns.
            for ((name, t) in here) if (name !in columns && t.second) when (t.first.uppercase()) {
                "TEXT" -> v.put("`$name`", "")
                "BLOB" -> v.put("`$name`", ByteArray(0))
                else -> v.put("`$name`", 0)
            }
            if (merge) {
                v.remove("`id`")
                val second = when (table) { "FileRow" -> v.getAsString("`hash`"); "OldText" -> v.getAsString("`at`"); else -> null }
                if (second != null && v.getAsString("`message`") + "/" + second in had) continue
            }
            db.insert("`$table`", if (addOnly) SQLiteDatabase.CONFLICT_IGNORE else SQLiteDatabase.CONFLICT_REPLACE, v)
        }
    }

    private fun bytes(d: DataInputStream): ByteArray {
        val n = d.readInt()
        require(n in 0..MAX_VALUE) { "wrong_file" }
        return ByteArray(n).also(d::readFully)
    }

    /** Removes everything, as after a fresh install. */
    fun clear() {
        e.db.runInTransaction { wipe() }
        e.files.dir.listFiles().orEmpty().forEach(File::delete)
    }

    private fun wipe() = (TABLES + STATE).forEach { db.execSQL("DELETE FROM `$it`") }

    private fun cipher(key: ByteArray, salt: ByteArray) = Files.cipher(Hkdf.computeHkdf("HmacSha256", key, salt, MAGIC, 32))

    private fun copy(from: InputStream, to: OutputStream, size: Long) {
        val b = ByteArray(1 shl 16)
        var left = size
        while (left > 0) {
            val n = from.read(b, 0, minOf(left, b.size.toLong()).toInt())
            if (n < 0) throw EOFException()
            to.write(b, 0, n)
            left -= n
        }
    }

    private companion object {
        val MAGIC = "RELAYBK1".encodeToByteArray()
        const val MAX_VALUE = 8 shl 20
        val KV = listOf(Engine.ME, Engine.SETTINGS, Crypto.IDENTITY, Crypto.RECOVERY, Crypto.RECOVERY_PUBLIC, "codes")
        val TABLES = listOf("Kv", "Contact", "Chat", "Member", "IdentityRow", "Folder", "ListRow", "ListItem", "Reminder", "Nudge", "NudgeSeen", "Later", "Message", "FileRow", "Reaction", "Receipt", "OldText", "Ballot", "CallRow", "Story", "StoryViewer")
        /** Left out when only the account, the people and the groups move to a second phone. */
        val HISTORY = setOf("Message", "FileRow", "Reaction", "Receipt", "OldText", "Ballot", "CallRow", "Story", "StoryViewer")
        val STATE = listOf("Outbox", "Sent", "Parked", "PeerDevice", "SessionRow", "KeyRow", "Ask", "Held")
    }
}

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

    /**
     * [linked]: for a second phone of this person. What waits for its time stays with the phone it was planned on: two phones would
     * both send it, and neither hears when the other one changes it or takes it back.
     */
    fun write(out: OutputStream, key: ByteArray, media: Boolean, messages: Boolean = true, linked: Boolean = false) {
        val salt = randomBytes(32)
        out.write(MAGIC)
        out.write(salt)
        val files = ArrayList<String>()
        // The database stands still while its rows are read, and [out] may be a slow folder in the cloud: so the rows go into a file of this
        // phone first, encrypted with a key that nobody keeps. Only a phone too full for that writes them straight to [out].
        val aside = File(e.files.dir.parentFile, ASIDE + newId() + ".tmp")
        val once = Files.cipher(randomBytes(32))
        try {
            val ready = try {
                DataOutputStream(once.newEncryptingStream(aside.outputStream(), MAGIC).buffered(1 shl 16)).use { rows(it, files, media, messages, linked) }
                true
            } catch (x: Exception) { if (Trouble.of(x) != Trouble.FULL) throw x; aside.delete(); files.clear(); false }
            DataOutputStream(cipher(key, salt).newEncryptingStream(out, MAGIC).buffered(1 shl 16)).use { d ->
                if (ready) once.newDecryptingStream(aside.inputStream(), MAGIC).use { it.copyTo(d, 1 shl 16) } else rows(d, files, media, messages, linked)
                aside.delete()
                attach(d, files)
            }
        } finally {
            aside.delete()
        }
    }

    /** The version and all rows, as one consistent picture of the database; what [files] go with them. */
    private fun rows(d: DataOutputStream, files: MutableList<String>, media: Boolean, messages: Boolean, linked: Boolean) {
        d.writeInt(db.version)
        e.db.runInTransaction {
            for (t in TABLES) {
                if (!messages && t in HISTORY || linked && (t == "Later" || t == WALK || t == WAKE)) continue
                val where = when {
                    t == "Kv" -> " WHERE k IN (${(if (linked) KV - Attic.KEY - Walks.PLAN - Offers.KEY - Soses.SETUP else KV).joinToString(",") { "'$it'" }})" + (ADDED + (if (linked) BESIDE else BESIDE + OWN) + (if (messages) listOf(Chats.HEARD, OnePerson.KEY) else emptyList())).joinToString("") { " OR k LIKE '$it%'" }
                    linked && t == "FileRow" -> " WHERE message NOT IN (SELECT guid FROM Later)"
                    else -> ""
                }
                db.query("SELECT * FROM `$t`$where").use { c -> table(d, t, c) }
            }
            if (media) db.query("SELECT path FROM FileRow WHERE path IS NOT NULL AND state=${FileState.READY}").use { c -> while (c.moveToNext()) files += c.getString(0) }
            // Files of a chat are asked for later, where the chat is; stickers that were kept belong to no chat, so they come along at once, the newest first.
            else if (linked && messages) { var room = SHELF_MOST; files += e.dao.shelf().filter { it.state == FileState.READY && it.path != null }.takeWhile { room -= it.size; room >= 0 }.map { it.path!! } }
            files += e.dao.pictures().map { it.substringBefore(':') } + Faces.paths(e.dao)
        }
        d.writeUTF("")
    }

    private fun attach(d: DataOutputStream, files: List<String>) {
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
        val gone = ArrayList<String>()
        try {
            val d = DataInputStream(Watched(cipher(key, head.copyOfRange(MAGIC.size, head.size)).newDecryptingStream(input, MAGIC)).also(opened).buffered(1 shl 16))
            val version = try { d.readInt() } catch (x: IOException) { throw IllegalArgumentException("wrong_key", x) }
            require(version <= db.version) { "newer_app" }
            e.db.runInTransaction {
                if (!keepAccount) wipe()
                // A phone that is linked again keeps its chats: what it has of the same messages stays, and the numbers of its rows are its own.
                val lies = HashSet<String>()
                if (keepAccount) db.query("SELECT message,hash,path,state FROM FileRow").use { c -> while (c.moveToNext()) {
                    had += c.getString(0) + "/" + c.getString(1)
                    if (!c.isNull(2) && c.getInt(3) == FileState.READY && e.files.file(c.getString(2)).exists()) lies += c.getString(2)
                } }
                // Of what is kept beside the tables the other phone knows the present state, also of what is there no more. Before version 3 it was not sent along.
                if (keepAccount && version >= 3) BESIDE.forEach { db.execSQL("DELETE FROM Kv WHERE k LIKE '$it%'") }
                if (keepAccount) db.query("SELECT message,at FROM OldText").use { c -> while (c.moveToNext()) had += c.getString(0) + "/" + c.getLong(1) }
                val merge = keepAccount && db.query("SELECT 1 FROM Message LIMIT 1").use { it.moveToNext() }
                while (true) {
                    val t = d.readUTF()
                    if (t.isEmpty()) break
                    require(t in TABLES) { "wrong_file" }
                    rows(d, t, keepAccount, merge && t in setOf("Message", "FileRow", "OldText"))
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
                folders()
                // Deleted for everybody while this phone was away: here, too, nothing of it stays.
                if (merge) {
                    val dead = "message IN (SELECT guid FROM Message WHERE deleted=1)"
                    db.query("SELECT path FROM FileRow WHERE path IS NOT NULL AND $dead").use { c -> while (c.moveToNext()) gone += c.getString(0) }
                    listOf("FileRow", "OldText", "Reaction", "Ballot").forEach { db.execSQL("DELETE FROM `$it` WHERE $dead") }
                }
                // Attachments that were left out come from the service or from another phone of the chat. Those that lie here already stay.
                val here = stored.map { it.name }.toSet() + lies
                val missing = db.query("SELECT id,path FROM FileRow WHERE path IS NOT NULL").use { c -> buildList { while (c.moveToNext()) if (c.getString(1) !in here) add(c.getLong(0)) } }
                for (id in missing) db.execSQL("UPDATE FileRow SET state=CASE WHEN once=1 AND blob='' THEN ${FileState.GONE} ELSE ${FileState.REMOTE} END, path=NULL WHERE id=$id")
                // What the other phone had is fetched in the background: see [Accounts.copyFiles]. Also what this phone knew of before and never got.
                val still = if (theirs.isEmpty()) emptyList() else db.query("SELECT id,message,hash FROM FileRow WHERE path IS NULL AND once=0 AND state!=${FileState.READY}").use { c -> buildList { while (c.moveToNext()) if (c.getString(1) + "/" + c.getString(2) in theirs) add(c.getLong(0)) } }
                val get = (missing + still).distinct()
                if (get.isNotEmpty()) db.execSQL("INSERT OR REPLACE INTO Kv(k,v) VALUES(?,?)", arrayOf<Any>(Accounts.COPY, get.joinToString(",").encodeToByteArray()))
                db.execSQL("UPDATE FileRow SET state=${FileState.REMOTE} WHERE state IN (${FileState.LOADING},${FileState.ASKED})") // this phone asks for itself
                // Nothing waits to be sent any more on this phone: a message that had not gone yet shows "Send again" instead of waiting for ever.
                if (!keepAccount) db.execSQL("UPDATE Message SET state=${SendState.FAILED} WHERE mine=1 AND state=${SendState.WAITING}")
            }
        } catch (x: Exception) {
            stored.forEach(File::delete)
            throw x
        }
        gone.forEach(e.files::drop)
    }

    /** Files and old wordings this phone had before the copy came, by message; and those of these files that the other phone has. */
    private val had = HashSet<String>()
    private val theirs = HashSet<String>()
    /** What an older app sent along although it waits for its time there. */
    private val planned = HashSet<String>()
    /** The numbers of the other phone's folders, and the ones they have here; the first folder of each chat, by the other phone's number. */
    private val shelves = HashMap<Long, Long>()
    private val first = HashMap<String, Long>()
    private var shelved = false

    /** For a linked phone: folders are the same by their name, and their numbers are this phone's own. True: nothing is left to be done with this row. */
    private fun linked(table: String, v: ContentValues): Boolean {
        when (table) {
            "Later" -> { planned += v.getAsString("`guid`"); return true }
            "FileRow" -> return v.getAsString("`message`") in planned
            "Chat" -> {
                val id = v.getAsString("`id`")
                v.getAsLong("`folder`")?.takeIf { it > 0 }?.let { first[id] = it }
                v.put("`folder`", 0L)
                db.execSQL("DELETE FROM InFolder WHERE chat=?", arrayOf<Any>(id)) // as it is now on the other phone
            }
            "Folder" -> {
                val theirs = v.getAsLong("`id`")
                val same = db.query("SELECT id FROM Folder WHERE name=?", arrayOf<Any>(v.getAsString("`name`"))).use { c -> if (c.moveToNext()) c.getLong(0) else null }
                if (same == null) v.remove("`id`") else v.put("`id`", same)
                shelves[theirs] = db.insert("`Folder`", SQLiteDatabase.CONFLICT_REPLACE, v)
                return true
            }
            "InFolder" -> v.put("`folder`", shelves[v.getAsLong("`folder`")] ?: return true)
        }
        return false
    }

    /** Older copies know one folder of each chat only. A folder that is no more on the other phone, and is empty here, goes. */
    private fun folders() {
        first.forEach { (chat, f) -> shelves[f]?.let { db.execSQL("UPDATE Chat SET folder=? WHERE id=?", arrayOf<Any>(it, chat)) } }
        db.execSQL("INSERT OR IGNORE INTO InFolder(chat, folder) SELECT id, folder FROM Chat WHERE folder IN (SELECT id FROM Folder)")
        if (shelved) db.execSQL("DELETE FROM Folder WHERE id NOT IN (${shelves.values.joinToString(",")}) AND id NOT IN (SELECT folder FROM InFolder)")
    }

    private fun rows(d: DataInputStream, table: String, keepAccount: Boolean, merge: Boolean) {
        val columns = List(d.readInt()) { d.readUTF() }
        if (keepAccount && table == "Folder") shelved = true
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
            if (keepAccount && linked(table, v)) continue
            if (merge) {
                v.remove("`id`")
                val second = when (table) { "FileRow" -> v.getAsString("`hash`"); "OldText" -> v.getAsString("`at`"); else -> null }
                val same = second?.let { v.getAsString("`message`") + "/" + it }
                if (same != null && same in had) {
                    if (table == "FileRow" && v.getAsString("`path`") != null) theirs += same
                    continue
                }
            }
            val addOnly = keepAccount && table == "Kv" && BESIDE.none { v.getAsString("`k`").startsWith(it) }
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

    private fun wipe() = (TABLES + STATE + HERE).forEach { db.execSQL("DELETE FROM `$it`") }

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

    companion object {
        /** The first letters of the names of files that are only there while a copy is made. */
        const val ASIDE = "backup"
        private val MAGIC = "RELAYBK1".encodeToByteArray()
        private const val MAX_VALUE = 8 shl 20
        private val KV = listOf(Engine.ME, Engine.SETTINGS, Crypto.IDENTITY, Crypto.RECOVERY, Crypto.RECOVERY_PUBLIC, "codes", Accounts.OWN_NUMBER, Attic.KEY, Walks.PLAN, Offers.KEY, Soses.SETUP)
        /** The steps of the days. A second phone counts for itself, or not at all: two that count the same walk would make two of it. */
        private const val WALK = "WalkDay"
        /** The wake-ups. They ring on the phone where somebody agreed to them, and never on two at once. */
        private const val WAKE = "WakeUp"
        /** So much of the kept stickers a linked phone gets. */
        private const val SHELF_MOST = 64L shl 20
        /** Kept in Kv under a name for each chat or person: pictures of groups, their links and who asks to come in, since when only admins write, refused reminders, old profile pictures, and who was a contact before being blocked. */
        private val BESIDE = listOf("picture/", Accounts.NUMBER, Joins.LINK, Joins.ASK, Joins.WAIT, Chats.QUIET_AT, Chats.BLOCKED_FROM, Together.REFUSED, Nears.KEY, Nears.SUN, Faces.KEY, Faces.RULE, Soses.MUTED, Plays.CHAIN, Plays.GONE_AT, Threads.KEY, Threads.KNOT, Threads.SAID, Threads.GONE, Threads.EARLY, Wakes.MORE, Skies.KEY, AtlasGuesses.KEY)
        /** Comes along to every copy, and on a phone that has some already nothing of its own is replaced. */
        private val ADDED = listOf(Stickers.KEY, GardenShelf.KEY)
        /** `Recording` is not here on purpose: nothing about a recorded call leaves the phone, neither to the Drive nor to a linked phone. */
        /** What this phone itself put into the person's own cloud, and what it took off its storage: a phone that takes its place has to know, a second one does not. */
        private val OWN = listOf(Attic.HAS, Attic.OVER, Space.CLEARED, Wakes.ALWAYS, Nears.SENDS) // the last: which phone rings by itself; two would ring at once
        private val TABLES = listOf("Kv", "Contact", "Chat", "Member", "IdentityRow", "Folder", "InFolder", "ListRow", "ListItem", "Reminder", "Nudge", "NudgeSeen", WAKE, "Later", "Message", "FileRow", "Reaction", "Receipt", "OldText", "Ballot", "CallRow", "Story", "StoryViewer", WALK)
        /** Left out when only the account, the people and the groups move to a second phone. */
        private val HISTORY = setOf("Message", "FileRow", "Reaction", "Receipt", "OldText", "Ballot", "CallRow", "Story", "StoryViewer")
        /** What the suggestions noted, the places above all, stays on the phone it was noted on: in no copy, and gone with everything else. */
        private val HERE = listOf("Trace", "Spot")
        private val STATE = listOf("Outbox", "Sent", "Parked", "PeerDevice", "SessionRow", "KeyRow", "Ask", "Held")
    }
}

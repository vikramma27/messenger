package app.relay.core

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Every version of the app must take over the chats of every earlier one. A database is built from each stored schema file,
 * exactly as that version left it, and opened with the code of today: a changed table without a new version and its step fails here.
 */
@RunWith(RobolectricTestRunner::class)
class TakeOverTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val dir = File("schemas/app.relay.core.Db")

    private fun schema(f: File) = json.parseToJsonElement(f.readText()).jsonObject.getValue("database").jsonObject
    private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content
    private fun JsonObject.list(k: String) = this[k]?.jsonArray.orEmpty()

    /** The database a phone of that version has, with one contact, one chat and one message in it. */
    private fun old(s: JsonObject, file: File) {
        file.delete()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (t in s.list("entities").map { it.jsonObject }) {
                val name = t.str("tableName")
                db.execSQL(t.str("createSql").replace("\${TABLE_NAME}", name))
                t.list("indices").forEach { db.execSQL(it.jsonObject.str("createSql").replace("\${TABLE_NAME}", name)) }
                t.list("contentSyncTriggers").forEach { db.execSQL(it.jsonPrimitive.content) }
            }
            s.list("views").forEach { v -> v.jsonObject.let { db.execSQL(it.str("createSql").replace("\${VIEW_NAME}", it.str("viewName"))) } }
            s.list("setupQueries").forEach { db.execSQL(it.jsonPrimitive.content) }
            for (t in s.list("entities").map { it.jsonObject }.filter { it.str("tableName") in listOf("Contact", "Chat", "Message") }) {
                val fields = t.list("fields").map { it.jsonObject }
                val values = fields.map { when (it.str("affinity")) { "TEXT" -> "'kept'"; "REAL" -> "1.0"; "BLOB" -> "x'00'"; else -> "0" } }
                db.execSQL("INSERT INTO `${t.str("tableName")}` (${fields.joinToString { "`" + it.str("columnName") + "`" }}) VALUES (${values.joinToString()})")
            }
            db.version = s.getValue("version").jsonPrimitive.content.toInt()
        }
    }

    @Test fun everyStoredVersionIsTakenOver() = runBlocking {
        val files = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedBy { it.nameWithoutExtension.toInt() }
        assertTrue("no schema files in ${dir.absolutePath}", files.isNotEmpty())
        val file = context.getDatabasePath("old.db").also { it.parentFile?.mkdirs() }
        for (f in files) {
            old(schema(f), file)
            val db = Room.databaseBuilder(context, Db::class.java, file.path).addMigrations(*Db.MIGRATIONS).allowMainThreadQueries().build()
            try {
                val d = db.dao()
                assertEquals("version ${f.name}: the chat", listOf("kept"), d.chats().map { it.id })
                assertNotNull("version ${f.name}: the message", d.message("kept"))
                assertNotNull("version ${f.name}: the contact", d.contact("kept"))
            } catch (x: IllegalStateException) {
                fail("version ${f.nameWithoutExtension} cannot be opened by this code: ${x.message}")
            } finally {
                db.close()
            }
        }
    }

    /** The newest file is the one the code describes: a version that forgot to keep its file would leave the next one without a test. */
    @Test fun theNewestSchemaIsStored() = runBlocking {
        val file = context.getDatabasePath("new.db").also { it.parentFile?.mkdirs(); it.delete() }
        val db = Room.databaseBuilder(context, Db::class.java, file.path).allowMainThreadQueries().build()
        try {
            val version = db.openHelper.writableDatabase.version
            val hash = db.openHelper.writableDatabase.query("SELECT identity_hash FROM room_master_table").use { it.moveToFirst(); it.getString(0) }
            val stored = File(dir, "$version.json")
            assertTrue("schemas/app.relay.core.Db/$version.json is missing", stored.exists())
            assertEquals("the stored schema of version $version differs from the code", schema(stored).str("identityHash"), hash)
        } finally {
            db.close()
        }
    }

    /** A damaged file at the start is trouble of this phone, never a network fault, and never "full". */
    @Test fun aDamagedDatabaseIsTroubleOfThePhone() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("broken").toFile()
        File(root, "db").writeBytes(ByteArray(8192) { (it * 31).toByte() })
        val p = Phone("Broken phone", root, start = false)
        try {
            val x = runCatching { p.e.start() }.exceptionOrNull()
            assertNotNull("a damaged file must not open", x)
            assertEquals(Trouble.PHONE, Trouble.of(x!!))
        } finally {
            runCatching { p.e.stop() }
            root.deleteRecursively()
        }
    }

    @Test fun kindsOfTrouble() {
        assertEquals(Trouble.FULL, Trouble.of(java.io.IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(Trouble.FULL, Trouble.of(android.database.sqlite.SQLiteFullException("database or disk is full")))
        assertEquals(Trouble.FULL, Trouble.of(java.io.IOException(java.io.IOException("No space left on device"))))
        assertEquals(Trouble.UNREADABLE, Trouble.of(java.io.FileNotFoundException("/x: open failed: ENOENT")))
        assertEquals(Trouble.NETWORK, Trouble.of(java.net.UnknownHostException("service")))
        assertEquals(Trouble.NETWORK, Trouble.of(java.net.SocketTimeoutException()))
        assertEquals(Trouble.PHONE, Trouble.of(android.database.sqlite.SQLiteDatabaseCorruptException("file is not a database")))
        assertEquals(null, Trouble.of(Refused(413, "too_large")))
        assertEquals(null, Trouble.of(IllegalArgumentException("wrong_key")))
    }
}

package app.relay.core

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files as JFiles

/** A phone with the first database gets the second without losing a thing. The first one is built from its exported schema. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @Test fun theFirstDatabaseBecomesTheSecond() = runBlocking {
        val file = File(JFiles.createTempDirectory("old").toFile(), "db")
        val schema = Json.parseToJsonElement(File("schemas/app.relay.core.Db/1.json").readText(Charsets.UTF_8)).jsonObject["database"]!!.jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (t in schema["entities"]!!.jsonArray.map { it.jsonObject }) {
                val name = t["tableName"]!!.jsonPrimitive.content
                fun run(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", name))
                run(t["createSql"]!!.jsonPrimitive.content)
                t["indices"]?.jsonArray?.forEach { run(it.jsonObject["createSql"]!!.jsonPrimitive.content) }
                t["contentSyncTriggers"]?.jsonArray?.forEach { run(it.jsonPrimitive.content) }
            }
            schema["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.execSQL("INSERT INTO Chat(id,kind,title,about,pinned,mutedUntil,archived,locked,markedUnread,unread,mentions,lastAt,draft,timer,`until`,rev,`left`,folder,dye,hue) VALUES('chat-1',1,'Club','',0,0,0,0,0,0,0,1,'',0,0,0,0,7,-1,-1)")
            db.execSQL("INSERT INTO Folder(id,name,position) VALUES(7,'Work',0)")
            db.execSQL("INSERT INTO Message(guid,chat,sender,mine,at,kind,body,extra,reply,state,read,edited,deleted,starred,forwarded,timer,expiresAt,pinned) VALUES('m-1','chat-1','x',0,1,0,'still here','','',2,1,0,0,0,0,0,0,0)")
            db.execSQL("INSERT INTO Reminder(text,at,chat,message,done) VALUES('call back',5,'chat-1','m-1',0)")
            db.version = 1
        }
        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), Db::class.java, file.path).allowMainThreadQueries().build()
        val dao = db.dao()
        val chat = dao.chat("chat-1")!!
        assertEquals("", chat.tone); assertEquals("", chat.creator); assertEquals(0, chat.everyone)
        assertEquals("the folder is kept", listOf(7L), dao.foldersOf("chat-1"))
        assertEquals("still here", dao.message("m-1")!!.body)
        assertEquals(0L, dao.message("m-1")!!.away)
        assertEquals(Missed.NO, dao.remindersOf("m-1").single().missed)
        assertEquals("search still works", 1, dao.search("\"still*\"", null, null).size)
        db.close()
    }

    /** An update may skip any number of versions: from each database there ever was, the chats, people, calls and plans are still there. */
    @Test fun everyOlderDatabaseBecomesTheOneOfToday() {
        // The description of a new version is made by the build; it is handed out with the evidence, so that it can be put into the project.
        File("schemas/app.relay.core.Db").listFiles()!!.maxBy { it.nameWithoutExtension.toInt() }.let { it.copyTo(File("build/measurements/schema-${it.name}"), overwrite = true) }
        val all = File("schemas/app.relay.core.Db").listFiles()!!.map { it.nameWithoutExtension.toInt() }.sorted()
        for (from in all.dropLast(1)) {
            val file = File(JFiles.createTempDirectory("old$from").toFile(), "db")
            val schema = Json.parseToJsonElement(File("schemas/app.relay.core.Db/$from.json").readText(Charsets.UTF_8)).jsonObject["database"]!!.jsonObject
            val tables = schema["entities"]!!.jsonArray.map { it.jsonObject }.associateBy { it["tableName"]!!.jsonPrimitive.content }
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                for ((name, t) in tables) {
                    fun run(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", name))
                    run(t["createSql"]!!.jsonPrimitive.content)
                    t["indices"]?.jsonArray?.forEach { run(it.jsonObject["createSql"]!!.jsonPrimitive.content) }
                    t["contentSyncTriggers"]?.jsonArray?.forEach { run(it.jsonPrimitive.content) }
                }
                schema["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
                /** One row; what is not said is nothing, in whatever columns this version had. */
                fun row(table: String, vararg said: Pair<String, Any>) {
                    val v = ContentValues()
                    for (f in tables[table]!!["fields"]!!.jsonArray.map { it.jsonObject }) {
                        if (f["notNull"]?.jsonPrimitive?.content != "true") continue
                        val column = f["columnName"]!!.jsonPrimitive.content
                        if (tables[table]!!["primaryKey"]!!.jsonObject.let { it["autoGenerate"]?.jsonPrimitive?.content == "true" && it["columnNames"]!!.jsonArray.single().jsonPrimitive.content == column }) continue // numbered by itself
                        when (f["affinity"]!!.jsonPrimitive.content) { "TEXT" -> v.put("`$column`", ""); "BLOB" -> v.put("`$column`", ByteArray(0)); else -> v.put("`$column`", 0) }
                    }
                    for ((k, x) in said) if (x is String) v.put("`$k`", x) else v.put("`$k`", (x as Number).toLong())
                    db.insertOrThrow(table, null, v)
                }
                row("Contact", "id" to "p-1", "name" to "Guest", "handle" to "guest_one", "bond" to Bond.FRIEND)
                row("Chat", "id" to "p-1", "kind" to ChatKind.DIRECT, "lastAt" to 9)
                for (n in 1..300) row("Message", "guid" to "m-$n", "chat" to "p-1", "sender" to "p-1", "at" to n, "body" to "word$n and more", "state" to SendState.DELIVERED)
                row("CallRow", "id" to "c-1", "chat" to "p-1", "caller" to "p-1", "startedAt" to 7, "end" to CallEnd.MISSED)
                db.version = from
            }
            val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), Db::class.java, file.path).allowMainThreadQueries().build()
            try {
                val dao = db.dao()
                assertEquals("from $from: the person", "Guest", dao.contact("p-1")!!.name)
                assertEquals("from $from: the chat", 9L, dao.chat("p-1")!!.lastAt)
                assertEquals("from $from: every message", 300, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM Message").use { it.moveToFirst(); it.getInt(0) })
                assertEquals("from $from: a word is found", "m-217", dao.search("\"word217*\"", null, null).single().message.guid)
                assertEquals("from $from: the call", 7L, dao.call("c-1")!!.startedAt)
                assertEquals("today's version", all.last(), db.openHelper.readableDatabase.version)
            } finally { db.close() }
        }
    }
}

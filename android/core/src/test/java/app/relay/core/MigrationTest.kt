package app.relay.core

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
}

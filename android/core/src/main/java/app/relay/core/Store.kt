package app.relay.core

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import net.zetetic.database.sqlcipher.SQLiteConnection
import net.zetetic.database.sqlcipher.SQLiteDatabaseHook
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

/** Opens the encrypted databases. Their keys are random and wrapped by the security chip. */
object Store {
    /** The key cannot be opened any more, for example because the phone's security chip was reset. */
    class Locked(why: Throwable) : Exception(why)

    fun engine(context: Context, secrets: Secrets, deviceName: String): Engine {
        System.loadLibrary("sqlcipher")
        val db = Room.databaseBuilder(context, Db::class.java, DB).addMigrations(*Db.MIGRATIONS).openHelperFactory(keeping(androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory())).build().also { key(context, secrets) }
        return Engine(db, Files(File(context.filesDir, "files")), secrets, deviceName)
    }

    fun vault(context: Context, secrets: Secrets) = Vault(File(context.filesDir, "vault"), secrets, { name, key ->
        System.loadLibrary("sqlcipher")
        Room.databaseBuilder(context, VaultDb::class.java, "$name.db").openHelperFactory(factory(key)).build()
    }, { name -> context.deleteDatabase("$name.db") })

    private fun key(context: Context, secrets: Secrets): ByteArray {
        val f = File(context.noBackupFilesDir, "key")
        if (f.exists()) try { return secrets.open(f.readBytes()) } catch (x: Exception) { throw Locked(x) }
        context.deleteDatabase(DB) // without its key it is only noise
        val key = randomBytes(32)
        val t = File(f.path + ".new")
        t.writeBytes(secrets.seal(key))
        check(t.renameTo(f)) { "cannot save the key" }
        return key
    }

    /**
     * Android's way with a damaged database is to delete it and start empty: all chats would be gone without a word. Here the file
     * stays, the error reaches the app, and the person decides on the page "Your chats could not be opened".
     */
    fun keeping(inner: SupportSQLiteOpenHelper.Factory): SupportSQLiteOpenHelper.Factory = object : SupportSQLiteOpenHelper.Factory {
      override fun create(c: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val cb = c.callback
        return inner.create(SupportSQLiteOpenHelper.Configuration.builder(c.context).name(c.name).noBackupDirectory(c.useNoBackupDirectory).allowDataLossOnRecovery(false)
            .callback(object : SupportSQLiteOpenHelper.Callback(cb.version) {
                override fun onConfigure(db: androidx.sqlite.db.SupportSQLiteDatabase) = cb.onConfigure(db)
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = cb.onCreate(db)
                override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = cb.onUpgrade(db, oldVersion, newVersion)
                override fun onDowngrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = cb.onDowngrade(db, oldVersion, newVersion)
                override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) = cb.onOpen(db)
                override fun onCorruption(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
            }).build())
      }
    }

    /** "x'..'" hands SQLCipher the key itself, so it does not spend time on stretching a password. */
    private fun factory(key: ByteArray): SupportSQLiteOpenHelper.Factory =
        SupportOpenHelperFactory(key.joinToString("", "x'", "'") { "%02x".format(it) }.encodeToByteArray(), object : SQLiteDatabaseHook {
            override fun preKey(c: SQLiteConnection) = Unit
            override fun postKey(c: SQLiteConnection) { c.executeForString("PRAGMA secure_delete=ON", null, null) } // overwrite what is deleted
        }, true)

    /** Removes every trace: used when the person leaves, or cannot open the app any more. */
    fun wipe(context: Context, secrets: Secrets) {
        context.deleteDatabase(DB)
        listOf("vault0.db", "vault1.db").forEach(context::deleteDatabase)
        File(context.noBackupFilesDir, "key").delete()
        context.filesDir.listFiles().orEmpty().forEach { it.deleteRecursively() }
        context.cacheDir.listFiles().orEmpty().forEach { it.deleteRecursively() }
        secrets.wipe()
    }

    private const val DB = "app.db"
}

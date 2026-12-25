package app.relay

import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Engine
import app.relay.core.Settings
import app.relay.ui.backupLine
import app.relay.ui.backupTrouble
import app.relay.work.Backups
import app.relay.work.Backups.Health
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Backups that stop are noticed: in the chat list, in the settings, and once as a notification. */
@RunWith(RobolectricTestRunner::class)
class BackupsTest {
    private val now = 1_800_000_000_000L
    private val running = Settings(backupFolder = "content://folder", backupLast = now - Engine.HOUR)

    /** A folder in memory: names, contents, and whether it can rename. */
    private class Shelf(val renames: Boolean = true) : Backups.Shelf {
        val files = LinkedHashMap<String, java.io.ByteArrayOutputStream>() // id to content
        val names = HashMap<String, String>() // id to name
        private var n = 0
        override fun list() = names.entries.associate { it.value to it.key }
        override fun create(name: String) = "d${n++}".also { names[it] = name; files[it] = java.io.ByteArrayOutputStream() }
        override fun write(id: String) = files[id]
        override fun rename(id: String, name: String) = if (renames) id.also { names[it] = name } else null
        override fun delete(id: String) { names -= id; files -= id }
        fun named() = names.values.sorted()
    }

    private fun day(d: Int) = "backup-2026-12-${"%02d".format(d)}-0300.wagtongue"

    /** Android ends the app half-way: that file never counts among the three kept, and the next run removes it. */
    @Test fun anUnfinishedBackupNeverTakesTheRoomOfAWholeOne() = runBlocking {
        val s = Shelf()
        for (d in 1..3) Backups.keep(s, day(d)) { it.write(byteArrayOf(1, 2, 3)) }
        assertEquals(listOf(day(1), day(2), day(3)), s.named())
        s.create(day(4) + ".part") // what a run that Android ended leaves
        assertEquals("a cut one is not counted", 4, s.names.size)
        Backups.keep(s, day(5)) { it.write(byteArrayOf(4)) }
        assertEquals("the cut one went, the oldest whole one only after a new one was complete", listOf(day(2), day(3), day(5)), s.named())
        val broken = runCatching { Backups.keep(s, day(6)) { it.write(1); throw java.io.IOException("full") } }
        assertTrue(broken.isFailure)
        assertEquals("a failed one leaves nothing and takes nothing", listOf(day(2), day(3), day(5)), s.named())
    }

    @Test fun aFolderThatCannotRenameStillGetsWholeBackups() = runBlocking {
        val s = Shelf(renames = false)
        Backups.keep(s, day(1)) { it.write(byteArrayOf(7)) }
        assertEquals(listOf(day(1)), s.named())
        assertEquals(1, s.files.values.single().size())
    }

    /** "Save one copy elsewhere" that fails half-way leaves no cut file that looks like a backup. */
    @Test fun aCopyThatFailsLeavesNoCutFile() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val f = java.io.File(c.cacheDir, "copy.wagtongue").apply { writeBytes(ByteArray(0)) }
        val x = runCatching { Backups.single(c, android.net.Uri.fromFile(f)) { it.write(ByteArray(10)); throw java.io.IOException("full") } }
        assertTrue(x.isFailure)
        assertTrue("the cut file is gone", !f.exists())
    }

    @Test fun whatCountsAsStopped() {
        assertNull("no key: the other reminder", Backups.health(Settings(), false, now))
        assertEquals("a key, but no file yet: the reminder stays", Health.NONE, Backups.health(Settings(backupNoted = true), true, now))
        assertEquals(Health.NONE, Backups.health(Settings(backupFolder = "content://folder"), true, now))
        assertNull(Backups.health(running, true, now))
        assertNull("one failed night is not yet a problem", Backups.health(running.copy(backupError = "write"), true, now + Engine.DAY))
        assertEquals("four days later", Health.LATE, Backups.health(running, true, now + 4 * Engine.DAY))
        // The phone's clock was years ahead when the last one was written: no reason to say for years that all is well.
        assertEquals(Health.LATE, Backups.health(running, true, now - 400 * Engine.DAY))
        assertEquals(Health.LATE, Backups.health(Settings(attic = true, atticLast = now), true, now - 400 * Engine.DAY))
        assertNull("a clock that was put right by an hour is no matter", Backups.health(running, true, now - Engine.HOUR))
        assertEquals("a folder that refuses", Health.FOLDER, Backups.health(running.copy(backupError = "folder"), true, now))
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertTrue(backupLine(Health.LATE, now, c, now + 4 * Engine.DAY).startsWith("Not running since "))
        assertEquals("Not running", backupLine(Health.NONE, 0, c))
        assertEquals("never since a day that is still to come", "Not running", backupLine(Health.LATE, now, c, now - 400 * Engine.DAY))
    }

    @Test fun oneQuietNotificationUntilABackupWorksAgain() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<BenchApp>()
        val e = app.graph.ready()
        e.account.setRecoveryKey(e.account.newRecoveryKey())
        val last = System.currentTimeMillis() - 4 * Engine.DAY
        e.save { it.copy(backupFolder = "content://folder", backupLast = last, backupError = "write") }
        Backups.warn(app, e)
        val shade = shadowOf(app.getSystemService(NotificationManager::class.java))
        val n = shade.allNotifications.single()
        assertEquals(backupTrouble(Health.LATE, last).first, n.extras.getString(NotificationCompat.EXTRA_TITLE))
        Backups.warn(app, e)
        assertEquals("only once", 1, shade.allNotifications.size)
        e.save { it.copy(backupError = "folder") }
        Backups.warn(app, e)
        assertEquals("not again for the same stop", 1, shade.allNotifications.size)
    }
}

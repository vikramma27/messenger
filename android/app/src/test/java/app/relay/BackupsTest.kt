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

    @Test fun whatCountsAsStopped() {
        assertNull("no key: the other reminder", Backups.health(Settings(), false, now))
        assertEquals("a key, but no file yet: the reminder stays", Health.NONE, Backups.health(Settings(backupNoted = true), true, now))
        assertEquals(Health.NONE, Backups.health(Settings(backupFolder = "content://folder"), true, now))
        assertNull(Backups.health(running, true, now))
        assertNull("one failed night is not yet a problem", Backups.health(running.copy(backupError = "write"), true, now + Engine.DAY))
        assertEquals("four days later", Health.LATE, Backups.health(running, true, now + 4 * Engine.DAY))
        assertEquals("a folder that refuses", Health.FOLDER, Backups.health(running.copy(backupError = "folder"), true, now))
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertTrue(backupLine(Health.LATE, now, c).startsWith("Not running since "))
        assertEquals("Not running", backupLine(Health.NONE, 0, c))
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

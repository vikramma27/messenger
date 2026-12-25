package app.relay

import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.CLOSE
import app.relay.ui.DOTS
import app.relay.ui.decode
import app.relay.ui.thinning
import app.relay.ui.tiny
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** Pictures that claim to be larger than any phone can show, a phone that is full, and chats that cannot be opened. */
@RunWith(RobolectricTestRunner::class)
class DecodeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private var relay: Relay? = null
    private var other: Phone? = null

    @After fun tearDown() { other?.close(); bench.phone.close(); relay?.close() }

    /** A picture in one colour: a few kilobytes, whatever its size. */
    private fun flat(w: Int, h: Int): ByteArray {
        val out = ByteArrayOutputStream(); val d = DataOutputStream(out)
        fun part(name: String, body: ByteArray) { d.writeInt(body.size); val b = name.encodeToByteArray() + body; d.write(b); d.writeInt(CRC32().apply { update(b) }.value.toInt()) }
        d.write(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a))
        part("IHDR", ByteArrayOutputStream().also { DataOutputStream(it).run { writeInt(w); writeInt(h); write(byteArrayOf(1, 0, 0, 0, 0)) } }.toByteArray())
        part("IDAT", ByteArrayOutputStream().also { z -> DeflaterOutputStream(z, Deflater(9)).use { s -> val row = ByteArray(1 + (w + 7) / 8); repeat(h) { s.write(row) } } }.toByteArray())
        part("IEND", ByteArray(0))
        return out.toByteArray()
    }

    @Test fun aTinyFileNeverBecomesAHugePicture() {
        for ((w, h) in listOf(65_000 to 400, 400 to 65_000, 5_200 to 5_200, 30_000 to 1)) {
            val b = flat(w, h)
            assertTrue("$w x $h is ${b.size} bytes", b.size < 60_000)
            for ((what, p, most) in listOf(Triple("a profile picture", decode({ b.inputStream() }, 96), DOTS), Triple("looked at closely", decode({ b.inputStream() }, 4096, CLOSE), CLOSE), Triple("the tiny copy in a message", decode(b), 1_000_000))) {
                assertNotNull("$what $w x $h", p)
                assertTrue("$what $w x $h became ${p!!.width} x ${p.height}", p.width.toLong() * p.height <= most)
                p.recycle()
            }
        }
        val small = decode(flat(640, 480))!!
        assertEquals("an ordinary one stays as it is", 640 to 480, small.width to small.height)
        assertEquals(1, thinning(1000, 1000, 1_000_000)); assertEquals(2, thinning(1001, 1000, 1_000_000))
        assertNull(tiny("no picture".encodeToByteArray())); assertNull(tiny(null)); assertNull(decode({ ByteArray(0).inputStream() }, 96))
    }

    @Test fun theChatsOpenWithSuchPicturesInThem() {
        val r = Relay().also { relay = it }; bench.graph.home = r.door()
        rule.work {
            e.wanted.value = true
            e.account.join(r.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }
            val b = r.join("Contact", "contact_one").also { other = it }
            befriend(bench.phone, b)
            b.e.account.setProfile("Contact", "", b.e.media.prepare(FileKind.IMAGE, "image/png") { it.write(flat(65_000, 400)) })
            b.e.chats.send(bench.phone.id, "A picture", listOf(b.e.media.prepare(FileKind.IMAGE, "image/png", width = 5_200, height = 5_200, thumb = flat(5_200, 5_200)) { it.write(flat(5_200, 5_200)) }))
            until("both came", 40) { e.dao.contact(b.id)?.avatar != null && e.dao.latest(b.id, 5).any { it.files.isNotEmpty() } }
        }
        rule.see("Contact")
        rule.tap("Contact")
        rule.see("A picture")
        rule.shot("chat-huge-picture")
    }

    @Test fun aFullPhoneSaysThatMessagesWait() {
        val r = Relay().also { relay = it }; bench.graph.home = r.door()
        rule.work { e.wanted.value = true; e.account.join(r.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
        e.noRoom.value = true
        rule.see("This phone is full. New messages wait at the service until there is room.")
        rule.shot("chats-phone-full")
        rule.tap("Free up space")
        val i: Intent? = org.robolectric.Shadows.shadowOf(bench).nextStartedActivity ?: org.robolectric.Shadows.shadowOf(rule.activity).nextStartedActivity
        assertEquals(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS, i?.action)
        e.noRoom.value = false
        rule.gone("This phone is full. New messages wait at the service until there is room.")
    }

    /** The chats are damaged and are erased: the vault has nothing to do with it, and is in no backup. */
    @Test fun erasingDamagedChatsLeavesTheVaultAndSaysSo() {
        val vault = File(bench.filesDir, "vault/files0/one").apply { parentFile!!.mkdirs(); writeText("x") }
        val photo = File(bench.filesDir, "files/one").apply { parentFile!!.mkdirs(); writeText("x") }
        val code = File(bench.noBackupFilesDir, "app.code").apply { writeText("x") }; val finger = File(bench.noBackupFilesDir, "vault.finger").apply { writeText("x") }
        bench.getSharedPreferences("voice", 0).edit().putInt("speed", 2).commit()
        rule.runOnUiThread { bench.graph.state.value = Graph.State.Broken(IllegalStateException("damaged")) }
        rule.see("Your chats could not be opened")
        for (way in listOf("Restore from a backup", "Erase and start new")) {
            rule.tap(way)
            rule.see("A vault on this phone stays, behind its PIN.")
            rule.shot("damaged-" + way.substringBefore(' ').lowercase())
            if (way.startsWith("Restore")) rule.tap("Cancel")
        }
        rule.tap("Erase")
        rule.waitUntil(10_000) { (bench.graph as BenchGraph).ended == 1 }
        assertTrue("the vault, and the finger that opens it", vault.exists() && finger.exists())
        assertTrue("all else is gone", !photo.exists() && !code.exists())
        assertEquals(0, bench.getSharedPreferences("voice", 0).getInt("speed", 0))
    }
}

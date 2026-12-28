package app.relay

import android.app.KeyguardManager
import android.graphics.BitmapFactory
import android.hardware.biometrics.BiometricManager
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Accounts
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.join
import app.relay.ui.Page
import app.relay.ui.readQr
import com.google.zxing.RGBLuminanceSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager

/** What no visit can photograph, because Android takes no picture of protected pages: the tag with the code for a new phone, the digits on its back, and the recovery key. */
@RunWith(RobolectricTestRunner::class)
class LinkLooksTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var fresh: Phone
    private val away = CoroutineScope(Dispatchers.IO)

    @Before fun setUp() {
        relay = Relay(); fresh = Phone("New phone")
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(false) // a phone with a lock or a finger asks for it first, and Android's window cannot be answered here
        Shadow.extract<ShadowBiometricManager>(app.getSystemService(BiometricManager::class.java)).setCanAuthenticate(false)
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true) } }
        rule.see("Chats")
    }
    @After fun tearDown() { away.cancel(); fresh.close(); app.phone.close(); relay.close() }

    private fun both(name: String, says: String) { for (t in listOf(Theme.LIGHT, Theme.DARK)) { rule.work { e.save { it.copy(theme = t) } }; rule.see(says); rule.shot("link-$name-${if (t == Theme.LIGHT) "day" else "night"}") } }

    private fun read(picture: String): String {
        val b = BitmapFactory.decodeFile("build/shots/$picture.png"); val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return readQr(RGBLuminanceSource(b.width, b.height, px)) ?: throw AssertionError("the code in $picture cannot be read")
    }

    /** What one has to press is in sight without scrolling. */
    private fun inSight(words: String) {
        val n = rule.see(words).fetchSemanticsNode(); val page = rule.onRoot().fetchSemanticsNode().size
        assertTrue("$words is whole: ${n.boundsInRoot} of ${n.size} on $page", n.boundsInRoot.height >= n.size.height - 1 && n.boundsInRoot.bottom <= page.height)
    }

    private fun looks(name: String) {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Devices) }; rule.tap("Link a device"); rule.see("Code for linking a device")
        both("code-$name", "Show it to nobody"); assertEquals(emptyList<String>(), rule.stumbles())
        // The new phone reads the code, here from the very pictures: by day and by night. The tag turns over, and the same digits stand on both phones.
        var digits = ""
        val texts = listOf("day", "night").map { read("link-code-$name-$it") }; assertEquals("the same code by day and by night", texts[0], texts[1])
        val code = Accounts.LinkCode.parse(texts[0], BuildConfig.SCHEME)!!
        away.launch { runCatching { fresh.e.account.link(code) { digits = it } } }
        rule.see("show the same digits?"); rule.holds("the new phone has its digits") { digits.isNotEmpty() }
        rule.see(digits.chunked(3).joinToString(" ")); both("digits-$name", "They match"); inSight("Stop"); inSight("They match"); assertEquals(emptyList<String>(), rule.stumbles())
        rule.tap("Stop"); rule.see("This phone")
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Backup) }; rule.tap("Turn backups on"); both("key-$name", "I have written it down"); if (name != "large") inSight("I have written it down")
    }
    /** What becomes of the chats is seen before the phones are linked: by the switch, or, where it has no room or lies below the edge, by a question. Both answers do what they say. */
    private fun chats(asks: Boolean, copies: Boolean) {
        var note = ""; rule.work { note = e.chats.send(e.me.value!!.id, "Lamp oil and two wicks") }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Devices) }; rule.tap("Link a device"); rule.see("Code for linking a device"); rule.shot("link-chats-code")
        val code = Accounts.LinkCode.parse(read("link-chats-code"), BuildConfig.SCHEME)!!; var linked = false
        away.launch { runCatching { fresh.e.account.link(code) { }; linked = true } }
        rule.see("show the same digits?")
        if (asks) {
            both("chats-digits", "They match"); inSight("Stop"); inSight("They match")
            assertFalse("no half of a switch", rule.words().contains("Copy my chats")); rule.tap("They match"); rule.see("Copy my chats?")
            for (t in listOf(Theme.LIGHT, Theme.DARK)) { rule.work { e.save { it.copy(theme = t) } }; rule.see("Link without them"); rule.shot("link-chats-asked-${if (t == Theme.LIGHT) "day" else "night"}") }
            assertFalse("nothing is linked before the answer", linked); rule.tap(if (copies) "Copy my chats" else "Link without them")
        } else {
            inSight("Copy my chats"); if (!copies) rule.tap("Copy my chats"); rule.tap("They match")
        }
        rule.holds("the new phone is linked", 60) { linked }
        assertEquals("the chats came along", copies, kotlinx.coroutines.runBlocking { fresh.e.tx { message(note) } } != null)
    }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun asksForTheChatsWhereTheSwitchHasNoRoom() = chats(asks = true, copies = true)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun leavesTheChatsWhereTheSwitchHasNoRoom() = chats(asks = true, copies = false)
    @Test fun copiesTheChats() = chats(asks = false, copies = true)
    @Test fun leavesTheChats() = chats(asks = false, copies = false)
    @Test fun onAUsualPhone() = looks("usual")
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun onTheSmallestPhone() = looks("small")
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 2f) fun withTheLargestLetters() = looks("large")
}

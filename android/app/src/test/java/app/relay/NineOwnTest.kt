package app.relay

import app.relay.ui.readQr
import com.google.zxing.RGBLuminanceSource
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.provider.Settings.Global
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Accounts
import app.relay.core.Attic
import app.relay.core.Bond
import app.relay.core.Contact
import app.relay.core.DeviceInfo
import app.relay.core.DeviceList
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Member
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.core.Receipt
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.ShelfTrouble
import app.relay.core.Straight
import app.relay.core.Straight.Step
import app.relay.core.Theme
import app.relay.core.VaultFolder
import app.relay.core.VaultKind
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.AppTheme
import app.relay.ui.DeviceCard
import app.relay.ui.Ends
import app.relay.ui.Gadget
import app.relay.ui.Gap
import app.relay.ui.Met
import app.relay.ui.Page
import app.relay.ui.Ui
import app.relay.ui.ago
import app.relay.ui.farEnds
import app.relay.ui.gadget
import app.relay.ui.soon
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** One's own things and the settings, each by day, by night and, where it matters, on the smallest phone with the largest letters. */
@RunWith(RobolectricTestRunner::class)
class NineOwnTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val graph get() = bench.graph as BenchGraph
    private val e get() = bench.phone.e
    private val nav get() = rule.activity.nav!!
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private val far = PlayedPlace()
    private var other: Phone? = null

    @Suppress("DEPRECATION")
    @Before fun setUp() {
        relay = Relay(); graph.google.possible = true; graph.home = relay.door()
        val m = bench.getSystemService(android.net.ConnectivityManager::class.java); shadowOf(m).setActiveNetworkInfo(m.getNetworkInfo(android.net.ConnectivityManager.TYPE_WIFI))
    }
    @After fun tearDown() { other?.close(); bench.phone.close(); relay.close(); far.close() }

    private fun begin(friend: Boolean = false) {
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT) } }
        rule.see("Chats"); if (friend) contact()
    }
    private fun contact(): Phone = other ?: rule.work { relay.join("Contact", "contact_one").also { befriend(bench.phone, it) } }.also { other = it }
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    /** Stands in the names of the pictures that show the usual phone with the largest letters. */
    private var large = ""
    private fun night(on: Boolean) = rule.work { e.save { it.copy(theme = if (on) Theme.DARK else Theme.LIGHT) } }
    /** Nothing on the page is without a name, too small, broken or cut. */
    private fun sound(name: String) { assertEquals("on $name", emptyList<String>(), rule.stumbles()); assertEquals("on $name", emptyList<String>(), rule.crooked()) }
    private fun both(name: String, vararg says: String) {
        for (dark in listOf(false, true)) { night(dark); says.forEach { rule.see(it) }; rule.shot("nine-$name$large-${if (dark) "dark" else "light"}") }
        sound(name); night(false)
    }
    private fun small(name: String, vararg says: String) { night(true); says.forEach { rule.see(it) }; rule.shot("nine-$name-small"); sound(name); night(false) }
    /** What one has to press is on the screen without scrolling, and all of it. */
    private fun inSight(words: String, or: String = words) {
        val n = rule.onAllNodes(hasText(words, substring = true) or hasContentDescription(words) or hasText(or, substring = true)).onLast().fetchSemanticsNode(); val page = rule.onAllNodes(isRoot()).onLast().fetchSemanticsNode().size // a sheet has a window of its own
        assertTrue("$words: ${n.boundsInRoot} of ${n.size} on $page", n.boundsInRoot.height >= n.size.height - 1 && n.boundsInRoot.bottom <= page.height)
    }
    /** What the app says for a moment at the foot has gone: it would lie over the page in the picture. */
    private fun quiet() { rule.mainClock.advanceTimeBy(12_000); rule.waitForIdle() }
    private fun to(words: String) = rule.onAllNodes(hasText(words, substring = true)).onLast().performScrollTo()
    private fun picture(back: Int, front: Int, w: Int = 400, h: Int = 400) = java.io.ByteArrayOutputStream().also { o ->
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas(b).apply { drawColor(back); drawCircle(w * 0.62f, h * 0.6f, w * 0.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = front }) }; b.compress(Bitmap.CompressFormat.JPEG, 88, o)
    }.toByteArray()

    // ---- B14

    private fun connection(name: String, tiny: Boolean) {
        begin(friend = true); go(Page.Settings("delivery")); rule.see("Connected")
        if (tiny) { small("connection-on"); inSight("Test the connection") } else { both("connection-on", "This phone is connected to the service."); rule.tap("Test the connection"); rule.see(" ms"); rule.shot("nine-connection-tested") }
        relay.down(); rule.work { e.wanted.value = false; until("off") { e.online.value == Online.OFF } } // the service itself is gone, or they would leave another way
        rule.work { repeat(2) { e.chats.send(other!!.id, "Lamp oil $it") } }; rule.see("Not connected"); rule.gone("Test relay answered")
        if (tiny) small("connection-off") else both("connection-off", "2 messages wait at this end.")
        rule.runOnUiThread { e.online.value = Online.CONNECTING }; rule.see("Connecting"); rule.shot("nine-connection-$name-looks")
        go(Page.Settings("about")); if (tiny) { small("about", "The service sees"); to("It cannot read"); rule.shot("nine-about-small-end") } else both("about", "The service sees", "It cannot read")
    }
    @Test fun theConnection() = connection("usual", false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun theConnectionSmall() = connection("small", true)

    // ---- B7

    private fun place(tiny: Boolean) {
        graph.google.possible = false; begin(); go(Page.Backup); rule.tap("Use another cloud"); rule.see("an empty place in a cloud"); if (tiny) small("place-list", "InfiniCLOUD") else both("place-list", "InfiniCLOUD"); inSight("Koofr"); if (large.isNotEmpty()) return
        rule.tap("Koofr"); rule.see("an empty place in Koofr"); if (tiny) small("place-koofr") else both("place-koofr", "Make a new password for apps there")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); rule.tap("Another cloud")
        rule.write("Address", "${far.base()}/my%20files"); rule.write("User name", "local_user")
        rule.keyboard(if (tiny) 240 else 300); rule.write("Password", "not this one"); assertTrue("the field stands above the keyboard", rule.whole("Password")); rule.shot("nine-place-typed-${if (tiny) "small" else "light"}"); rule.keyboard(0)
        rule.tap("Test it"); rule.see("The name or the password is not right."); if (tiny) small("place-wrong") else both("place-wrong")
        rule.write("Password", "word for the app"); far.room = 5_000_000
        synchronized(far) { rule.tap("Test it"); inSight("This phone asks at your cloud"); if (tiny) small("place-during") else both("place-during") } // so long the place gives no answer
        rule.see("It works"); if (tiny) { small("place-works"); inSight("Use this cloud") } else both("place-works", "free there")
    }
    @Test fun aPlaceOfOnesOwn() = place(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun aPlaceOfOnesOwnSmall() = place(true)
    @Test @Config(fontScale = 2f) fun aPlaceOfOnesOwnLarge() { large = "-large"; place(false) }

    // ---- B6

    private fun cloud(tiny: Boolean) {
        begin(); rule.work { e.chats.send(me, "Lamp oil"); e.chats.send(me, "", listOf(e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(40_000) { i -> i.toByte() }) })) }
        go(Page.Backup); if (tiny) small("cloud-none") else both("cloud-none", "Connect Google Drive")
        rule.tap("Connect Google Drive"); repeat(2) { "482915".forEach { rule.tap(it.toString()) }; rule.tap("Continue") }
        rule.holds("the copy is there") { e.settings.value.atticLast > 0 && e.attic.now.value == null }; quiet()
        if (tiny) { small("cloud-safe", "All safe"); inSight("Copy now") } else both("cloud-safe", "All safe", "Copy now")
        rule.runOnUiThread { e.attic.now.value = Attic.Now(12, 40, true) }; if (tiny) small("cloud-copying", "of 40") else both("cloud-copying", "of 40"); rule.runOnUiThread { e.attic.now.value = null }
        graph.cloud.trouble = { ShelfTrouble(ShelfTrouble.Why.ASK) }; rule.tap("Copy now"); rule.see("Allow"); quiet(); if (tiny) { small("cloud-trouble"); inSight("Allow") } else both("cloud-trouble", "Allow")
    }
    @Test fun theCopy() = cloud(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun theCopySmall() = cloud(true)

    // ---- B13

    private fun straight(tiny: Boolean) {
        begin(friend = true); val b = other!!; b.e.straight.cables = graph.between; b.e.straight.over = 1_000_000; e.straight.over = 1_000_000; e.media.metered = { true }; b.e.media.metered = { true }
        val bytes = ByteArray(1_500_000) { it.toByte() }
        fun gets(n: String) = rule.work { val g = b.e.chats.send(me, "", listOf(b.e.media.prepare(FileKind.FILE, "application/zip", n) { it.write(bytes) })); until("here") { e.dao.files(g).isNotEmpty() }; g }
        val names = listOf("One.zip", "Two.zip", "Three.zip", "Four.zip"); val all = names.map(::gets)
        val steps = listOf(Straight.Now(Step.WIFI, b.id), Straight.Now(Step.THEIR_HOLD, b.id), Straight.Now(Step.NO_WAY, b.id), Straight.Now(Step.GETS, b.id, 700_000, 1_500_000, 90_000))
        rule.runOnUiThread { nav.talk(b.id) }; rule.see("Message")
        rule.runOnUiThread { e.straight.now.value = all.zip(steps).associate { (g, n) -> e.dao.files(g).single().id to n } }; rule.see("No way to the other phone")
        if (tiny) { small("far"); rule.tap("No way to the other phone"); small("far-sheet", "This phone") } else if (large.isNotEmpty()) both("far", "46 %") else { both("far", "Waits for Wi-Fi", "46 %"); rule.tap("No way to the other phone"); both("far-sheet", "This phone") }
    }
    @Test fun aLargeFileOnItsWay() = straight(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.5f) fun aLargeFileOnItsWaySmall() = straight(true)
    @Test @Config(fontScale = 2f) fun aLargeFileOnItsWayLarge() { large = "-large"; straight(false) }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun whenTheyWereHereLast() {
        begin(friend = true); val b = other!!; rule.work { e.tx { put(contact(b.id)!!.copy(seenAt = e.now() - 60_000)) }; e.live.value = emptyMap() }
        rule.runOnUiThread { nav.talk(b.id) }; rule.see("Message"); rule.see("Last here"); small("head")
    }

    @Test fun theThreeGapsAreToldApart() {
        val f = FileRow(1, "m", FileKind.FILE, "a/b", 200, key = "", state = FileState.READY)
        fun at(s: Step, done: Long = 0) = farEnds(f, Straight.Now(s, "", done, 200))
        for (s in listOf(Step.WIFI, Step.ADDRESS, Step.HELD, Step.FULL, Step.TURN)) assertEquals("$s", Gap.MINE, at(s).gap)
        for (s in listOf(Step.WAITS, Step.THEIR_WIFI, Step.THEIR_ADDRESS, Step.THEIR_HOLD)) assertEquals("$s", Gap.THEIRS, at(s).gap)
        assertEquals(Gap.MIDDLE, at(Step.NO_WAY).gap); assertEquals(Ends(0.5f, back = true), at(Step.GETS, 100)); assertEquals(Ends(0.5f), at(Step.GIVES, 100)); assertEquals(Ends(dashed = true), at(Step.MEETS))
        assertEquals(Ends(knot = true), farEnds(f, null, 3, 3)); assertEquals(Ends(knot = false), at(Step.CHECKS)); assertEquals(Gap.THEIRS, farEnds(f, null, 0, 3).gap); assertEquals(Gap.MINE, farEnds(f, null, 0, 3, net = false).gap)
        assertEquals(Gap.MINE, farEnds(f.copy(state = FileState.REMOTE), null).gap); assertEquals(Gap.THEIRS, farEnds(f.copy(state = FileState.ASKED), null).gap)
    }

    // ---- B1, B2

    private fun details(tiny: Boolean) {
        begin(friend = true); val b = other!!
        val m = rule.work { val g = e.chats.send(b.id, "The wind is right at five. Bring the long line, and something warm for afterwards."); until("arrived") { e.dao.message(g)!!.state == 2 }; g }
        if (large.isEmpty()) { go(Page.MessageInfo(m)); if (tiny) small("details") else both("details", "Sent", "Delivered", "Not yet")
        rule.work { e.tx { message(m)?.let { update(it.copy(timer = 86_400, expiresAt = e.now() + 80_000_000)) } } }; if (tiny) small("details-goes", "Disappears") else both("details-goes", "Disappears") }
        // A group of a hundred people.
        val g = rule.work { e.chats.createGroup("Kites over the lake", listOf(b.id)) }; fun id(i: Int) = "guest-$i-".padEnd(26, 'x')
        rule.work { e.tx { for (i in 1..98) { put(Contact(id(i), "Guest $i", "guest_$i", bond = Bond.FRIEND)); put(Member(g, id(i), false)) } } }
        val w = rule.work { e.chats.send(g, "The wind is right at five.") }; rule.work { e.tx { message(w)?.let { update(it.copy(state = 1)) } } }; go(Page.MessageInfo(w)); if (tiny) small("group-none", "0 of 99") else both("group-none", "0 of 99")
        rule.work { e.tx { for (i in 1..31) put(Receipt(w, id(i), 0, e.now() - i * 60_000L)) } }; if (tiny) small("group", "31 of 99 read it") else { both("group", "31 of 99 read it"); if (large.isEmpty()) rule.see("Whoever has switched off read receipts") }
    }
    @Test fun whatHappenedToAMessage() = details(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun whatHappenedToAMessageSmall() = details(true)
    @Test @Config(fontScale = 2f) fun whatHappenedToAMessageLarge() { large = "-large"; details(false) }

    // ---- B3

    /** Sent so long ago. The service gives it its time when it arrives there, so that is waited for. */
    private suspend fun aged(g: String, ms: Long) { until("it has gone") { e.dao.message(g)!!.state != 0 }; e.tx { message(g)?.let { update(it.copy(at = e.now() - ms)) } } }

    private fun months(tiny: Boolean) {
        begin(); val month = 31 * Engine.DAY
        rule.work {
            listOf(Color.WHITE to Color.LTGRAY, Color.BLACK to Color.DKGRAY, 0xFF2E6F95.toInt() to Color.WHITE, 0xFFB85C38.toInt() to Color.BLACK, 0xFFE8E2D0.toInt() to 0xFF5B7F5B.toInt(), Color.WHITE to Color.RED, 0xFF101418.toInt() to Color.YELLOW, 0xFFF3D3BD.toInt() to Color.BLUE).forEachIndexed { i, (x, y) ->
                val g = e.chats.send(me, "", listOf(e.media.prepare(FileKind.IMAGE, "image/jpeg", "p$i.jpg", width = 400, height = 400) { it.write(picture(x, y)) })); aged(g, listOf(0, 1, 1, 2, 2, 3, 3, 4)[i] * month)
            }
            repeat(4) { i -> val g = e.chats.send(me, "", listOf(e.media.prepare(FileKind.FILE, "application/pdf", "Paper ${i + 1}.pdf") { it.write(ByteArray(30_000)) })); aged(g, listOf(0, 0, 1, 14)[i] * month) }
        }
        go(Page.Gallery(me)); rule.waitForIdle(); Thread.sleep(500); if (tiny) small("gallery") else both("gallery"); rule.tap("Documents"); if (tiny) { small("gallery-documents", "Paper 1.pdf"); night(true); rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("Paper 4.pdf")); rule.shot("nine-gallery-documents-small-end"); sound("the older papers") } else both("gallery-documents", "Paper 4.pdf")
    }
    @Test fun theMonthsOfAGallery() = months(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun theMonthsOfAGallerySmall() = months(true)

    // ---- B4

    private fun safety(tiny: Boolean) {
        begin(friend = true); val b = other!!; rule.work { e.chats.send(b.id, "Lamp oil"); until("arrived") { b.text(me).isNotEmpty() } }
        rule.work { e.tx { put(contact(b.id)!!.copy(verified = false, changedAt = 0)) } }
        val yes = "I compared the digits: they match"
        go(Page.Safety(b.id)); rule.see(yes); if (tiny) { small("safety-open"); inSight(yes); inSight("Scan their code") } else both("safety-open")
        rule.tap(yes); rule.see("Checked"); if (tiny) small("safety-sure") else both("safety-sure")
        rule.work { e.tx { put(contact(b.id)!!.copy(verified = false, changedAt = e.now())) } }; rule.see("has changed"); if (tiny) { small("safety-changed"); inSight(yes); inSight("Scan their code") } else both("safety-changed")
    }
    @Test fun theCodeOfTwo() = safety(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun theCodeOfTwoSmall() = safety(true)

    // ---- B5

    private fun waiting(tiny: Boolean) {
        begin(friend = true); val b = other!!.id
        rule.work { e.chats.schedule(b, e.now() + 40 * 60_000, "Lamp oil and two wicks"); e.chats.schedule(b, e.now() + 26 * 3_600_000, "Happy birthday! We come at five."); e.chats.schedule(me, e.now() + 9 * Engine.DAY, "Take the tent out of the cellar") }
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        go(Page.Waiting(null)); rule.see("Now"); if (tiny) rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("in 40 minutes", substring = true)); rule.see("Lamp oil and two wicks"); if (tiny) { small("waiting", "in 40 minutes"); to("Change time"); rule.shot("nine-waiting-buttons-small"); sound("the buttons") } else both("waiting", "Now", "in 40 minutes")
    }
    @Test fun whatWaitsForItsTime() = waiting(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun whatWaitsForItsTimeSmall() = waiting(true)
    @Test fun howSoon() { assertEquals("in 40 minutes", soon(40 * 60_000L).trim()); assertEquals("5 weeks", ago(38)); assertEquals("4 months", ago(130)) }

    // ---- B8, B9

    private fun devices(tiny: Boolean) {
        begin(); go(Page.Devices); rule.see("Room for 4 more"); if (tiny) { small("devices"); inSight("Link a device") } else both("devices", "This phone")
        val today = System.currentTimeMillis() / 86_400_000; val list = DeviceList(listOf(DeviceInfo(1, "Pixel 9", 0, today), DeviceInfo(2, "Galaxy Tab S9", 0, today - 2), DeviceInfo(3, "Moto G", 0, today - 36), DeviceInfo(4, "Linux laptop", 0, today)), 1)
        for (dark in listOf(false, true)) {
            rule.runOnUiThread { rule.activity.setContent { AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, true) { Column(Modifier.fillMaxSize().background(Ui.c.bg).verticalScroll(rememberScrollState()).padding(vertical = 24.dp)) { DeviceCard(list, null, mapOf(2 to Accounts.Copying(120, 900)), { }) { } } } } }
            rule.see("Not seen for 5 weeks"); rule.see("120 of 900"); rule.see("Room for one more"); rule.shot("nine-devices-four-${if (tiny) "small" else "usual"}-${if (dark) "dark" else "light"}"); if (tiny) { to("Not seen for 5 weeks"); rule.shot("nine-devices-old-small") }
        }
        sound("devices")
    }
    @Test fun theDevices() = devices(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun theDevicesSmall() = devices(true)
    /** By night: the code, the same digits on both phones, and the knot of the two threads after it. */
    private fun linking(name: String) {
        shadowOf(bench.getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(false); Shadow.extract<ShadowBiometricManager>(bench.getSystemService(android.hardware.biometrics.BiometricManager::class.java)).setCanAuthenticate(false)
        begin(); night(true); go(Page.Devices); rule.tap("Link a device"); rule.see("Code for linking a device"); rule.shot("nine-linking-code-$name")
        val b = BitmapFactory.decodeFile("build/shots/nine-linking-code-$name.png"); val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val code = Accounts.LinkCode.parse(readQr(RGBLuminanceSource(b.width, b.height, px))!!, BuildConfig.SCHEME)!!; var digits = ""; val fresh = Phone("New phone").also { other = it }
        kotlin.concurrent.thread(isDaemon = true) { runCatching { kotlinx.coroutines.runBlocking { fresh.e.account.link(code) { digits = it } } } }
        rule.see("show the same digits?"); rule.holds("the new phone has its digits") { digits.isNotEmpty() }; rule.see(digits.chunked(3).joinToString(" ")); rule.shot("nine-linking-digits-$name"); inSight("They match"); inSight("Stop"); inSight("tap “Stop”", "Tap “Stop”"); sound("linking")
        fun key(words: String) = rule.onAllNodes(hasText(words)).onLast().fetchSemanticsNode().boundsInRoot
        assertEquals("both keys are equally high", key("Stop").height, key("They match").height, 1f); assertEquals("and stand on one line", key("Stop").top, key("They match").top, 1f)
        rule.tap("Stop"); rule.see("This phone"); quiet(); moving()
        rule.runOnUiThread { nav.met = Met(me, "check", "Local User", "Galaxy Tab S9") }; for (i in 1..3) { pass(if (i == 2) 400 else 300); look("linked-$name-$i") }
    }
    @Test fun aSecondPhoneByNight() = linking("dark")
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun aSecondPhoneByNightSmall() = linking("small")
    @Test fun whatADeviceIs() = assertEquals(listOf(Gadget.PHONE, Gadget.TABLET, Gadget.TABLET, Gadget.COMPUTER, Gadget.PHONE, Gadget.OTHER), listOf("Pixel 9", "Galaxy Tab S9", "iPad", "Linux laptop", "SM-S921B", "Desk by the window").map(::gadget))

    // ---- B10

    private fun key(name: String) { graph.google.possible = false; begin(); go(Page.Backup); rule.tap("Use a folder"); rule.see("I have written it down"); if (name == "usual") both("key") else small("key-$name"); inSight("I have written it down"); assertTrue("each group by itself", (1..5).all { "Group $it: " in rule.words() }) }
    @Test fun theKey() = key("usual")
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun theKeySmall() = key("large")
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun theKeyOnASmallPhone() = key("usual-letters")

    // ---- B11

    private fun vault(tiny: Boolean) {
        begin(); rule.work {
            bench.graph.vault.create("481516"); val s = bench.graph.vault.space!!
            val taxes = s.dao.add(VaultFolder(name = "Taxes")); val letters = s.dao.add(VaultFolder(name = "Letters from home")); s.dao.add(VaultFolder(name = "Empty one"))
            for (i in 1..3) bench.graph.vault.addFile(VaultKind.DOCUMENT, "Form $i.pdf", "application/pdf", taxes) { it.write(ByteArray(2_000)) }
            bench.graph.vault.addFile(VaultKind.DOCUMENT, "Letter.pdf", "application/pdf", letters) { it.write(ByteArray(2_000)) }
            for (c in listOf(0xFF2E6F95.toInt(), 0xFFB85C38.toInt(), 0xFFE8E2D0.toInt(), 0xFF5B7F5B.toInt(), 0xFF101418.toInt())) { val p = picture(c, Color.WHITE); bench.graph.vault.addFile(VaultKind.PHOTO, "p.jpg", "image/jpeg", 0, 400, 400, 0, p) { it.write(p) } }
        }
        rule.runOnUiThread { nav.go(Page.Vault) }; rule.see("Taxes"); rule.see("3 things"); if (tiny) small("vault") else both("vault", "Empty", "1 thing"); rule.tap("Taxes"); rule.see("Form 2.pdf")
    }
    @Test fun thePocketsOfTheVault() = vault(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun thePocketsOfTheVaultSmall() = vault(true)

    // ---- B12

    private fun room(tiny: Boolean) {
        begin(friend = true); val b = other!!.id
        rule.work {
            repeat(12) { i ->
                val g = e.chats.send(if (i % 3 == 0) me else b, "", listOf(e.media.prepare(FileKind.VIDEO, "video/mp4", "Film ${i + 1}.mp4") { it.write(ByteArray(60_000 + i * i * 9_000) { x -> (x * (i + 3)).toByte() }) }))
                until("gone") { e.dao.message(g)!!.state != 0 }; e.tx { message(g)?.let { update(it.copy(at = e.now() - 60 * Engine.DAY)) } }; e.files.file(e.dao.files(g).single().path!!).setLastModified(System.currentTimeMillis() - 60 * Engine.DAY)
            }
            e.attic.begin(graph.cloud, "482915"); e.attic.save(graph.cloud); e.chats.send(b, "", listOf(e.media.prepare(FileKind.FILE, "application/pdf", "Only here.pdf") { it.write(ByteArray(2_600_000) { x -> (x * 7).toByte() }) }))
        }
        org.robolectric.shadows.ShadowStatFs.registerStats(bench.filesDir.path, 4_000_000, 900_000, 900_000)
        go(Page.Settings("storage")); rule.see("Large files"); if (!tiny) both("storage"); rule.tap("Free up now"); rule.see("Take 12 files off")
        if (tiny) small("room-all") else both("room-all", "Stays ", "Goes ", "Free "); inSight("Take 12 files off")
        fun off(i: Int) { rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("Film $i.mp4")); rule.tap("Film $i.mp4") }
        off(12); if (tiny) rule.shot("nine-room-list-small"); off(11); rule.see("Take 10 files off"); rule.shot("nine-room-some$large-${if (tiny) "small" else "light"}")
        if (!tiny && large.isEmpty()) { for (i in 10 downTo 1) off(i); rule.see("Nothing goes"); rule.shot("nine-room-none-light"); night(true); rule.see("Nothing goes"); rule.shot("nine-room-none-dark") }
    }
    @Test fun whatCouldGoNow() = room(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun whatCouldGoNowSmall() = room(true)
    @Test @Config(fontScale = 2f) fun whatCouldGoNowLarge() { large = "-large"; room(false) }

    // ---- B15

    private fun you(tiny: Boolean) {
        begin(friend = true); go(Page.You); to("Lists"); rule.see("None yet"); if (tiny) small("you-empty", "None set") else both("you-empty", "None set", "Nothing waiting")
        rule.work {
            val b = other!!.id; val all = (1..12).map { e.chats.send(me, "Star $it") }; e.chats.star(all.map { e.dao.message(it)!! }, true); repeat(3) { e.chats.schedule(b, e.now() + (it + 1) * Engine.DAY, "Later $it") }
            e.tx { put(Reminder(text = "Call the bank", at = System.currentTimeMillis() + 3_600_000)) }; repeat(2) { e.chats.createList(me, "List $it") }
        }
        rule.see("12 stars"); rule.see("3 waiting"); if (tiny) small("you", "2 lists") else both("you", "2 lists", "Next: ")
    }
    @Test fun whatIsKept() = you(false)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun whatIsKeptSmall() = you(true)

    // ---- B16

    @Test fun theThreeReels() { begin(); go(Page.Settings("recording")); both("reels", "Every call", "Only chosen people") }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun theThreeReelsSmall() { begin(); go(Page.Settings("recording")); small("reels", "Every call"); night(true); to("Only chosen people"); rule.shot("nine-reels-small-end") }

    // ---- what moves, and that it comes to rest

    private fun moving() {
        Global.putFloat(bench.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle(); rule.mainClock.autoAdvance = false; pass(1_500)
    }
    private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun look(name: String): Bitmap { captureScreenRoboImage("build/shots/nine-moves-$name.png"); return BitmapFactory.decodeFile("build/shots/nine-moves-$name.png") }
    /** The four seconds begin when the page has read what it shows: that takes real time, which the clock of the test does not know. */
    private fun rests(name: String) { var was = ""; var same = 0; waits("$name stands") { val w = rule.words(); same = if (w.isNotBlank() && w == was) same + 1 else 0; was = w; same >= 8 }; pass(4_100); val a = look("$name-rest"); pass(4_000); assertTrue("$name rests", a.sameAs(look("$name-rest-later"))) }
    private fun waits(what: String, ok: () -> Boolean) { for (i in 0..400) { if (ok()) return; Thread.sleep(40); pass(16) }; throw AssertionError("not so: $what. There is: ${rule.words()}") }

    @Test fun everythingRestsThatNobodyTouches() {
        begin(friend = true); val b = other!!
        val m = rule.work { val g = e.chats.send(b.id, "Lamp oil"); until("arrived") { e.dao.message(g)!!.state == 2 }; g }
        moving()
        go(Page.Settings("delivery")); rests("connection")
        rule.onAllNodes(hasText("Test the connection", substring = true)).onLast().performClick(); for (i in 1..4) { pass(120); look("connection-$i") }; waits("an answer") { " ms" in rule.words() }; rests("connection-tested")
        go(Page.MessageInfo(m)); waits("the message") { "Delivered" in rule.words() }; rests("details"); go(Page.Safety(b.id)); waits("the code") { "Scan their code" in rule.words() }; rests("safety"); go(Page.You); rests("you"); go(Page.Backup); rests("backup"); go(Page.Devices); waits("the devices") { "This phone" in rule.words() }; rests("devices")
        // Two devices are linked: their threads are tied into one knot, over this page.
        rule.runOnUiThread { nav.met = Met(me, "check", "Local User", "Galaxy Tab S9") }; for (t in listOf(300, 400, 300)) { pass(t.toLong()); look("linked-$t-${rule.mainClock.currentTime % 100_000}") }
        // One that waited goes out while one looks.
        rule.work { e.chats.schedule(b.id, e.now() + 40 * 60_000, "Two wicks"); e.chats.schedule(b.id, e.now() + 3 * Engine.DAY, "And a match") }
        go(Page.Waiting(null)); waits("both") { "Two wicks" in rule.words() }; pass(1_500)
        rule.work { e.chats.sendLaterNow(e.dao.laterFlow(null).first().first { it.later.body == "Two wicks" }.later.guid) }; for (i in 1..12) { pass(100); look("waiting-goes-${"%02d".format(i)}") }
        waits("it has left") { "Two wicks" !in rule.words() }; assertTrue("And a match" in rule.words())
        // The same where the end of the thread is in sight already: it goes up together with the others.
        rule.runOnUiThread { nav.home() }; pass(1_000); org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        rule.work { e.chats.schedule(b.id, e.now() + 40 * 60_000, "Three wicks") }; go(Page.Waiting(null)); waits("both again") { "Three wicks" in rule.words() }; pass(1_500)
        rule.work { e.chats.sendLaterNow(e.dao.laterFlow(null).first().first { it.later.body == "Three wicks" }.later.guid) }; for (i in 1..12) { pass(100); look("waiting-near-${"%02d".format(i)}") }
    }
}

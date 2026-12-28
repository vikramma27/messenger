package app.relay

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings.Global
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.ListItem
import app.relay.core.Phone
import app.relay.core.Recording
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.SendState
import app.relay.core.Shared
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.newId
import app.relay.core.until
import app.relay.record.Meta
import app.relay.record.Mp4
import app.relay.record.Reel
import app.relay.record.ReelWriter
import app.relay.record.Track
import app.relay.record.Who
import app.relay.record.fileName
import app.relay.record.hex
import app.relay.record.of
import app.relay.ui.AppTheme
import app.relay.ui.Atlas
import app.relay.ui.Page
import app.relay.ui.WhereTo
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.util.Base64
import kotlin.math.sin
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val SMALL = "w320dp-h568dp-xhdpi"
private const val USUAL = "w360dp-h740dp-xhdpi"

/**
 * Pictures and files, each place with the picture of its own that comes from what happens there: what goes out hangs from the cloth, what is chosen on a thread,
 * albums are piles, colours are spools. Every one by day and at night, on the smallest phone, and with the largest letters. Pictures in build/shots/nine-*.
 */
@RunWith(RobolectricTestRunner::class)
class NineMediaTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var contact: Phone
    private lateinit var guest: Phone
    private lateinit var host: Phone
    private lateinit var shelf: PhoneShelf

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT) } }
        contact = rule.work { relay.join("Contact", "contact_one") }; guest = rule.work { relay.join("Guest", "guest_one") }; host = rule.work { relay.join("Host", "host_one") }
        rule.work { befriend(app.phone, contact); befriend(app.phone, guest); befriend(app.phone, host) }
        rule.see("Chats")
        shelf = Robolectric.buildContentProvider(PhoneShelf::class.java).create("media").get(); shelf.dir = File(app.cacheDir, "shelf").apply { mkdirs() }
        for (i in 0 until 12) File(shelf.dir, "${600 + i}.jpg").writeBytes(photo(i))
    }
    @After fun tearDown() { contact.close(); guest.close(); host.close(); app.phone.close(); relay.close() }

    // ---- what the pages show

    /** A made-up photo: sky, sun and hills, each with other colours. [dark]: at night. */
    private fun photo(i: Int, w: Int = 600, h: Int = 450, dark: Boolean = false): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val hue = i * 47f % 360
        fun tone(turn: Float, s: Float, v: Float) = android.graphics.Color.HSVToColor(floatArrayOf((hue + turn) % 360, s, if (dark) v * 0.25f else v))
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), tone(0f, 0.35f, 0.95f), tone(40f, 0.5f, 0.8f), Shader.TileMode.CLAMP) })
        c.drawCircle(w * (0.25f + 0.1f * (i % 6)), h * 0.32f, h * 0.09f, Paint().apply { color = tone(60f, 0.2f, 1f); isAntiAlias = true })
        for (k in 0..1) c.drawPath(android.graphics.Path().apply { val y = h * (0.6f + 0.16f * k); moveTo(0f, y); quadTo(w * (0.3f + 0.4f * k), y - h * 0.2f, w.toFloat(), y + h * 0.04f); lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close() }, Paint().apply { color = tone(100f + 60 * k, 0.55f, 0.55f - 0.22f * k); isAntiAlias = true })
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
    }
    private fun sent(to: String, text: String, vararg pictures: ByteArray, at: Long = 0): String = rule.work {
        val g = e.chats.send(to, text, pictures.map { p -> e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 600, height = 450) { it.write(p) } })
        if (at > 0) { until("it has gone out") { e.dao.message(g)!!.state >= SendState.SENT }; e.tx { message(g)?.let { update(it.copy(at = at)) } } } // on its way it still gets its own time
        g
    }
    private fun heard(who: Phone, text: String): String = rule.work { who.e.chats.send(me, text).also { g -> until("it arrives") { e.dao.message(g) != null } } }

    // ---- looking at them

    private val size: String get() { val c = rule.activity.resources.configuration; return (if (c.screenHeightDp < 600) "-small" else "") + if (c.fontScale > 1.5f) "-large" else "" }
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun theme(t: Int) { rule.work { e.save { it.copy(theme = t) } }; rule.waitForIdle() }
    private fun sound(page: String) { assertEquals("on $page$size", emptyList<String>(), rule.stumbles()); assertEquals("on $page$size", emptyList<String>(), rule.crooked()) }
    /** By day and at night, nothing on it without a name, too small or broken; [whole]: what has to be in sight to its last line. */
    private fun look(page: String, vararg whole: String) {
        for ((t, n) in listOf(Theme.LIGHT to "light", Theme.DARK to "dark")) { theme(t); rule.shot("nine-$page$size-$n") }
        theme(Theme.LIGHT); sound(page); whole.forEach { assertTrue("\"$it\" is not whole on $page$size. There is: ${rule.words()}", rule.whole(it)) }
    }
    private fun box(said: String) = rule.see(said).fetchSemanticsNode().let { n -> assertTrue("\"$said\" is cut on $size: ${n.boundsInRoot} of ${n.size}", n.boundsInRoot.height >= n.size.height - 1 && n.boundsInRoot.width >= n.size.width - 1); n.boundsInRoot }
    private val high get() = rule.activity.window.decorView.height.toFloat()
    private val dp get() = rule.activity.resources.displayMetrics.density
    /** Whatever of these stands above another one leaves so much between them. */
    private fun apart(gap: Int, vararg said: String) { val all = said.associateWith(::box); for ((a, x) in all) for ((b, y) in all) if (x.bottom <= y.top + 8 * dp && a != b && y.top > x.top + 8 * dp) assertTrue("\"$a\" and \"$b\" touch each other on $size: $x, $y", y.top - x.bottom >= gap * dp - 1) }
    /** With movement, as on most phones. Whatever goes on for ever is found by itself: the rule never comes to rest then. */
    private fun moving() { Global.putFloat(app.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f); rule.activityRule.scenario.recreate(); rule.waitForIdle() }

    // ---- A5: what goes out hangs from the cloth, and the faces of those who get it hang on a thread

    private fun tick(name: String) {
        val row = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox) and hasText(name)
        rule.holds("the chats") { rule.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes(false).isNotEmpty() }
        rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(row); rule.onAllNodes(row).onFirst().performClick(); rule.waitForIdle()
    }
    private fun share() {
        shelf.put(1, 603, "Camera")
        rule.arrives(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 1)))
        rule.see("Send to"); rule.see("1 photo"); rule.see("Nobody gets it yet")
        listOf("Contact", "Guest", "Host").forEach(::tick)
    }
    private fun shareLooks() {
        share(); look("share", "Send to 3 chats"); box("This goes: 1 photo")
        if (rule.activity.resources.configuration.fontScale < 1.5f) rule.see("It goes to Contact")
        rule.keyboard(250); theme(Theme.LIGHT); rule.shot("nine-share$size-keyboard-light"); assertTrue("the button is whole over the keyboard", rule.whole("Send to 3 chats")); rule.keyboard(0)
    }
    @Test @Config(qualifiers = USUAL) fun aPhotoGoesToThree() = shareLooks()
    @Test @Config(qualifiers = SMALL) fun aPhotoGoesToThreeSmall() = shareLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun aPhotoGoesToThreeLarge() = shareLooks()
    @Test @Config(qualifiers = "w780dp-h360dp-land-xhdpi") fun aPhotoGoesToThreeLyingDown() { share(); theme(Theme.DARK); rule.shot("nine-share-lying-dark"); theme(Theme.LIGHT); rule.shot("nine-share-lying-light"); sound("share, lying"); box("This goes: 1 photo"); box("It goes to Contact"); assertTrue(rule.whole("Send to 3 chats")) }
    @Test @Config(qualifiers = SMALL) fun aMessageGoesOn() {
        val g = sent(contact.id, "The boat goes at seven, from the north quay"); go(Page.Forward(listOf(g))); rule.see("Forward to"); listOf("Guest", "Host").forEach(::tick)
        look("forward", "Forward to 2 chats"); rule.see("This goes: The boat goes at seven")
    }

    // ---- A1, A2: the gallery of the app

    private fun allow() = shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    private fun pictures() = rule.onAllNodes(hasContentDescription("Photo, ", substring = true))
    private fun gallery() { allow(); rule.runOnUiThread { nav.talk(contact.id) }; rule.see("Message"); rule.tap("Attach"); rule.tap("Gallery"); rule.holds("the pictures") { pictures().fetchSemanticsNodes(false).size > 5 } }
    /** The small pictures are made beside the page, a moment after they came into sight, and that moment is told by the clock of the test. */
    private fun settled() = repeat(12) { rule.mainClock.advanceTimeBy(50); rule.waitForIdle(); Thread.sleep(150) }
    private fun choose(n: Int) = repeat(n) { i -> pictures()[i].performClick(); rule.waitForIdle() }
    private fun chosenLooks() {
        for (i in 1L..120L) shelf.put(i, 600 + (i % 12).toInt(), "Camera")
        gallery(); choose(7); rule.see("7 of 20")
        rule.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasContentDescription("Photo, ", substring = true))).performScrollToIndex(80); settled()
        look("gallery-chosen", "7 of 20", "Next"); box("The chosen ones, in the order they go")
    }
    @Test @Config(qualifiers = USUAL) fun theChosenOnesHangOnAThread() = chosenLooks()
    @Test @Config(qualifiers = SMALL) fun theChosenOnesHangOnAThreadSmall() = chosenLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun theChosenOnesHangOnAThreadLarge() = chosenLooks()

    private val albums = listOf("Camera" to 130, "Screens" to 46, "Harbour" to 6, "Garden in spring" to 12, "Received" to 104, "Recipes and lists" to 3, "Paintings" to 28, "Old house" to 1)
    private fun albumLooks() {
        var id = 1L; albums.forEachIndexed { a, (name, n) -> repeat(n) { shelf.put(id++, 600 + (a * 5 + it) % 12, name) } }
        gallery(); rule.tap("All photos and videos"); rule.see("Old house"); settled(); look("albums", "All photos and videos")
        for ((name, _) in albums) { rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText(name)); assertTrue("$name is read to its end$size", rule.uncut(name)) }
        rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("Camera")); settled(); theme(Theme.LIGHT); rule.shot("nine-albums$size-end-light"); theme(Theme.DARK); rule.shot("nine-albums$size-end-dark"); sound("albums, the end")
    }
    @Test @Config(qualifiers = USUAL) fun albumsAreFoldedPiles() = albumLooks()
    @Test @Config(qualifiers = SMALL) fun albumsAreFoldedPilesSmall() = albumLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun albumsAreFoldedPilesLarge() = albumLooks()

    // ---- A3: photos before they go

    private fun sendLooks() {
        for (i in 1L..12L) shelf.put(i, 600 + (i % 12).toInt(), "Camera")
        gallery(); choose(4); rule.tap("Next"); rule.see("Picture 1 of 4"); rule.write("Words for all of them", "From the weekend at the lake"); rule.holds("it is weighed") { rule.words().contains(" · ") }
        rule.tap("Picture 2 of 4"); look("send")
        // A wide photo reaches from side to side and is no higher than that: what the page decides is the room between the keys above it and the thread below it.
        val room = rule.see("Picture 2 of 4").fetchSemanticsNode().boundsInRoot.top - 14 * rule.activity.resources.displayMetrics.density - rule.see("Cut and turn").fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("a photo has half of the height$size: ${room / high}", room >= high * 0.5f)
        listOf("Words for all", "Take this one out").forEach { assertTrue("\"$it\" is whole", rule.whole(it)) }
        apart(5, "Standard", "Words for all", "Take this one out")
    }
    @Test @Config(qualifiers = USUAL) fun photosHangOnTheirThreadBeforeTheyGo() = sendLooks()
    @Test @Config(qualifiers = SMALL) fun photosHangOnTheirThreadBeforeTheyGoSmall() = sendLooks()
    @Test @Config(qualifiers = SMALL, fontScale = 2f) fun photosHangOnTheirThreadBeforeTheyGoSmallLarge() = sendLooks()

    // ---- A4: where to save

    private fun saving(what: String, name: String) {
        for ((t, n) in listOf(Theme.LIGHT to "light", Theme.DARK to "dark")) {
            rule.runOnUiThread { rule.activity.setContent { AppTheme(t) { WhereTo({}, {}, what) {} } } }; rule.see("Where should it be saved?"); rule.shot("nine-saving-$name$size-$n"); sound("saving")
            assertTrue("both places are whole", rule.whole("In Downloads") && rule.whole("Another place"))
        }
    }
    @Test @Config(qualifiers = USUAL) fun aThreadLeadsFromTheFileToEitherPlace() { saving("Rental agreement.pdf", "one"); saving("12 files", "many") }
    @Test @Config(qualifiers = SMALL) fun aThreadLeadsFromTheFileToEitherPlaceSmall() = saving("Rental agreement for the house by the lake, second draft with all changes marked, final.pdf", "long")
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun aThreadLeadsFromTheFileToEitherPlaceLarge() = saving("Rental agreement for the house by the lake, second draft.pdf", "long")

    // ---- A6: stars and reminders

    private fun starLooks() {
        val day = 86_400_000L; val now = e.now()
        val all = listOf(
            sent(contact.id, "The key lies under the blue pot", at = now - 3_600_000), sent(contact.id, "", photo(3), at = now - 2 * 3_600_000), sent(contact.id, "Water the plants twice a week, please", at = now - day),
            sent(guest.id, "The train leaves at 7:42 from platform 3", at = now - 2 * day), sent(guest.id, "Bring the red folder", at = now - 3 * day), sent(host.id, "Dinner on Friday at eight, with the neighbours from the second floor", at = now - 9 * day),
        )
        rule.work { e.chats.star(e.tx { all.mapNotNull { message(it) } }, true) }
        go(Page.Starred); rule.see("The key lies under"); look("stars"); if (size.isEmpty()) assertTrue("most of the six are in sight at once", rule.onAllNodes(hasContentDescription("Take the star away")).fetchSemanticsNodes(false).size >= 5)
    }
    @Test @Config(qualifiers = USUAL) fun starsAreKnotsOnTheThreadOfTheirChat() = starLooks()
    @Test @Config(qualifiers = SMALL) fun starsAreKnotsOnTheThreadOfTheirChatSmall() = starLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun starsAreKnotsOnTheThreadOfTheirChatLarge() = starLooks()
    private fun reminderLooks() {
        val now = System.currentTimeMillis(); val day = 86_400_000L
        rule.work { e.tx { put(Reminder(text = "Call the Host", at = now + 25 * 60_000 + 20_000)); put(Reminder(text = "Water the plants", at = now + day)); put(Reminder(text = "Bring the blanket back to the lake house", at = now + 4 * day)) } }
        go(Page.Reminders); rule.see("In 25 minutes"); look("reminders", "In 25 minutes", "Call the Host"); val (done, other) = listOf("Done", "Another time").map { rule.onAllNodes(hasText(it) and hasClickAction()).onFirst().fetchSemanticsNode().size.height }; assertEquals("no button breaks its words", done, other); assertEquals("only the next one says how long it is", 1, rule.onAllNodes(hasText("In ", substring = true)).fetchSemanticsNodes(false).size)
    }
    @Test @Config(qualifiers = USUAL) fun theThreadIsWholeUpToTheNextReminder() = reminderLooks()
    @Test @Config(qualifiers = SMALL) fun theThreadIsWholeUpToTheNextReminderSmall() = reminderLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun theThreadIsWholeUpToTheNextReminderLarge() = reminderLooks()

    // ---- A7: one list

    private val things = listOf("Bread", "Fruit and a knife", "Cups", "A blanket", "Cheese", "The small lamp", "Sun hats", "Something to read")
    private fun list(done: Int) = rule.work {
        val l = e.together.create(contact.id, Shared.LIST, "Picnic at the lake"); val row = e.dao.listFlow(l).first()!!
        things.forEachIndexed { i, t -> e.chats.putItem(row, ListItem(newId(), l, t, i < done, i + 1.0, e.now(), me)) }; l
    }
    private fun listLooks() {
        go(Page.OneList(list(3))); rule.see("3 of 8"); look("list", "3 of 8", "Bread"); rule.keyboard(250); theme(Theme.LIGHT); rule.shot("nine-list$size-keyboard-light")
        val seen = things.count { rule.whole(it) }; assertTrue("three things stay in sight over the keyboard, and there are $seen", seen >= 3 || size.endsWith("large")); rule.keyboard(0)
        go(Page.OneList(list(8))); rule.see("8 of 8"); repeat(2) { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performTouchInput { swipeUp() }; rule.waitForIdle() }; look("list-done", "8 of 8", "Everything is done")
    }
    @Test @Config(qualifiers = USUAL) fun aListIsTiedOffWhenAllIsDone() = listLooks()
    @Test @Config(qualifiers = SMALL) fun aListIsTiedOffWhenAllIsDoneSmall() = listLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun aListIsTiedOffWhenAllIsDoneLarge() = listLooks()

    // ---- A8: looking at pictures

    private fun fourDays(): Long {
        val day = 86_400_000L; val now = e.now(); var id = 0L
        for ((i, ago) in listOf(5, 5, 5, 3, 3, 1, 1, 1, 0, 0).withIndex()) { val g = sent(contact.id, "", photo(i, dark = i == 6), at = now - ago * day - (10 - i) * 60_000); if (i == 4) id = rule.work { e.dao.files(g).single().id } }
        return id
    }
    private val strip get() = rule.see("Photos and videos of this chat")
    private fun viewerLooks() {
        go(Page.Viewer(fourDays(), contact.id)); strip; rule.holds("it is the fifth") { strip.fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "5 of 10" }; Thread.sleep(500)
        look("viewer"); assertTrue("the day and the time are read to their end$size", rule.uncut("PM") || rule.uncut("AM")); rule.mainClock.autoAdvance = false
        strip.performTouchInput { down(center); moveBy(Offset(-30f, 0f)); repeat(4) { moveBy(Offset(-24f, 0f)) } }; repeat(20) { rule.mainClock.advanceTimeBy(32); Thread.sleep(15) }
        captured("nine-viewer$size-dragged-bright"); strip.performTouchInput { repeat(4) { moveBy(Offset(-24f, 0f)) } }; repeat(20) { rule.mainClock.advanceTimeBy(32); Thread.sleep(15) }
        captured("nine-viewer$size-dragged-dark"); strip.performTouchInput { up() }; rule.mainClock.autoAdvance = true; rule.waitForIdle(); rule.gone("Today")
    }
    private fun captured(name: String) = com.github.takahirom.roborazzi.captureScreenRoboImage("build/shots/$name.png")
    @Test @Config(qualifiers = USUAL) fun theDayStandsOverItsKnot() = viewerLooks()
    @Test @Config(qualifiers = SMALL) fun theDayStandsOverItsKnotSmall() = viewerLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun theDayStandsOverItsKnotLarge() = viewerLooks()

    // ---- A9, A10: drawing, stickers

    /** A line on the sheet through these points, given as shares of its sides. */
    private fun line(p: List<Offset>) {
        rule.onNode(hasContentDescription("Drawing sheet")).performTouchInput {
            val all = p.map { Offset(width * it.x, height * it.y) }
            down(all[0])
            all.zipWithNext().forEach { (a, b) -> for (k in 1..6) moveTo(a + (b - a) * (k / 6f)) }
            up()
        }
        rule.waitForIdle()
    }
    private fun drawLooks() {
        go(Page.Sketch(contact.id)); rule.see("Draw with a finger"); line(listOf(Offset(0.15f, 0.7f), Offset(0.35f, 0.4f), Offset(0.55f, 0.65f), Offset(0.85f, 0.3f)))
        val spools = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).fetchSemanticsNodes(false).map { it.config[SemanticsProperties.ContentDescription].first() }
        println("DRAW: $spools"); rule.tap(spools[4]); line(listOf(Offset(0.2f, 0.85f), Offset(0.5f, 0.8f), Offset(0.8f, 0.86f))); rule.tap(spools[5]); look("draw", "Send as sticker", "Send as picture"); apart(7, "Send as sticker", "Send as picture")
        rule.tap(spools[0]); theme(Theme.DARK); rule.shot("nine-draw$size-first-dark")
    }
    @Test @Config(qualifiers = USUAL) fun coloursAreSpools() = drawLooks()
    @Test @Config(qualifiers = SMALL) fun coloursAreSpoolsSmall() = drawLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun coloursAreSpoolsLarge() = drawLooks()

    private fun sticker(i: Int): ByteArray {
        val w = if (i == 2) 300 else 240; val h = if (i == 2) 160 else 240; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val p = Paint().apply { isAntiAlias = true; color = listOf(0xFFE0553D, 0xFF17161C, 0xFF3E7CB1, 0xFFF2C14E, 0xFF5B8C5A, 0xFFF4F1EA)[i].toInt() }
        when (i % 3) { 0 -> c.drawCircle(w / 2f, h / 2f, h * 0.46f, p); 1 -> c.drawPath(android.graphics.Path().apply { moveTo(w / 2f, h * 0.94f); cubicTo(-w * 0.35f, h * 0.45f, w * 0.18f, -h * 0.12f, w / 2f, h * 0.28f); cubicTo(w * 0.82f, -h * 0.12f, w * 1.35f, h * 0.45f, w / 2f, h * 0.94f) }, p); else -> c.drawRoundRect(4f, 4f, w - 4f, h - 4f, 50f, 50f, p) }
        p.color = if (i == 1) 0xFFF4F1EA.toInt() else 0xFF17161C.toInt(); for (x in listOf(0.36f, 0.64f)) c.drawCircle(w * x, h * 0.45f, h * 0.05f, p)
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
    private fun stickerLooks() {
        rule.work { for (i in 0 until 6) e.chats.keepSticker(e.media.prepare(FileKind.STICKER, "image/png", width = if (i == 2) 300 else 240, height = if (i == 2) 160 else 240) { it.write(sticker(i)) }) }
        rule.runOnUiThread { nav.talk(contact.id) }; rule.see("Message"); rule.tap("Attach"); rule.tap("Sticker"); rule.holds("the stickers") { rule.onAllNodes(hasContentDescription("Sticker")).fetchSemanticsNodes(false).isNotEmpty() }; Thread.sleep(400); look("stickers", "Draw one") // the first row of them on a small page; more lie below
    }
    @Test @Config(qualifiers = USUAL) fun stickersLieOnLinen() = stickerLooks()
    @Test @Config(qualifiers = SMALL) fun stickersLieOnLinenSmall() = stickerLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun stickersLieOnLinenLarge() = stickerLooks()

    // ---- A11: a place

    /** A square of a made-up map: streets, a park and water. */
    private val tile by lazy {
        val b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(0xFFF2EFE9.toInt()); val p = Paint().apply { isAntiAlias = true }
        p.color = 0xFFC8E0B4.toInt(); c.drawRect(20f, 24f, 104f, 96f, p); p.color = 0xFFAAD3DF.toInt(); c.drawRect(150f, 170f, 256f, 256f, p)
        p.color = 0xFFD9D0C9.toInt(); for (x in 0..2) for (y in 0..1) c.drawRect(130f + x * 38, 28f + y * 40, 156f + x * 38, 56f + y * 40, p)
        p.color = 0xFFFFFFFF.toInt(); p.strokeWidth = 12f; c.drawLine(0f, 128f, 256f, 128f, p); c.drawLine(116f, 0f, 116f, 256f, p); p.strokeWidth = 6f; c.drawLine(0f, 256f, 116f, 128f, p)
        ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
    private fun onAMap(block: () -> Unit) {
        val before = Atlas.home; val web = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { createContext("/") { x -> x.sendResponseHeaders(200, tile.size.toLong()); x.responseBody.use { it.write(tile) } }; start() }
        Atlas.home = "http://127.0.0.1:${web.address.port}"; try { block() } finally { Atlas.home = before; web.stop(0) }
    }
    private fun placeLooks() = onAMap {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        go(Page.PickPlace(contact.id)); rule.see("Send this point")
        rule.onRoot().performTouchInput { val m = Offset(width * 0.4f, height * 0.3f); down(m); repeat(6) { moveBy(Offset(-14f, 9f)) }; up() } // the point is chosen by moving the map
        rule.write("Name it, like", "Boat house, north quay"); Thread.sleep(1_500); rule.waitForIdle(); look("place", "Send this point")
        if (!size.endsWith("large")) { val times = listOf("Share live for 15 minutes", "Share live for 1 hour", "Share live for 8 hours").map(::box); assertTrue("one beside the other: $times", times.zipWithNext().all { (a, b) -> a.right <= b.left + 1 }) }
        rule.keyboard(250); rule.shot("nine-place$size-keyboard-light"); assertTrue("the button is whole over the keyboard", rule.whole("Send this point"))
        if (size.endsWith("large")) { val whose = box("OpenStreetMap contributors"); val field = box("Boat house, north quay"); assertTrue("whose map it is stands above the pin, not on the name: $whose, field $field", whose.bottom < (whose.top + field.top) / 2) }
        rule.keyboard(0); rule.see("Search for a place")
    }
    @Test @Config(qualifiers = USUAL) fun aPointHasItsNameOnATag() = placeLooks()
    @Test @Config(qualifiers = SMALL) fun aPointHasItsNameOnATagSmall() = placeLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun aPointHasItsNameOnATagLarge() = placeLooks()

    // ---- A12: a call with a picture, played

    private fun call(seconds: Int): Recording = rule.work {
        val graph = app.graph as BenchGraph; val key = Reel.newKey(); val id = Reel.newId(); val at = e.now() - 7_200_000
        val m = Meta("call-nine", guest.id, "Guest", startedAt = at, people = listOf(Who("me", "Local User"), Who(guest.id, "Guest")))
        val spot = graph.reels.make(fileName(at)); val w = ReelWriter(spot.disk, key, null, m, id); w.track(Track(Track.SOUND, Mp4.AAC, listOf("EYg="))); w.track(Track(Track.PICTURE, Mp4.AVC, listOf("Z0IAHw==", "aM48gA=="), 720, 1280))
        for (s in 0 until seconds) {
            repeat(47) { w.sound(ByteArray(80)) }; w.look(s * 1000L, true, ByteArray(300)); val mine = sin(s / 5.0) > 0
            repeat(4) { k -> w.loud(mapOf(0 to if (mine) (80 + 20 * sin(s * 1.7 + k)).toInt().toByte() else 4.toByte(), 1 to if (!mine) (80 + 20 * sin(s * 1.3 + k)).toInt().toByte() else 4.toByte())) }
            if (s % 10 == 9) w.piece()
        }
        check(w.end())
        val r = Reel.open(spot.disk, key)!!.let { Recording(id.hex(), m.call, guest.id, "Guest", false, spot.uri, spot.name, Base64.getEncoder().encodeToString(key), at).of(it) }; spot.disk.close()
        e.tx { put(r) }; r
    }
    private fun reelLooks() {
        val r = call(240); val graph = app.graph as BenchGraph; go(Page.Recorded(r.id)); rule.holds("it is open") { graph.tape.listen.now.value?.r?.id == r.id }
        val p = graph.tape.listen.now.value!!.play as ReelPlayback; rule.runOnUiThread { p.long(r.millis); p.to(105_000) }; rule.waitForIdle(); look("reel"); val film = box("The picture of the call")
        // In the lowest line of the film stand the names of the people: neither the thread nor a face lies over it.
        val shot = android.graphics.BitmapFactory.decodeFile("build/shots/nine-reel$size-light.png"); val near = minOf(film.width, film.height) / 22 / 3
        for (x in 1..19) for (y in listOf(near, 3 * near)) { val c = shot.getPixel((film.left + film.width * x / 20).toInt(), (film.bottom - y).toInt()); assertTrue("something lies over the names at $x of 20$size: ${Integer.toHexString(c)}", android.graphics.Color.red(c) < 60) }
        val keys = rule.see("Play").fetchSemanticsNode().boundsInRoot; assertTrue("the keys are in sight without scrolling$size: $keys of $high", keys.bottom <= high - 12 * dp)
        if (!size.endsWith("large")) for (s in listOf("2\u00d7", "Skip silence")) { val b = box(s); assertTrue("\"$s\" is in sight as well$size: $b of $high", b.bottom <= high - 4 * dp) }
    }
    @Test @Config(qualifiers = USUAL) fun theThreadOfACallWithAPicture() = reelLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun theThreadOfACallWithAPictureLarge() = reelLooks()
    @Test @Config(qualifiers = SMALL) fun theThreadIsTheSeamOfThePictureSmall() = reelLooks()

    // ---- A13: the first look of the camera

    /** Without a picture one comes back to the choice. Not [allowed]: with the card that says why, when the page has the least room. */
    private fun cameraLooks(allowed: Boolean = false) {
        if (allowed) shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        go(Page.Camera(contact.id)); var i: Intent? = null; rule.holds("the camera is asked for") { i = shadowOf(rule.activity).nextStartedActivityForResult?.intent ?: i; i != null }
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_CANCELED, null) }; rule.see("Take it with your phone's camera"); assertEquals(!allowed, "not allowing" in rule.words()); look(if (allowed) "camera-ready" else "camera")
        for (name in listOf("Photo", "Video")) {
            val cloth = rule.onNode(hasText(name) and hasClickAction()); if (size == "-small-large") cloth.performScrollTo()
            val whole = cloth.fetchSemanticsNode().boundsInRoot; val word = rule.onNode(hasText(name) and !hasClickAction(), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue("$name is a place for the thumb$size: $whole", whole.height >= 95 * dp && whole.bottom <= high)
            assertTrue("the word $name does not lie on the edge of its cloth$size: $word in $whole", word.top - whole.top >= 7 * dp && whole.bottom - word.bottom >= 7 * dp)
        }
        if (size == "-small-large") rule.shot("nine-camera$size-end-light")
    }
    @Test @Config(qualifiers = USUAL) fun anEyeletForAPhotoAndAThreadForAFilm() = cameraLooks()
    @Test @Config(qualifiers = USUAL) fun anEyeletForAPhotoAndAThreadForAFilmAllowed() = cameraLooks(true)
    @Test @Config(qualifiers = SMALL) fun anEyeletForAPhotoAndAThreadForAFilmSmall() = cameraLooks()
    @Test @Config(qualifiers = SMALL) fun anEyeletForAPhotoAndAThreadForAFilmSmallAllowed() = cameraLooks(true)
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun anEyeletForAPhotoAndAThreadForAFilmLarge() = cameraLooks()
    @Test @Config(qualifiers = USUAL, fontScale = 2f) fun anEyeletForAPhotoAndAThreadForAFilmLargeAllowed() = cameraLooks(true)
    @Test @Config(qualifiers = SMALL, fontScale = 2f) fun anEyeletForAPhotoAndAThreadForAFilmSmallLarge() = cameraLooks()

    // ---- with movement: every page comes to rest, and what is touched answers

    @Test @Config(qualifiers = SMALL) fun whatHangsComesToRest() {
        moving(); share(); rule.waitForIdle(); rule.shot("nine-share-small-moved-light"); assertTrue(rule.whole("Send to 3 chats"))
        for (i in 2L..40L) shelf.put(i, 600 + (i % 12).toInt(), "Camera")
        gallery(); choose(3); rule.see("3 of 20"); rule.mainClock.autoAdvance = false; pictures()[1].performClick(); rule.mainClock.advanceTimeBy(100); captured("nine-gallery-chosen-small-off-light"); rule.mainClock.autoAdvance = true; rule.waitForIdle(); rule.see("2 of 20")
    }
    @Test @Config(qualifiers = USUAL) fun theLastThingDoneTiesTheListOff() {
        moving(); go(Page.OneList(list(7))); rule.see("7 of 8"); rule.mainClock.autoAdvance = false; rule.tap("Something to read")
        val end = System.currentTimeMillis() + 10_000; while (!rule.words().contains("Everything is done") && System.currentTimeMillis() < end) { rule.mainClock.advanceTimeBy(16); Thread.sleep(10) }
        rule.mainClock.advanceTimeBy(170); captured("nine-list-done-half-light"); rule.mainClock.autoAdvance = true; rule.waitForIdle(); rule.see("8 of 8"); rule.shot("nine-list-done-moved-light")
    }
    @Test @Config(qualifiers = USUAL) fun drawingAndThePlaceComeToRest() = onAMap {
        moving(); go(Page.Sketch(contact.id)); rule.see("Draw with a finger"); line(listOf(Offset(0.2f, 0.3f), Offset(0.8f, 0.6f))); rule.waitForIdle()
        go(Page.PickPlace(contact.id)); rule.see("Send this point"); rule.write("Name it, like", "Boat house"); rule.waitForIdle(); go(Page.Reminders); rule.waitForIdle()
    }
}

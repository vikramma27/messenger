package app.relay

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.speech.SpeechRecognizer
import android.webkit.MimeTypeMap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Bond
import app.relay.core.Contact
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Attach
import app.relay.ui.Page
import app.relay.ui.Spot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.shadows.util.DataSource
import java.io.File

/** One requirement, one test: what goes with a picture, a look at the video before it goes, speaking instead of typing, and the phone turned half way. */
@RunWith(RobolectricTestRunner::class)
class MoreProofsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val me get() = e.me.value!!.id
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other) }
        rule.see("Chats")
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        shadowOf(MimeTypeMap.getSingleton()).apply { addExtensionMimeTypeMapping("jpg", "image/jpeg"); addExtensionMimeTypeMapping("mp4", "video/mp4") }
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun waitFor(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what. There is: ${rule.words()}", x) }
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun talk() { rule.runOnUiThread { nav.talk(other.id) }; rule.see("Message") }
    private fun there(name: String) = rule.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes(false).isNotEmpty()

    // ---- pictures and videos before they go

    private fun picture(name: String, paint: (Bitmap) -> Unit): Uri {
        val f = File(app.cacheDir, name)
        f.outputStream().use { Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).also(paint).compress(Bitmap.CompressFormat.JPEG, 95, it) }
        rule.runOnUiThread { ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) } // its first use loads parts of Java, which only the main thread finds here
        return Uri.fromFile(f)
    }
    private fun pick(vararg uris: Uri) {
        rule.tap("Attach"); rule.tap("Gallery")
        var i: Intent? = null
        waitFor("a picker opens") { i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
        val data = if (uris.size == 1) Intent().setData(uris[0]) else Intent().apply { clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } } }
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_OK, data) }
    }
    /** What arrives on the other phone: the picture itself, not what this phone shows of it. */
    private fun arrived(): Bitmap = rule.work {
        fun last() = other.e.dao.latest(me, 10).flatMap { it.files }.lastOrNull { it.kind == FileKind.IMAGE }
        until("the picture's message", 40) { last() != null }
        other.e.media.fetch(last()!!.id)
        until("the picture") { last()!!.state == FileState.READY }
        other.e.media.open(last()!!).use { it.readBytes() }.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }

    /** Words are typed onto a picture and drawn to another place: the other person gets them there. */
    @Test fun wordsOnAPictureGoWithItWhereTheyWereDrawnTo() {
        talk()
        pick(picture("sky.jpg") { it.eraseColor(0xFF2E6F95.toInt()) })
        rule.see("Photo to send")
        rule.tap("Text")
        rule.write("Words on the picture", "MMMMMMMM")
        rule.see("Photo to send, changed")
        rule.onAllNodes(hasContentDescription("Photo to send, changed")).onLast().performTouchInput { down(center); repeat(10) { moveBy(Offset(0f, height * 0.03f)) }; up() }
        rule.tap("Words done")
        rule.tap("Send")
        val b = arrived()
        val rows = ArrayList<Int>()
        for (y in 0 until b.height) for (x in 0 until b.width step 2) { val p = b.getPixel(x, y); if (Color.red(p) > 150 && Color.blue(p) < 130) rows += y } // the ink is red, the picture blue
        assertTrue("the words are in the picture: ${rows.size} points", rows.size > 200)
        assertTrue("in its lower half, where they were drawn to: ${rows.average()} of ${b.height}", rows.average() > b.height * 0.6)
    }

    /** What a finger went over cannot be read any more in the picture that goes; the rest stays sharp. */
    @Test fun whatWasBlurredCannotBeReadInThePictureThatGoes() {
        talk()
        pick(picture("stripes.jpg") { b -> for (x in 0 until b.width) { val c = if (x / 10 % 2 == 0) Color.BLACK else Color.WHITE; for (y in 0 until b.height) b.setPixel(x, y, c) } })
        rule.see("Photo to send")
        rule.tap("Blur")
        rule.see("Drag over what nobody should see.")
        rule.onAllNodes(hasContentDescription("Photo to send")).onLast().performTouchInput { down(Offset(width * 0.1f, height * 0.5f)); repeat(16) { moveBy(Offset(width * 0.05f, 0f)) }; up() }
        rule.see("Photo to send, changed")
        rule.tap("Done")
        rule.tap("Send")
        val b = arrived()
        fun range(y: Int) = (b.width * 3 / 10 until b.width * 7 / 10).map { Color.green(b.getPixel(it, y)) }.let { it.max() - it.min() }
        assertTrue("sharp where nobody touched it: ${range(b.height / 10)}", range(b.height / 10) > 180)
        assertTrue("nothing to see where the finger went: ${range(b.height / 2)}", range(b.height / 2) < 100)
    }

    /** A video can be looked at before it goes: play, pause, and it stops when the app is left. */
    @Test fun aVideoIsLookedAtBeforeItGoes() {
        val uri = Uri.fromFile(File(app.cacheDir, "clip.mp4").apply { writeBytes(ByteArray(4000) { it.toByte() }) })
        ShadowMediaMetadataRetriever.addMetadata(DataSource.toDataSource(app, uri), MediaMetadataRetriever.METADATA_KEY_DURATION, "30000")
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(30_000, 0) }
        val made = java.util.concurrent.CopyOnWriteArrayList<ShadowMediaPlayer>()
        ShadowMediaPlayer.setCreateListener { _, s -> made += s }
        try {
            talk()
            pick(uri)
            rule.see("Sound off")
            waitFor("ready to play") { there("Play") }
            rule.tap("Play")
            waitFor("it plays") { there("Pause") && made.any { it.isReallyPlaying } }
            rule.tap("Pause")
            waitFor("it rests") { there("Play") && made.none { it.isReallyPlaying } }
            rule.tap("Play")
            waitFor("it plays again") { made.any { it.isReallyPlaying } }
            rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            rule.waitForIdle()
            assertTrue("silent when the app is left", made.none { it.isReallyPlaying })
            rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            rule.see("Sound off")
        } finally { ShadowMediaPlayer.resetStaticState() }
    }

    /** Before it is played, the page of a video was black: now its first picture stands there. */
    private fun surface(v: android.view.View): android.view.TextureView? = v as? android.view.TextureView ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { surface(g.getChildAt(it)) } }

    /** A drawing or a logo without a ground of its own: JPEG knows no "nothing" and made it black. */
    @Test fun aPictureWithoutAGroundStandsOnWhite() {
        val b = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { for (x in 80 until 120) for (y in 30 until 70) setPixel(x, y, Color.RED) }
        val f = rule.work { Attach.image(app.phone.e, b, app.phone.e.settings.value) }
        val small = f.thumb!!.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        val corner = small.getPixel(2, 2)
        assertTrue("the ground is ${Integer.toHexString(corner)}", Color.red(corner) > 230 && Color.green(corner) > 230 && Color.blue(corner) > 230)
    }

    @Test fun aVideoShowsItsFirstPictureBeforeItIsPlayed() {
        val uri = Uri.fromFile(File(app.cacheDir, "first.mp4").apply { writeBytes(ByteArray(4000) { it.toByte() }) })
        val source = DataSource.toDataSource(app, uri)
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_DURATION, "30000")
        ShadowMediaMetadataRetriever.addScaledFrame(source, 0, 1080, 1080, Bitmap.createBitmap(1080, 810, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) })
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(30_000, 0) }
        try {
            talk()
            pick(uri)
            fun there() = rule.onAllNodes(androidx.compose.ui.test.hasTestTag("first-picture"), useUnmergedTree = true).fetchSemanticsNodes(false).isNotEmpty()
            waitFor("its first picture") { there() }
            // Android reports a change of the still empty surface too, as soon as it is made.
            val surface = surface(rule.activity.window.decorView)!!
            fun change() { rule.runOnUiThread { surface.surfaceTextureListener!!.onSurfaceTextureUpdated(android.graphics.SurfaceTexture(0)) }; rule.waitForIdle() }
            change()
            assertTrue("it stays until the video itself draws", there())
            waitFor("ready to play") { rule.onAllNodes(hasContentDescription("Play"), useUnmergedTree = true).fetchSemanticsNodes(false).isNotEmpty() }
            rule.tap("Play"); change()
            assertFalse("the video itself is seen now", there())
        } finally { ShadowMediaPlayer.resetStaticState() }
    }

    /** One of the chosen files cannot be read any more: it is said, the others stay. None can: there is a way out. */
    @Test fun aFileThatCannotBeReadIsLeftOutAndSaid() {
        Robolectric.buildContentProvider(ClosedShelf::class.java).create("closed.shelf")
        val lost = Uri.parse("content://closed.shelf/gone.jpg")
        talk()
        pick(picture("good.jpg") { it.eraseColor(Color.GREEN) }, lost)
        rule.see("One file could not be read and was left out.")
        rule.see("Photo to send")
        rule.tap("Close")
        talk()
        pick(lost)
        rule.see("Nothing left to send.")
        rule.tap("Close")
        rule.see("Message")
    }

    /** Sharing a picture that is not on this phone yet: it is fetched first, then Android is asked where to. */
    @Test fun aPictureIsFetchedBeforeItIsShared() {
        rule.work { e.save { it.copy(autoWifi = emptySet(), autoMobile = emptySet()) } }
        val bytes = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val f = rule.work {
            val g = other.e.chats.send(me, "", listOf(other.e.media.prepare(FileKind.IMAGE, "image/jpeg", "sea.jpg") { it.write(bytes) }))
            until("the message of the picture") { e.dao.files(g).isNotEmpty() }
            e.dao.files(g).single()
        }
        rule.work { e.tx { file(f.id)?.let { update(it.copy(state = FileState.REMOTE, path = null)) } } }
        go(Page.Viewer(f.id, other.id))
        neighbour(app, "org.cork.mail", "Cork Mail", Intent.ACTION_SEND)
        rule.tap("More"); rule.tap("Share outside the app")
        rule.see("Share with"); rule.tap("Cork Mail")
        var i: Intent? = null
        waitFor("the app is opened") { i = shadowOf(rule.activity).nextStartedActivity ?: i; i?.action == Intent.ACTION_SEND }
        assertEquals("org.cork.mail", i!!.component!!.packageName)
        val out = i!!.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        // On a phone the reader waits for the writer; here the pipe between two apps is a file, whose end is reached before anything was written.
        val lent = rule.work { app.contentResolver.openInputStream(out)!!.use { s -> val all = java.io.ByteArrayOutputStream(); until("the picture comes over") { s.copyTo(all); all.size() >= bytes.size }; all.toByteArray() } }
        assertEquals("the whole picture", bytes.size, lent.size)
        assertEquals(FileState.READY, rule.work { e.tx { file(f.id) } }!!.state)
    }

    // ---- calls and safety with nothing there

    /** Nobody else is in the group: a call says so instead of ringing for nobody. */
    @Test fun aCallInAGroupWithNobodyElse() {
        val g = rule.work { e.chats.createGroup("Quiet room", emptyList()) }
        rule.runOnUiThread { nav.talk(g) }
        rule.tap("Voice call")
        rule.see("Nobody else is in this group yet.")
        assertFalse(app.graph.calls.busy.value)
    }

    /** Before the first message there is no key and no code: the page says it and offers nothing to compare. */
    @Test fun theSafetyPageWithoutAKey() {
        val id = "Ab3_xYz9Kq2LmN7pRs5TuV"
        rule.work { e.tx { put(Contact(id, "Guest", "guest_new", bond = Bond.FRIEND)) } }
        go(Page.Safety(id))
        rule.see("There is no code yet.")
        assertFalse("nothing to scan", "Scan their code" in rule.words())
    }

    // ---- speaking

    private fun ear() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    private fun heard(text: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }
    private fun typed(text: String) = waitFor("typed: $text") { rule.onAllNodes(hasSetTextAction() and hasText(text)).fetchSemanticsNodes(false).isNotEmpty() }

    /** Spoken twice: the second part stands behind the first, and what was heard half is replaced by what was meant. */
    @Config(sdk = [33]) // the simulated recogniser reaches up to Android 14
    @Test fun whatIsSpokenIsTypedAndGoesOn() {
        rule.work { e.save { it.copy(ai = true) } }
        rule.runOnUiThread { nav.home(); nav.tab = Spot.ASSISTANT }
        rule.tap("Speak")
        rule.see("Stop listening")
        waitFor("it listens") { ShadowSpeechRecognizer.getLatestSpeechRecognizer() != null }
        rule.runOnUiThread { ear().triggerOnPartialResults(heard("when do wheat")) }
        typed("when do wheat")
        rule.runOnUiThread { ear().triggerOnResults(heard("when do we meet")) }
        typed("when do we meet")
        val first = ShadowSpeechRecognizer.getLatestSpeechRecognizer()
        rule.tap("Speak")
        waitFor("it listens again") { ShadowSpeechRecognizer.getLatestSpeechRecognizer() !== first }
        rule.runOnUiThread { ear().triggerOnResults(heard("tomorrow")) }
        typed("when do we meet tomorrow")
        // The place is left while it listens: the microphone is let go at once.
        rule.tap("Speak"); rule.see("Stop listening")
        waitFor("it listens once more") { !ear().isDestroyed }
        rule.runOnUiThread { nav.tab = Spot.CHATS }
        waitFor("nobody listens any more") { ear().isDestroyed }
    }

    /** "Show text" under a voice message: the words appear there, with the hint that they may be wrong; and it is said when nothing was understood. */
    @Config(sdk = [33])
    @Test fun aVoiceMessageIsWrittenDownUnderItsBubble() {
        val g = rule.work {
            other.e.chats.send(me, "", listOf(other.e.media.prepare(FileKind.VOICE, "audio/ogg", millis = 4_000, wave = "abcabc") { it.write(ByteArray(3000) { b -> b.toByte() }) })).also { g ->
                until("the recording is here") { e.dao.files(g).singleOrNull()?.state == FileState.READY }
            }
        }
        talk()
        rule.tap("Show text")
        waitFor("it listens to the file") { ShadowSpeechRecognizer.getLatestSpeechRecognizer() != null && !ear().isDestroyed }
        rule.runOnUiThread { ear().triggerOnSegmentResults(heard("I am on")); ear().triggerOnSegmentResults(heard("my way")); ear().triggerOnEndOfSegmentedSession() }
        rule.see("I am on my way")
        rule.see("Transcript may contain mistakes")
        val before = ShadowSpeechRecognizer.getLatestSpeechRecognizer()
        rule.tap("In Tamil")
        waitFor("it listens again") { ShadowSpeechRecognizer.getLatestSpeechRecognizer() !== before }
        rule.runOnUiThread { ear().triggerOnError(SpeechRecognizer.ERROR_NO_MATCH) }
        rule.see("Nothing could be understood.")
        assertEquals("the language is kept for this person", "ta", e.settings.value.tongues[other.id])
        assertTrue(rule.work { e.dao.files(g) }.isNotEmpty())
    }

    // ---- the phone is turned

    private fun turn(how: String) {
        RuntimeEnvironment.setQualifiers(how)
        rule.runOnUiThread { val c = app.resources.configuration; rule.activity.onConfigurationChanged(c); rule.activity.window.decorView.dispatchConfigurationChanged(c) }
        rule.waitForIdle()
    }

    /** Turned, many phones show two pages side by side: what was typed on a page, and in the assistant's box, stays there and back. */
    @Test fun whatWasTypedStaysWhenThePhoneIsTurned() {
        go(Page.NewGroup(null, false))
        rule.write("Name", "Weekend trip together")
        turn("w892dp-h412dp-land"); typed("Weekend trip together")
        turn("w412dp-h892dp-port"); typed("Weekend trip together")
        rule.work { e.save { it.copy(ai = true) } }
        rule.runOnUiThread { nav.home(); nav.tab = Spot.ASSISTANT }
        rule.write("Ask about your chats", "half a question")
        turn("w892dp-h412dp-land"); typed("half a question")
        turn("w412dp-h892dp-port"); typed("half a question")
    }
}

/** A gallery that no longer lets this app read. */
class ClosedShelf : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor = throw SecurityException("no longer allowed")
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
}

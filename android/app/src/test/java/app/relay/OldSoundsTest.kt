package app.relay

import android.Manifest.permission.WRITE_EXTERNAL_STORAGE
import android.app.Activity
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.PhoneOutside
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.ui.Page
import app.relay.ui.Tune
import app.relay.ui.Tunes
import app.relay.work.Notifier
import app.relay.work.Tone
import app.relay.work.tone
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** A file of one's own as a sound on Android 8 and 9, where an app may read and lay files there only when the person has allowed it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w412dp-h892dp-xhdpi")
class OldSoundsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private val made = CopyOnWriteArrayList<ShadowMediaPlayer>()
    private val tune = ByteArray(90_000) { (it % 251).toByte() }
    @Suppress("DEPRECATION") private fun lying(folder: String) = Environment.getExternalStoragePublicDirectory(folder).listFiles().orEmpty().sortedBy { it.name }
    private val rings get() = lying(Environment.DIRECTORY_RINGTONES)

    @Before fun setUp() {
        relay = Relay(); OldList.rows.clear(); Papers.all.clear()
        shadowOf(app).denyPermissions(WRITE_EXTERNAL_STORAGE)
        shadowOf(MimeTypeMap.getSingleton()).apply { addExtensionMimeTypeMapping("wav", "audio/x-wav"); addExtensionMimeTypeMapping("pdf", "application/pdf") }
        Robolectric.setupContentProvider(OldList::class.java, "media"); Robolectric.setupContentProvider(Papers::class.java, "papers")
        // The player of the phone reads through the same list: without the right it gets nothing.
        ShadowMediaPlayer.setMediaInfoProvider { d -> if (!OldList.may(app) && (1..9).any { d == DataSource.toDataSource("$LIST/$it") }) null else ShadowMediaPlayer.MediaInfo(4_000, 0) }
        ShadowMediaPlayer.setCreateListener { _, s -> made += s }
        Tunes.source = { _, ring ->
            listOf(Tune(if (ring) "Tide bell" else "Tide", "content://media/internal/audio/media/70")) +
                OldList.rows.filter { it.value.getAsBoolean(if (ring) MediaStore.Audio.AudioColumns.IS_RINGTONE else MediaStore.Audio.AudioColumns.IS_NOTIFICATION) == true }.map { Tune(it.value.getAsString(MediaStore.MediaColumns.TITLE), "$LIST/${it.key}") }
        }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
    }
    @After fun tearDown() { Tunes.source = Tunes::read; OldList.rows.clear(); Papers.all.clear(); ShadowMediaPlayer.resetStaticState(); app.phone.close(); relay.close() }

    private fun open(kind: String) {
        rule.see("No threads yet"); rule.runOnUiThread { rule.activity.nav!!.go(Page.Sounds(Notifier.MESSAGES)) }
        rule.see("Loom is in use"); if (kind != "Messages") rule.tap(kind)
        list()
    }
    private fun list() { rule.onAllNodes(hasText("Pick a sound") and hasClickAction()).onLast().performScrollTo(); rule.tap("Pick a sound"); rule.see("of this phone") }

    private var before: Any? = null
    /** Android's question for a right, and the answer to it. */
    private fun answer(ok: Boolean, again: Boolean = true) {
        rule.holds("Android asks for the right") { shadowOf(rule.activity).lastRequestedPermission.let { it != null && it !== before } }
        val asked = shadowOf(rule.activity).lastRequestedPermission; before = asked
        assertEquals("only what is needed", listOf(WRITE_EXTERNAL_STORAGE), asked.requestedPermissions.toList())
        if (ok) shadowOf(app).grantPermissions(WRITE_EXTERNAL_STORAGE) else shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(WRITE_EXTERNAL_STORAGE, again)
        // With the answer the question is closed; the bench leaves it open, and Android then says no to the next one by itself.
        rule.runOnUiThread { Activity::class.java.getDeclaredField("mHasCurrentPermissionsRequest").apply { isAccessible = true }.setBoolean(rule.activity, false); rule.activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(if (ok) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED)) }
    }
    private fun give(name: String, type: String = "audio/x-wav", open: () -> InputStream = { tune.inputStream() }) {
        var i: Intent? = null
        rule.holds("Android's list of files comes") { generateSequence { shadowOf(rule.activity).nextStartedActivityForResult?.intent }.find { it.action == Intent.ACTION_OPEN_DOCUMENT }?.let { i = it }; i != null }
        Papers.all[name] = type; val u = Uri.parse("content://papers/${Uri.encode(name)}"); shadowOf(app.contentResolver).registerInputStreamSupplier(u, open)
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_OK, Intent().setData(u)) }
    }

    /** From the question for the right to a call that rings: the chosen sound, and not the one that stands in for it. */
    @Test fun aFileOfOnesOwnRingsForACall() {
        open("Calls"); assertNull("nothing is asked before the touch", shadowOf(rule.activity).lastRequestedPermission)
        rule.tap("A file of your own"); answer(true); give("Morning tune.wav"); rule.tap("Use Morning tune")
        rule.holds("it is the ringtone") { e.settings.value.ringTone == "$LIST/1" }
        assertEquals(listOf("Morning tune.wav"), rings.map { it.name }); assertArrayEquals("whole", tune, rings.single().readBytes())
        assertTrue("the app can read it", Tone.readable(app, e.settings.value.ringTone))
        made.clear(); PhoneOutside(app.graph).sing()
        assertEquals("the call rings with it", listOf("$LIST/1"), made.filter { it.isReallyPlaying }.map { it.sourceUri.toString() })
        // The right is taken away again in the settings: a call must be heard all the same, and the choice stays, for Android itself still plays the sound.
        shadowOf(app).denyPermissions(WRITE_EXTERNAL_STORAGE); made.clear(); PhoneOutside(app.graph).sing()
        assertEquals("the voice of the app stands in", listOf("android.resource://${app.packageName}/${R.raw.r_loom}"), made.filter { it.isReallyPlaying }.map { it.sourceUri.toString() })
        assertFalse(Tone.gone(app, "$LIST/1"))
    }

    @Test fun aFileOfOnesOwnSoundsForAMessage() {
        open("Messages"); rule.tap("A file of your own"); rule.tap("A file of your own"); answer(true); // the second touch of a quick finger loses nothing
        give("Morning tune.wav"); rule.tap("Use Morning tune")
        rule.holds("Android plays it for a message") {
            app.getSystemService(NotificationManager::class.java).notificationChannels.any { it.id.startsWith("${Notifier.MESSAGES}.") && it.sound?.toString() == "$LIST/1" } && e.settings.value.tone(Notifier.MESSAGES) == "$LIST/1"
        }
        assertEquals("among the sounds of messages", listOf("Morning tune.wav"), lying(Environment.DIRECTORY_NOTIFICATIONS).map { it.name }); assertEquals(emptyList<File>(), rings)
    }

    /** Whoever says no is told what is missing; whoever says no for good is led to the settings. The sound stays what it was. */
    @Test fun whoSaysNoIsToldWhatIsMissing() {
        open("Calls"); rule.tap("A file of your own"); answer(false)
        rule.see("allow access to files when Android asks"); assertEquals("loom", e.settings.value.ringTone); assertEquals(emptyList<String>(), rule.stumbles()); rule.shot("tunes/old-refused")
        rule.tap("Ask again"); answer(false, again = false)
        rule.see("switch on Storage under Permissions"); assertEquals(emptyList<String>(), rule.stumbles()); rule.shot("tunes/old-refused-for-good")
        while (shadowOf(app).nextStartedActivity != null) { /* what was opened before */ }
        rule.tap("Open settings"); assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(app).nextStartedActivity?.action)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); shadowOf(app).grantPermissions(WRITE_EXTERNAL_STORAGE); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.tap("A file of your own"); give("Morning tune.wav"); rule.see("Use Morning tune"); assertEquals("nothing is taken before the button", "loom", e.settings.value.ringTone)
    }

    @Test fun theSameSoundLiesThereOnlyOnce() {
        shadowOf(app).grantPermissions(WRITE_EXTERNAL_STORAGE)
        open("Calls"); rule.tap("A file of your own"); give("Morning tune.wav"); rule.tap("Use Morning tune"); rule.gone("Ringtones of this phone")
        // The words "is in use" stand there from before: only the second copy, read to its end and taken away again, says that it is done.
        val read = java.util.concurrent.atomic.AtomicBoolean()
        list(); rule.tap("A file of your own"); give("Morning tune.wav") { object : java.io.FilterInputStream(tune.inputStream()) { override fun close() { super.close(); read.set(true) } } }
        rule.holds("the second copy is taken away again") { read.get() && rings.none { it.name.startsWith(".") } }; rule.see("Morning tune is in use")
        assertEquals(listOf("Morning tune.wav"), rings.map { it.name }); assertEquals(1, OldList.rows.size)
        rule.tap("A file of your own"); give("Morning tune.wav") { tune.reversedArray().inputStream() } // another sound of the same name
        rule.see("Use Morning tune (1)"); assertEquals(listOf("Morning tune (1).wav", "Morning tune.wav"), rings.map { it.name })
    }

    @Test fun halfASoundIsTakenAway() {
        shadowOf(app).grantPermissions(WRITE_EXTERNAL_STORAGE)
        open("Calls"); rule.tap("A file of your own")
        give("Morning tune.wav") { object : InputStream() { var n = 0; override fun read(): Int = if (n++ < 70_000) 1 else throw IOException("torn") } }
        rule.see("This file cannot be read.")
        assertEquals("nothing is left of it", emptyList<File>(), rings); assertEquals(0, OldList.rows.size); assertEquals("loom", e.settings.value.ringTone)
    }

    /** What Android 8 takes for a sound it tells by the ending; and some names no folder takes. */
    @Test fun namesThatAPhoneCanKeep() {
        fun called(name: String, type: String = "audio/x-wav") = Tunes.called(name, type)
        assertEquals("Morning tune.wav", called("Morning tune.wav")); assertEquals("Morning tune.WAV", called("Morning tune.WAV"))
        assertEquals("without an ending", "Morning tune.wav", called("Morning tune")); assertEquals("an ending of something else", "Morning tune.pdf.wav", called("Morning tune.pdf"))
        assertEquals("a type nobody knows", "Bell.x.mp3", called("Bell.x", "audio/unheard-of")); assertEquals("a_b_c_.wav", called("a/b:c?.wav"))
        assertEquals("not hidden", "bell.wav", called(".bell.wav")); assertEquals("Sound.wav", called("  ")); assertEquals("Bell.null.wav", called("Bell.null"))
        assertEquals(64, called("\u0b85".repeat(300) + ".wav").length); assertEquals("no half letter at the cut", "a".repeat(59) + ".wav", called("a".repeat(59) + "\ud83c\udfb5.wav"))
    }

    private fun refused(name: String, theme: Int) {
        rule.work { e.save { it.copy(theme = theme) } }
        open("Calls"); rule.tap("A file of your own"); answer(false, again = false); rule.see("switch on Storage under Permissions"); rule.shot("tunes/old-$name")
        assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked())
        // The sounds of the phone keep their room. Reached with a finger: the scrolling of the test library does not come to an end on this short list.
        rule.onAllNodes(hasScrollToNodeAction()).onLast().performTouchInput { swipeUp() }; rule.waitForIdle()
        val row = rule.onAllNodes(hasText("Tide bell") and hasClickAction()).onLast(); val seen = row.fetchSemanticsNode(); val list = rule.onAllNodes(hasScrollToNodeAction()).onLast().fetchSemanticsNode()
        assertEquals("the row is there in full; at ${seen.positionInRoot} and ${seen.size} high, in a list at ${list.positionInRoot} and ${list.size} high", seen.size.height.toFloat(), seen.boundsInRoot.height, 1.5f)
        row.performClick(); rule.see("Use Tide bell")
    }
    @Test fun looksByNight() = refused("night", Theme.DARK)
    @Config(sdk = [28], qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = refused("small-large", Theme.LIGHT)
    @Config(sdk = [28], qualifiers = "w892dp-h412dp-land-xhdpi") @Test fun looksLyingDown() = refused("lying", Theme.LIGHT)

    private companion object { const val LIST = "content://media/external/audio/media" }
}

/** Stands in for the list of sounds on Android 8 and 9: without the right to files its addresses lead nowhere, and no file stands in it twice. */
class OldList : ContentProvider() {
    companion object {
        val rows = ConcurrentHashMap<Long, ContentValues>()
        fun may(c: android.content.Context) = c.checkSelfPermission(WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
    @Suppress("DEPRECATION") private val path = MediaStore.MediaColumns.DATA
    private fun right() { if (!may(context!!)) throw SecurityException("no right to files") }
    override fun onCreate() = true
    override fun getType(u: Uri): String? = null
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): MatrixCursor {
        right(); val what = p ?: arrayOf(MediaStore.MediaColumns._ID); val one = u.lastPathSegment?.toLongOrNull()
        return MatrixCursor(what).apply { rows.filter { (id, v) -> (one == null || id == one) && (a == null || v.getAsString(path) in a) }.forEach { (id, v) -> addRow(what.map { if (it == MediaStore.MediaColumns._ID) id else v.get(it) }) } }
    }
    override fun insert(u: Uri, v: ContentValues?): Uri? {
        right(); if (rows.values.any { it.getAsString(path) == v!!.getAsString(path) }) return null
        val id = rows.size + 1L; rows[id] = ContentValues(v); return ContentUris.withAppendedId(u, id)
    }
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor { right(); return ParcelFileDescriptor.open(File(rows[ContentUris.parseId(u)]!!.getAsString(path)), ParcelFileDescriptor.MODE_READ_ONLY) }
    override fun delete(u: Uri, s: String?, a: Array<String>?): Int { right(); return if (rows.remove(ContentUris.parseId(u)) != null) 1 else 0 } // the file itself stays, as with sounds on a phone
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int { right(); rows[ContentUris.parseId(u)]?.putAll(v) ?: return 0; return 1 }
}

/** The files of another app: a name and a type for each. */
class Papers : ContentProvider() {
    companion object { val all = ConcurrentHashMap<String, String>() }
    override fun onCreate() = true
    override fun getType(u: Uri) = all[u.lastPathSegment]
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(u.lastPathSegment)) }
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

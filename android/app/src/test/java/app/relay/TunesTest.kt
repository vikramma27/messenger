package app.relay

import android.app.Activity
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Intent
import android.media.MediaPlayer
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.ui.Page
import app.relay.ui.Tune
import app.relay.ui.Tunes
import app.relay.work.Notifier
import app.relay.work.tone
import app.relay.work.withTone
import org.junit.After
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

/** The sounds of the phone in our own list, in place of Android's window. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class TunesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val channels get() = app.getSystemService(NotificationManager::class.java).notificationChannels
    private lateinit var relay: Relay
    private fun uri(n: Int) = "content://media/internal/audio/media/$n"
    private val names = listOf("Tide", "Anthill", "Birch", "Copper", "Dune", "Ember", "Fern", "Gravel", "Harbour", "Inlet", "Juniper", "Kelp", "Lantern", "Meadow, a long name that needs two lines on a small phone")
    private var lost = emptySet<String>()

    @Before fun setUp() {
        relay = Relay()
        ShadowMediaPlayer.setMediaInfoProvider { d -> if (lost.any { d == DataSource.toDataSource(it) }) null else ShadowMediaPlayer.MediaInfo(4_000, 0) }
        // Behind each address lies a file: the app gives Android no sound it cannot read.
        Robolectric.setupContentProvider(Drawer::class.java, "media"); Drawer.files.clear(); Drawer.broken = false
        names.indices.forEach { i -> Drawer.files["${i + 1}"] = ContentValues() to File(app.cacheDir, "sound-$i").apply { writeText("sound") } }
        Tunes.source = { _, ring -> names.mapIndexed { i, n -> Tune(if (ring) "$n bell" else n, uri(i + if (ring) 100 else 1)) } }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
    }
    @After fun tearDown() { Tunes.source = Tunes::read; Drawer.files.clear(); ShadowMediaPlayer.resetStaticState(); app.phone.close(); relay.close() }

    private fun open(kind: String = "Messages") {
        rule.see("No threads yet"); rule.runOnUiThread { rule.activity.nav!!.go(Page.Sounds(Notifier.MESSAGES)) }
        rule.see("Loom is in use"); if (kind != "Messages") rule.tap(kind)
        rule.onAllNodes(hasText("Pick a sound") and hasClickAction()).onLast().performScrollTo(); rule.tap("Pick a sound")
    }
    private fun sound() = channels.filter { it.id == Notifier.MESSAGES || it.id.startsWith("${Notifier.MESSAGES}.") }.singleOrNull()?.sound?.toString()
    private fun chosen(name: String) = rule.onAllNodes(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).fetchSemanticsNodes(false).last().config[SemanticsProperties.Selected]
    private fun plays() = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Playing")).fetchSemanticsNodes(false).size

    /** A touch while the clock of the test stands: a sound ends by itself after twelve seconds, and a test that waits runs past them. */
    private fun touch(name: String, millis: Long = 160) { rule.mainClock.autoAdvance = false; rule.tap(name); rule.mainClock.advanceTimeBy(millis); rule.waitForIdle() }

    @Test fun aSoundIsHeardChosenAndUsed() {
        open()
        rule.see("Sounds of this phone"); rule.see("Anthill")
        assertNull("Android's window stays shut", shadowOf(rule.activity).nextStartedActivityForResult)
        assertFalse("by name", chosen("Anthill"))
        touch("Birch"); assertEquals("it plays", 1, plays()); assertTrue(chosen("Birch"))
        touch("Copper"); assertEquals("only the last one plays", 1, plays()); assertTrue(chosen("Copper")); assertFalse(chosen("Birch"))
        touch("Copper"); assertEquals("a second touch stops it", 0, plays()); assertTrue("and it stays chosen", chosen("Copper"))
        touch("Copper"); assertEquals("and a third plays it again", 1, plays()); rule.mainClock.autoAdvance = true; rule.holds("it ends by itself") { plays() == 0 }
        assertEquals("nothing is taken before the button", "loom", e.settings.value.tone(Notifier.MESSAGES))
        assertEquals(emptyList<String>(), rule.stumbles())
        rule.tap("Use Copper"); rule.gone("Sounds of this phone")
        rule.holds("Copper is the sound of messages") { e.settings.value.tone(Notifier.MESSAGES) == uri(4) && sound() == uri(4) }
        rule.tap("Pick a sound"); rule.see("Copper is in use"); assertTrue(chosen("Copper"))
    }

    /** Deleted between the choice and the channel: messages must not fall silent. */
    @Test fun aSoundWithoutAFileLeavesNobodyInSilence() {
        Drawer.files.remove("4"); open(); rule.tap("Copper"); rule.tap("Use Copper")
        rule.holds("the voice of the app stands in") { sound() == "android.resource://${app.packageName}/raw/v_loom" && channels.any { it.id == "${Notifier.MESSAGES}.${e.settings.value.messageRound}" } && e.settings.value.messageRound > 0 }
    }

    @Test fun closingChangesNothing() {
        val made = java.util.concurrent.CopyOnWriteArrayList<MediaPlayer>(); ShadowMediaPlayer.setCreateListener { p, _ -> made += p }
        fun heard() = made.count { p -> runCatching { p.isPlaying }.getOrDefault(false) }
        open(); touch("Birch"); assertEquals("it plays", 1, heard())
        touch("Close", 1_000); assertEquals("it is quiet with the sheet", 0, heard())
        rule.mainClock.autoAdvance = true; rule.gone("Sounds of this phone")
        assertEquals("loom", e.settings.value.tone(Notifier.MESSAGES))
    }

    @Test fun callsHaveTheirOwnList() {
        open("Calls"); rule.see("Ringtones of this phone"); rule.tap("Birch bell"); rule.tap("Use Birch bell")
        rule.holds("it rings with it") { e.settings.value.ringTone == uri(102) }
        assertEquals("messages keep theirs", "loom", e.settings.value.tone(Notifier.MESSAGES))
    }

    @Test fun aSoundThatCannotBeReadIsNotTaken() {
        lost = setOf(uri(3)); open(); rule.tap("Birch")
        rule.see("This sound cannot be read. Pick another one.")
        assertFalse(chosen("Birch"))
    }

    /** What an earlier version of the app has taken from Android's window stays in use and is shown, with or without words behind its address. */
    @Test fun whatIsInUseIsAlwaysInTheList() {
        assertEquals(names.size, Tunes.all(app, false, uri(4) + "?title=Copper&canonical=1").size)
        val all = Tunes.all(app, false, "content://media/external/audio/media/77")
        assertEquals("content://media/external/audio/media/77", all.first().uri); assertEquals(names.size + 1, all.size)
        assertEquals("by name", listOf("Anthill", "Birch", "Copper"), Tunes.all(app, false, "loom").take(3).map { it.title })
    }

    @Test fun aPhoneWithoutSoundsSaysSo() { Tunes.source = { _, _ -> error("no list") }; open(); rule.see("This phone has no list of sounds."); rule.see("A file of your own") }

    /** The file goes to the sounds of the phone, because Android itself has to be able to play it. */
    @Test fun aFileOfOnesOwn() {
        open(); rule.tap("A file of your own")
        var i: Intent? = null
        rule.holds("Android asks for the file") { i = shadowOf(rule.activity).nextStartedActivityForResult?.intent ?: i; i != null }
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, i!!.action); assertEquals("audio/*", i!!.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)!!.single())
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_CANCELED, null) }
        rule.waitForIdle(); rule.see("Sounds of this phone"); assertEquals("loom", e.settings.value.tone(Notifier.MESSAGES))
        assertFalse("from Android 10 on no right to files is asked for", shadowOf(rule.activity).lastRequestedPermission?.requestedPermissions.orEmpty().any { it.endsWith("EXTERNAL_STORAGE") })
    }

    /** The file breaks off while it is copied: no network has a part in that, and nothing of it stays among the sounds. */
    @Test fun aTornFileOfOnesOwn() {
        Robolectric.setupContentProvider(Papers::class.java, "papers"); Papers.all["Morning tune.wav"] = "audio/x-wav"; val u = android.net.Uri.parse("content://papers/Morning%20tune.wav"); var n = 0
        shadowOf(app.contentResolver).registerInputStreamSupplier(u) { object : java.io.InputStream() { override fun read(): Int = if (n++ < 70_000) 1 else throw java.io.IOException("torn") } }
        open(); rule.tap("A file of your own")
        var i: Intent? = null
        rule.holds("Android asks for the file") { i = shadowOf(rule.activity).nextStartedActivityForResult?.intent ?: i; i != null }
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_OK, Intent().setData(u)) }
        rule.see("This file cannot be read."); assertEquals("nothing is left of it", names.size, Drawer.files.size); assertEquals("loom", e.settings.value.tone(Notifier.MESSAGES))
    }

    private fun look(name: String, theme: Int) {
        rule.work { e.save { it.copy(theme = theme).withTone(Notifier.MESSAGES, uri(6)) } }
        rule.see("No threads yet"); rule.runOnUiThread { rule.activity.nav!!.go(Page.Sounds(Notifier.MESSAGES)) }
        rule.onAllNodes(hasText("Pick a sound") and hasClickAction()).onLast().performScrollTo(); rule.tap("Pick a sound")
        rule.see("Ember is in use"); rule.shot("tunes/$name")
        rule.onAllNodes(hasText("Dune")).onLast().performScrollTo(); touch("Dune"); rule.see("Use Dune"); assertEquals(1, plays()); rule.shot("tunes/$name-playing"); rule.mainClock.autoAdvance = true
        assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked())
    }
    @Test fun looksByDay() = look("day", Theme.LIGHT)
    @Test fun looksByNight() = look("night", Theme.DARK)
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = look("small-large", Theme.LIGHT)
    @Config(qualifiers = "w892dp-h412dp-land-xhdpi") @Test fun looksLyingDown() = look("lying", Theme.DARK)
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi") @Test fun looksOnATablet() = look("tablet", Theme.LIGHT)
}

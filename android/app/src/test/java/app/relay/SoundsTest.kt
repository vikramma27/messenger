package app.relay

import android.app.NotificationManager
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings.System
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Settings
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Beats
import app.relay.ui.Page
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Ui
import app.relay.ui.cloth
import app.relay.ui.instrument
import app.relay.work.Notifier
import app.relay.work.Tone
import app.relay.work.Voice
import app.relay.work.tone
import app.relay.work.withTone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The voices of the app: chosen by touch, and what Android is really told to play. */
@RunWith(RobolectricTestRunner::class)
class SoundsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val android get() = app.getSystemService(NotificationManager::class.java)
    private lateinit var relay: Relay

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
    }
    @After fun tearDown() { app.phone.close(); relay.close() }

    private fun voice(name: String) = Uri.parse("android.resource://${app.packageName}/raw/$name")
    private fun channels(kind: String) = android.notificationChannels.filter { it.id == kind || it.id.startsWith("$kind.") }

    @Test fun everyVoiceIsThere() {
        for (v in Voice.entries) for (ring in listOf(false, true)) {
            assertEquals("the name leads to the same sound as the number", app.resources.getIdentifier("${if (ring) "r" else "v"}_${v.key}", "raw", app.packageName), if (ring) v.ring else v.message)
            assertTrue("a sound with something in it", app.resources.openRawResource(if (ring) v.ring else v.message).use { it.readBytes() }.let { it.size > 2_000 && String(it, 0, 4) == "OggS" })
            val b = v.beats(ring)
            assertTrue("${v.key}: the picture has something to move with", b.maxOrNull() == 1f && Beats(b).hits.isNotEmpty())
        }
        assertEquals("every voice has its own colour", Voice.entries.size, Voice.entries.map { it.dye }.toSet().size)
    }

    @Test fun whatIsHeard() {
        assertNull(Tone.uri(app, Tone.SILENT, true))
        assertEquals(System.DEFAULT_NOTIFICATION_URI, Tone.uri(app, Tone.PHONE, false))
        RingtoneManager.setActualDefaultRingtoneUri(app, RingtoneManager.TYPE_RINGTONE, Uri.parse("content://media/internal/audio/media/5"))
        assertEquals(System.DEFAULT_RINGTONE_URI, Tone.uri(app, Tone.PHONE, true))
        assertEquals(voice("r_rain"), Tone.uri(app, "rain", true))
        assertEquals("an unknown voice, from a newer app perhaps: the first one", voice("v_loom"), Tone.uri(app, "nobody", false))
        assertFalse("a sound that is gone", Tone.readable(app, "content://media/external/audio/media/404"))
        val s = Settings().withTone(Notifier.GROUPS, "pot").withTone(Notifier.CALLS, "glass")
        assertEquals(listOf("loom", "pot", "glass"), listOf(Notifier.MESSAGES, Notifier.GROUPS, Notifier.CALLS).map(s::tone))
        assertEquals("only a new sound needs a new channel", 0 to 1, s.messageRound to s.groupRound)
    }

    @Test fun chosenByTouch() {
        rule.see("No threads yet")
        rule.waitUntil(20_000) { rule.waitForIdle(); channels(Notifier.MESSAGES).size == 1 }
        assertEquals(voice("v_loom"), channels(Notifier.MESSAGES).single().sound)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("notifications")) }
        rule.see("Messages")
        rule.onNode(hasText("Messages") and hasText("Loom") and hasClickAction()).performScrollTo().performClick() // the other "Messages" row leads to Android's settings
        rule.see("Loom is in use")
        rule.shot("sounds-light")
        rule.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToIndex(Voice.RAIN.ordinal)
        rule.tap("Use Rain")
        rule.see("Rain is in use")
        rule.waitUntil(20_000) { rule.waitForIdle(); channels(Notifier.MESSAGES).singleOrNull()?.sound == voice("v_rain") }
        assertEquals("the old channel is gone, and groups keep their voice", voice("v_loom"), channels(Notifier.GROUPS).single().sound)
        assertFalse(app.graph.notifier.changed(Notifier.MESSAGES, e.settings.value))
        rule.tap("Silent")
        rule.waitUntil(20_000) { rule.waitForIdle(); channels(Notifier.MESSAGES).singleOrNull()?.let { it.sound == null } == true }
        rule.tap("Calls")
        rule.see("Loom is in use")
        rule.tap("The phone's ringtone")
        rule.waitUntil(20_000) { rule.waitForIdle(); e.settings.value.ringTone == Tone.PHONE }
        assertEquals("messages stay silent", Tone.SILENT, e.settings.value.messageTone)
        rule.runOnUiThread { rule.activity.nav!!.back() }
        rule.see("The phone's ringtone")
        assertNotNull("in the list of settings", rule.see("Silent"))
    }

    /** What the person has set for a channel in Android stays when the voice changes. */
    @Test fun androidsOwnSettingsGoAlong() {
        rule.waitUntil(20_000) { rule.waitForIdle(); channels(Notifier.GROUPS).size == 1 }
        channels(Notifier.GROUPS).single().importance = NotificationManager.IMPORTANCE_LOW
        rule.work { e.save { it.withTone(Notifier.GROUPS, "tines") } }
        rule.waitUntil(20_000) { rule.waitForIdle(); channels(Notifier.GROUPS).singleOrNull()?.sound == voice("v_tines") }
        assertEquals(NotificationManager.IMPORTANCE_LOW, channels(Notifier.GROUPS).single().importance)
        assertTrue("and the page says so", app.graph.notifier.changed(Notifier.GROUPS, e.settings.value))
    }

    private fun page(name: String, theme: Int, voice: Voice, kind: String = Notifier.CALLS) {
        rule.work { e.save { it.copy(theme = theme, ringTone = voice.key) } }
        rule.waitUntil(20_000) { rule.waitForIdle(); rule.activity.nav != null }
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Sounds(kind)) }
        rule.see("${voice.title} is in use")
        rule.shot(name)
    }

    @Test fun looks() { page("sounds-calls-light", Theme.LIGHT, Voice.WAGTAIL); page("sounds-calls-dark", Theme.DARK, Voice.HUSH) }
    @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 2f)
    @Test fun looksSmallWithLargeText() = page("sounds-small-large", Theme.LIGHT, Voice.POT)
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun looksOnATablet() = page("sounds-tablet", Theme.DARK, Voice.GLASS)

    /** Every instrument at rest and at three moments of its ringtone. */
    @Config(qualifiers = "w760dp-h1500dp-xhdpi")
    @Test fun instruments() {
        rule.runOnUiThread {
            rule.activity.setContentView(androidx.compose.ui.platform.ComposeView(rule.activity).apply { setContent { AppTheme(Theme.LIGHT) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg).padding(8.dp), Arrangement.spacedBy(6.dp)) {
                    for (v in Voice.entries) Row(Modifier, Arrangement.spacedBy(6.dp)) {
                        val dye = Ui.c.dyes[v.dye]; val b = Beats(v.beats(true))
                        for (t in listOf(-1f, 0.12f, 0.7f, 2.05f)) Canvas(Modifier.clip(Shape.m).cloth(dye.cloth).size(176.dp, 172.dp)) { instrument(v, dye.onCloth, dye.cloth, b, t) }
                    }
                }
            } } })
        }
        rule.shot("sounds-instruments")
    }
}

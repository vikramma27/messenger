package app.relay

import android.app.Application
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.relay.ui.Attach
import app.relay.ui.reading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowMediaExtractor
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource

/** How long a sound is: from the first reader, else from the second, else unknown; and the reader is given back whatever happens. */
@RunWith(RobolectricTestRunner::class)
class LengthsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private fun sound(name: String) = Uri.parse("content://sounds/$name")

    @Test fun theFirstReaderKnows() {
        val u = sound("one"); ShadowMediaMetadataRetriever.addMetadata(DataSource.toDataSource(app, u), MediaMetadataRetriever.METADATA_KEY_DURATION, "40000")
        assertEquals(40_000L, Attach.soundLength(app, u))
    }
    @Test fun theSecondIsAskedWhenTheFirstKnowsNothing() {
        val u = sound("two"); val f = MediaFormat.createAudioFormat("audio/raw", 16_000, 1).apply { setLong(MediaFormat.KEY_DURATION, 40_000_000) }
        ShadowMediaExtractor.addTrack(DataSource.toDataSource(app, u, null), f, ByteArray(8)); assertEquals(40_000L, Attach.soundLength(app, u))
    }
    @Test fun nobodyKnows() { assertEquals(0L, Attach.soundLength(app, sound("three"))) }
    @Test fun anErrorInsideComesOutAsItIs() {
        val x = runCatching { reading<Unit> { error("damaged") } }.exceptionOrNull(); assertTrue("$x", x is IllegalStateException && x.message == "damaged"); assertEquals(5, reading { 5 })
    }
}

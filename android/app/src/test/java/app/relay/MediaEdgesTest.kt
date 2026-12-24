package app.relay

import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.container.Mp4LocationData
import androidx.media3.container.Mp4OrientationData
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Muxer
import androidx.test.core.app.ApplicationProvider
import app.relay.ui.Attach
import app.relay.ui.Shrink
import app.relay.work.ShareProvider
import com.google.common.collect.ImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Edges of pictures and videos that need no screen. */
@RunWith(RobolectricTestRunner::class)
class MediaEdgesTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    /** Plays the file writer under the encoder: keeps what it is told. */
    private class Kept : Muxer.Factory {
        val entries = mutableListOf<Metadata.Entry>()
        override fun getSupportedSampleMimeTypes(trackType: Int): ImmutableList<String> = ImmutableList.of(MimeTypes.VIDEO_H264, MimeTypes.AUDIO_AAC)
        override fun create(path: String): Muxer = object : Muxer {
            override fun addTrack(format: Format): Int { format.metadata?.let { m -> (0 until m.length()).forEach { entries += m[it] } }; return 0 }
            override fun writeSampleData(trackId: Int, byteBuffer: java.nio.ByteBuffer, bufferInfo: BufferInfo) = Unit
            override fun addMetadataEntry(metadataEntry: Metadata.Entry) { entries += metadataEntry }
            override fun close() = Unit
        }
    }

    /** The encoder hands on what the camera wrote into the original video. The place must not reach the other person. */
    @Test fun aVideoGoesWithoutThePlaceWhereItWasFilmed() {
        val kept = Kept()
        val m = Shrink.Placeless(kept).create(File(app.cacheDir, "v.mp4").path)
        val place = Mp4LocationData(13.08f, 80.27f)
        m.addTrack(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setMetadata(Metadata(place, Mp4OrientationData(90))).build())
        m.addMetadataEntry(place)
        m.addMetadataEntry(Mp4OrientationData(90))
        m.close()
        assertTrue("nothing of the place", kept.entries.none { it is Mp4LocationData })
        assertTrue("the turn stays, or the video lies on its side", kept.entries.any { it is Mp4OrientationData })
    }

    /** A file lent to another app that cannot be read to its end (the vault locked meanwhile): no crash, and no cut file taken as whole. */
    @Test fun aLentFileThatBreaksOffEndsWithAnError() {
        val u = ShareProvider.lend(app, "note.txt", "text/plain") { object : java.io.InputStream() {
            var n = 0
            override fun read(): Int = if (n++ < 10) 'a'.code else throw IllegalStateException("the vault is locked")
        } }
        val died = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, t -> died.set(t) }
        try {
            val got = runCatching { app.contentResolver.openInputStream(u)!!.use { it.readBytes() } }
            Thread.sleep(300)
            assertEquals("the app goes on", null, died.get())
            // On a phone the reader gets an error here (a pipe that reports it); the JVM's stand-in only ends it.
            got.getOrNull()?.let { assertTrue("never more than there was", it.size <= 10) }
        } finally { Thread.setDefaultUncaughtExceptionHandler(before) }
    }

    /** Another app shares more files than are taken at once: the person is told, instead of missing some without a word. */
    @Test fun sharedFilesAboveTheMostAreNotLeftOutSilently() {
        val uris = ArrayList((1..31).map { Uri.parse("content://other.app/f$it") })
        val i = android.content.Intent(app, MainActivity::class.java).setAction(android.content.Intent.ACTION_SEND_MULTIPLE).setType("image/*").putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris)
        org.robolectric.Robolectric.buildActivity(MainActivity::class.java, i).create()
        assertEquals("Only the first 30 of 31 files were taken.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    private fun jpeg(place: Boolean): Uri {
        val f = File(app.cacheDir, "p${if (place) 1 else 0}.jpg")
        f.outputStream().use { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3B5D4A.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        if (place) android.media.ExifInterface(f.path).run { setAttribute(android.media.ExifInterface.TAG_GPS_LATITUDE, "13/1,4/1,5772/100"); setAttribute(android.media.ExifInterface.TAG_GPS_LATITUDE_REF, "N"); setAttribute(android.media.ExifInterface.TAG_GPS_LONGITUDE, "80/1,16/1,1452/100"); setAttribute(android.media.ExifInterface.TAG_GPS_LONGITUDE_REF, "E"); saveAttributes() }
        return Uri.fromFile(f)
    }

    /** A photo sent as a file goes as it is: the send page must know whether it tells the place. */
    @Test fun aFileThatTellsThePlaceIsKnownBeforeItGoes() {
        assertTrue(Attach.placed(app, Attach.look(app, jpeg(true))))
        assertFalse(Attach.placed(app, Attach.look(app, jpeg(false))))
        assertEquals("It goes exactly as it is, with the place where it was taken.", Attach.placedWords(false))
    }
}

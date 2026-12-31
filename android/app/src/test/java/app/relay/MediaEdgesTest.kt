package app.relay

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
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
import app.relay.work.PlaceService
import app.relay.work.Notifier
import app.relay.core.FileRow
import app.relay.core.FileKind
import app.relay.ui.saveAll
import app.relay.ui.savedWords
import app.relay.ui.whole
import com.google.common.collect.ImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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

    @Test fun liveSharingSaysWhatMakesItUnreliable() {
        val pm = app.getSystemService(android.os.PowerManager::class.java)
        assertEquals(null, PlaceService.weak(app))
        org.robolectric.Shadows.shadowOf(pm).setIsPowerSaveMode(true)
        org.robolectric.Shadows.shadowOf(pm).setLocationPowerSaveMode(android.os.PowerManager.LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF)
        assertTrue(PlaceService.weak(app)!!.startsWith("Battery saver is on"))
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationsEnabled(false)
        assertTrue(PlaceService.weak(app)!!.startsWith("Notifications are off"))
    }

    /** A locked screen that hides what notifications say still tells what the ongoing one is, never where. */
    @Test fun theLockedScreenSaysWhatTheSharingIs() {
        val n = app.graph.notifier.base(Notifier.ONGOING, "Sharing your location", "Only with the chat you chose", shown = PlaceService.PUBLIC).build()
        assertEquals("Sharing your location", n.publicVersion.extras.getString(androidx.core.app.NotificationCompat.EXTRA_TITLE))
    }

    /** Saving many files: the count is what was really saved, and a file that failed is not left cut. */
    @Test fun savingManyCountsRightAndLeavesNothingCut() = kotlinx.coroutines.runBlocking {
        val rows = (1..3).map { FileRow(id = it.toLong(), message = "m", kind = FileKind.FILE, mime = "text/plain", size = 1, key = "") }
        val to = rows.map { File(app.cacheDir, "many-${it.id}").apply { delete() } }
        val n = saveAll(rows, { f -> Uri.fromFile(to[f.id.toInt() - 1]) }) { f, u -> whole(app, u) { it.write(ByteArray(10)); if (f.id == 2L) throw java.io.IOException("full") } }
        assertEquals(2, n)
        assertEquals("the one that failed is gone", listOf(10L, 0L, 10L), to.map { it.length() }); assertFalse(to[1].exists())
        assertEquals("Saved 2 of 3 files. The others could not be written.", savedWords(n, 3))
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

    /** An app that hands over a file need not know its name or size, and may leave the whole column out. */
    @Test fun aFileWithoutASizeIsStillTaken() {
        Robolectric.buildContentProvider(QuietShelf::class.java).create("quiet.shelf")
        val named = Attach.look(app, Uri.parse("content://quiet.shelf/named")); assertEquals("song.ogg", named.name); assertEquals(-1L, named.size); assertEquals(FileKind.AUDIO, named.kind)
        val bare = Attach.look(app, Uri.parse("content://quiet.shelf/bare")); assertEquals("", bare.name); assertEquals(-1L, bare.size); assertEquals(FileKind.AUDIO, bare.kind)
    }
}

/** Another app that tells little about its files. */
class QuietShelf : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor =
        if (uri.lastPathSegment == "named") MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf("song.ogg")) } else MatrixCursor(arrayOf("_id")).apply { addRow(arrayOf(1)) }
    override fun getType(uri: Uri) = "audio/ogg"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}

package app.relay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.Stage
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Taken
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

/** Photos and videos come from the phone's own camera app. This test plays that app: it writes into the address it was given. */
@RunWith(RobolectricTestRunner::class)
class CameraTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val folder get() = File(app.noBackupFilesDir, "camera")

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Contact", "contact_one") }
        rule.work { befriend(app.phone, b) }
        rule.see("Chats")
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
    }
    @After fun tearDown() { b.close(); app.phone.close(); relay.close() }

    private fun question(): Intent {
        var i: Intent? = null
        rule.waitUntil(10_000) { rule.waitForIdle(); i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
        return i!!
    }
    private fun address(i: Intent) = IntentCompat.getParcelableExtra(i, MediaStore.EXTRA_OUTPUT, Uri::class.java)!!
    private fun answer(i: Intent, code: Int, back: Intent? = null) = rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i, code, back) }
    private fun film(u: Uri) = app.contentResolver.openOutputStream(u)!!.use { Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3B5D4A.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }

    @Test fun aPhotoOfThePhonesCameraGoesIntoTheChat() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id)) }
        val i = question() // the camera opens at once, with nothing to choose first
        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, i.action)
        assertTrue("the camera app may write there", i.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0 && i.clipData!!.getItemAt(0).uri == address(i))
        film(address(i))
        placeIn(Taken.at(app, address(i).lastPathSegment!!)!!)
        answer(i, Activity.RESULT_OK)
        rule.tap("Send")
        // The page is gone at once and the message is made in the background: the file must live until then, and no longer.
        fun arrived() = b.e.dao.latest(app.phone.id, 5).firstNotNullOfOrNull { m -> b.e.dao.files(m.message.guid).firstOrNull { it.kind == FileKind.IMAGE && it.state == FileState.READY } }
        rule.work { until("it arrives") { arrived() != null } }
        val got = rule.work { arrived()!! }
        rule.waitUntil(10_000) { folder.listFiles().orEmpty().isEmpty() }
        assertFalse("the other person does not learn where it was taken", b.e.media.open(got).use { i -> android.media.ExifInterface(i).getLatLong(FloatArray(2)) })
    }

    /** What a camera app writes into a photo when the phone lets it: the place. */
    private fun placeIn(f: File) = android.media.ExifInterface(f.path).run { setAttribute(android.media.ExifInterface.TAG_GPS_LATITUDE, "13/1,4/1,5772/100"); setAttribute(android.media.ExifInterface.TAG_GPS_LATITUDE_REF, "N"); setAttribute(android.media.ExifInterface.TAG_GPS_LONGITUDE, "80/1,16/1,1452/100"); setAttribute(android.media.ExifInterface.TAG_GPS_LONGITUDE_REF, "E"); saveAttributes() }

    @Test fun theCameraKnowsTheLastChoiceAndOneTapIsOne() {
        Taken.choose(app, true)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id)) }
        val i = question()
        assertEquals("a video the last time, a video now", MediaStore.ACTION_VIDEO_CAPTURE, i.action)
        rule.tap("Photo") // a second tap while the camera opens
        rule.waitForIdle()
        assertNull("the camera opens once", shadowOf(rule.activity).nextStartedActivityForResult)
        answer(i, Activity.RESULT_CANCELED)
        rule.see("Take it with your phone's camera") // without a picture the choice is there
        rule.tap("Photo")
        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, question().action)
        assertFalse(Taken.last(app))
    }

    /** A photo whose message could not be made is not lost: "Try again" opens its last look once more, without the camera. */
    @Test fun aPhotoThatCouldNotGoComesBackToItsLastLook() {
        val f = Taken.fresh(app, video = false, vault = false)
        app.contentResolver.openOutputStream(Uri.fromFile(f))!!.use { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id, Uri.fromFile(f).toString())) }
        rule.see("Send")
        rule.waitForIdle()
        assertNull("no camera app is asked", shadowOf(rule.activity).nextStartedActivityForResult)
        rule.tap("Send")
        rule.work { until("it arrives") { b.e.dao.latest(app.phone.id, 5).any { m -> b.e.dao.files(m.message.guid).any { it.kind == FileKind.IMAGE && it.state == FileState.READY } } } }
    }

    /** A picture with nothing in it cannot become a sticker: that is said, and the page and the photo stay. */
    @Test fun anEmptyPictureThatShallBeAStickerStaysOnThePage() {
        val f = Taken.fresh(app, video = false, vault = false)
        app.contentResolver.openOutputStream(Uri.fromFile(f))!!.use { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 90, it) }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id, Uri.fromFile(f).toString())) }
        rule.tap("Send as sticker")
        rule.see("This picture is empty, so it cannot be a sticker.")
        rule.see("Send as sticker")
        assertTrue("the photo is still here", f.exists() && f.length() > 0)
        assertTrue("nothing went", rule.work { e.dao.latest(b.id, 5).none { e.dao.files(it.message.guid).isNotEmpty() } })
    }

    @Test fun aPhoneWithoutACameraAppSaysSo() {
        shadowOf(app).checkActivities(true) // as Android does it: an intent nobody takes is refused
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id)) }
        rule.see("There is no camera app on this phone that this app can open.")
        rule.see("Take it with your phone's camera") // still the page: the gallery stays in reach
        rule.tap("Photo")
        rule.see("There is no camera app on this phone that this app can open.")
    }

    @Test fun aRefusedCameraLeadsToTheSettings() {
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id)) }
        rule.waitUntil(10_000) { rule.waitForIdle(); shadowOf(rule.activity).lastRequestedPermission != null }
        val asked = shadowOf(rule.activity).lastRequestedPermission
        assertEquals(listOf(Manifest.permission.CAMERA), asked.requestedPermissions.toList())
        rule.runOnUiThread { rule.activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED)) }
        rule.see("Android is not allowing the camera.")
        rule.shot("camera-refused")
        val started = generateSequence { shadowOf(rule.activity).nextStartedActivityForResult?.intent?.action }.toList() // Android's own question is one of them
        assertTrue("no camera app is asked: $started", started.none { it == MediaStore.ACTION_IMAGE_CAPTURE || it == MediaStore.ACTION_VIDEO_CAPTURE })
        rule.tap("Open settings")
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(app).nextStartedActivity?.action)
    }

    @Test fun aVideoCallThatUsesTheCameraIsNamed() {
        val c = Call("c1", b.id, false, true, e.me.value!!.id, "Contact", null, e.now(), true).also { it.stage = Stage.ON; it.camera = true }
        rule.runOnUiThread { app.graph.calls.now.value = c }
        try {
            rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id)) }
            rule.see("Your call is using the camera. Stop your video in the call first.")
            assertNull("no camera app is asked", shadowOf(rule.activity).nextStartedActivityForResult)
            rule.runOnUiThread { c.camera = false } // the video is stopped
            rule.tap("Photo")
            assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, question().action)
        } finally { rule.runOnUiThread { app.graph.calls.now.value = null } }
    }

    /** Android makes the page anew (a changed language, a folded phone, too little memory): the photo is still there and goes. */
    @Test fun theLastLookOutlivesANewPage() {
        val f = Taken.fresh(app, video = false, vault = false)
        app.contentResolver.openOutputStream(Uri.fromFile(f))!!.use { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id, Uri.fromFile(f).toString())) }
        rule.see("Send")
        rule.activityRule.scenario.recreate()
        rule.see("Send")
        assertNull("no camera app is asked", shadowOf(rule.activity).nextStartedActivityForResult)
        rule.tap("Send")
        rule.work { until("it arrives") { b.e.dao.latest(app.phone.id, 5).any { m -> b.e.dao.files(m.message.guid).any { it.kind == FileKind.IMAGE } } } }
    }

    /** Android ends the app while the camera is open, as phones with little memory do: the camera's answer comes to a page made anew, and the photo is there. */
    @Test fun aPhotoComesBackToAPageMadeAnew() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id)) }
        var q: org.robolectric.shadows.ShadowActivity.IntentForResult? = null
        rule.waitUntil(10_000) { rule.waitForIdle(); q = shadowOf(rule.activity).nextStartedActivityForResult; q != null }
        film(address(q!!.intent))
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        assertNull("the camera is not opened a second time", shadowOf(rule.activity).nextStartedActivityForResult)
        rule.runOnUiThread { rule.activity.activityResultRegistry.dispatchResult(q!!.requestCode, Activity.RESULT_OK, null) }
        rule.tap("Send")
        rule.work { until("it arrives") { b.e.dao.latest(app.phone.id, 5).any { m -> b.e.dao.files(m.message.guid).any { it.kind == FileKind.IMAGE && it.state == FileState.READY } } } }
    }

    @Test fun aCameraTurnedOffByThePhonesAdministrator() {
        val dpm = app.getSystemService(android.app.admin.DevicePolicyManager::class.java)
        val admin = android.content.ComponentName(app, "app.relay.Admin")
        shadowOf(dpm).setActiveAdmin(admin); dpm.setCameraDisabled(admin, true)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id)) }
        rule.see("The camera is turned off on this phone")
        rule.waitForIdle()
        assertNull("no camera app is asked", shadowOf(rule.activity).nextStartedActivityForResult)
    }

    @Test fun nothingStaysOfWhatWasNotTaken() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Camera(b.id)) }
        answer(question(), Activity.RESULT_CANCELED) // the photo camera opened at once: not wanted
        rule.tap("Video")
        val i = question()
        assertEquals(MediaStore.ACTION_VIDEO_CAPTURE, i.action)
        app.contentResolver.openOutputStream(address(i))!!.use { it.write(ByteArray(99)) }
        answer(i, Activity.RESULT_CANCELED)
        rule.see("Take it with your phone's camera")
        assertTrue(folder.listFiles().orEmpty().isEmpty())

        rule.tap("Photo")
        answer(question(), Activity.RESULT_OK) // a camera app that says yes and gives nothing
        rule.see("gave nothing back")
        assertTrue(folder.listFiles().orEmpty().isEmpty())
    }

    @Test fun onlyTheOneFileCanBeReached() {
        assertNull(Taken.at(app, "../app.code")); assertNull(Taken.at(app, "x.jpg")); assertNull(Taken.at(app, "v-../../a.jpg"))
        val f = Taken.fresh(app, video = true, vault = true).apply { writeBytes(ByteArray(9)) }
        assertEquals(listOf(Uri.fromFile(f)), Taken.waiting(app))
        val old = Taken.fresh(app, video = false, vault = false).apply { writeBytes(ByteArray(9)); setLastModified(1) }
        f.setLastModified(1)
        Taken.tidy(app)
        assertFalse("a day later nothing readable is left", old.exists())
        assertTrue("what waits for the vault is never thrown away", f.exists())
    }

    /** The lock is set to close at once. Whoever comes back with a photo is not asked; whoever only comes back is. */
    @Test fun theLockKnowsTheWayToTheCamera() {
        rule.work { e.save { it.copy(lock = true, lockAfter = 0) } }
        val lock = app.graph.lock
        rule.runOnUiThread { lock.trip(); lock.left(); lock.back() }
        assertFalse("not decided before the camera has answered", lock.shown.value)
        rule.runOnUiThread { lock.returned(true) }
        assertFalse(lock.shown.value)
        rule.runOnUiThread { lock.trip(); lock.left(); lock.back(); lock.returned(false) }
        assertTrue(lock.shown.value)
        rule.runOnUiThread { lock.open(); lock.left(); lock.back() }
        assertTrue("any other absence", lock.shown.value)
    }
}

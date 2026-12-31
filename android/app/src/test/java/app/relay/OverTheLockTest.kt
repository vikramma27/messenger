package app.relay

import android.view.WindowManager.LayoutParams
import androidx.activity.ComponentActivity
import app.relay.ui.overTheLock
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A call and a wake-up light the screen. Android 8.0 rang, and the screen stayed dark: it does not know the newer words. */
@RunWith(RobolectricTestRunner::class)
class OverTheLockTest {
    @Config(sdk = [26]) @Test fun android8LightsTheScreenToo() {
        val a = Robolectric.buildActivity(ComponentActivity::class.java).create().get(); val both = LayoutParams.FLAG_SHOW_WHEN_LOCKED or LayoutParams.FLAG_TURN_SCREEN_ON
        assertEquals(0, a.window.attributes.flags and both); a.overTheLock(); assertEquals(both, a.window.attributes.flags and both)
    }
}

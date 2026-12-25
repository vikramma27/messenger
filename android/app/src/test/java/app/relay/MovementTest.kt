package app.relay

import android.provider.Settings.Global
import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Ui
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Android's own switch for less movement, turned while the app waits in the background: it counts at once when the app is back. */
@RunWith(RobolectricTestRunner::class)
class MovementTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var still = false
    private fun set(x: Float) = Global.putFloat(rule.activity.contentResolver, Global.ANIMATOR_DURATION_SCALE, x)
    /** Out to Android's settings and back. */
    private fun away(x: Float) { rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); set(x); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle() }

    @Test fun movementTurnedOffInAndroidStopsHereToo() {
        set(1f)
        rule.setContent { AppTheme(Theme.LIGHT, 1f, false) { val s = Ui.still; SideEffect { still = s } } }
        rule.waitForIdle(); assertFalse(still)
        away(0f); assertTrue("still", still)
        away(1f); assertFalse("and it moves again", still)
    }
}

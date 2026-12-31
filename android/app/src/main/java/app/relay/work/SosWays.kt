package app.relay.work

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.KeyEvent
import android.view.View
import android.widget.RemoteViews
import app.relay.App
import app.relay.MainActivity
import app.relay.R
import app.relay.graph
import kotlinx.coroutines.launch

/** The tile in the quick settings. It works on the locked phone and shows no name there. After a restart the phone has to be unlocked once: before that no app can read its data. */
class SosTile : TileService() {
    private fun open() = (applicationContext as App).begin()

    override fun onStartListening() {
        val t = qsTile ?: return
        val r = if (open()) Sos.now.value else null
        t.label = NAME
        t.state = if (r != null && (r.counts || r.out && !r.test)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        val says = when { !open() -> "Unlock the phone once"; r != null && r.counts -> "Goes out"; r != null && r.out && !r.test -> if (Sos.reached.value > 0) "Sent" else "Waits"; Sos.setup.value == null || Sos.ready -> "Tap to send"; else -> "Set it up" }
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = says
        t.contentDescription = "$NAME, $says"
        t.updateTile()
    }

    override fun onClick() {
        if (!open()) return
        graph.scope.launch { if (!Sos.press(this@SosTile)) { if (isLocked) unlockAndRun(::setUp) else setUp() } }
    }

    private fun setUp() {
        val i = graph.notifier.intent("sos")
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)) else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
    }

    companion object {
        const val NAME = "Silent SOS"
        fun refresh(c: Context) { runCatching { requestListeningState(c, ComponentName(c, SosTile::class.java)) } }
    }
}

/** The widget for the home screen. Its presses go to [SosReceiver]; this part only draws. */
class SosWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { (c.applicationContext as App).let { if (it.begin()) m.updateAppWidget(ids, views(c)) } }

    companion object {
        fun refresh(c: Context) { runCatching { AppWidgetManager.getInstance(c)?.updateAppWidget(ComponentName(c, SosWidget::class.java), views(c)) } }

        internal fun views(c: Context): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.sos_widget); val r = Sos.now.value?.takeIf { it.counts || it.out && !it.test }
            val says = when { r == null -> if (Sos.setup.value == null || Sos.ready) "Tap to send" else "Tap to set it up"; r.counts -> "Goes out in ten seconds"; else -> Sos.says(r, Sos.reached.value).first }
            v.setTextViewText(R.id.sos_says, says)
            v.setViewVisibility(R.id.sos_back, if (r?.counts == true) View.VISIBLE else View.GONE)
            v.setOnClickPendingIntent(R.id.sos_back, Sos.order(c, SosReceiver.BACK))
            // While it runs, a touch leads to its page; not set up, to the setup.
            v.setOnClickPendingIntent(R.id.sos_press, if (r?.out == true || Sos.setup.value != null && !Sos.ready) c.graph.notifier.open("sos") else Sos.order(c, SosReceiver.PRESS))
            v.setContentDescription(R.id.sos_press, "${SosTile.NAME}, $says")
            return v
        }
    }
}

/**
 * Volume down, held for three seconds while the app is open. A short press makes the phone quieter by one step as always, only when the key is let go. Android
 * keeps the power button to itself, and gives the volume keys only to the app that is open.
 */
class SosKey(private val host: MainActivity) {
    private val main = Handler(Looper.getMainLooper())
    private var down = false; private var gone = false
    private val held = Runnable { gone = true; host.graph.scope.launch { Sos.press(host) } }

    fun take(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (e.action == KeyEvent.ACTION_DOWN) {
            if (!down) { if (!Sos.ready || Sos.setup.value?.volume != true || e.repeatCount > 0) return false; down = true; gone = false; main.postDelayed(held, HOLD) }
            return true
        }
        if (!down) return false
        val short = !gone; drop()
        if (short && !e.isCanceled) host.getSystemService(AudioManager::class.java).adjustSuggestedStreamVolume(AudioManager.ADJUST_LOWER, host.volumeControlStream, AudioManager.FLAG_SHOW_UI)
        return true
    }
    /** Something else is in front: it no longer counts as held. */
    fun drop() { main.removeCallbacks(held); down = false }
    companion object { const val HOLD = 3_000L }
}

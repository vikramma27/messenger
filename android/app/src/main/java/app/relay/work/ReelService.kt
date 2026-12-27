package app.relay.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.relay.R
import app.relay.core.Preview
import app.relay.graph
import app.relay.record.Listen
import app.relay.ui.Looks
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/** Keeps a recorded call playing with the screen off and outside the app: Android's media controls and the buttons of headphones. Ends itself when nothing plays, and after ten minutes of pause. */
class ReelService : Service() {
    private var session: MediaSession? = null
    private var watch: Job? = null
    private val listen get() = graph.tape.listen
    private var title = SOUND
    /** The colour of the chat, as long as its name may be said; else the app's own. */
    private var dye = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        val m = getSystemService(NotificationManager::class.java)
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "Recordings", NotificationManager.IMPORTANCE_LOW).apply { description = "While a recorded call is played"; setShowBadge(false) })
        session = MediaSession(this, "recording").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { listen.now.value?.play?.play() }
                override fun onPause() { listen.now.value?.play?.let { it.hushed = false; it.pause() } }
                override fun onStop() = listen.close()
                override fun onSeekTo(pos: Long) { listen.now.value?.play?.seek(pos) }
                override fun onFastForward() { listen.now.value?.play?.skip(10_000) }
                override fun onRewind() { listen.now.value?.play?.skip(-10_000) }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val o = listen.now.value
        when (intent?.action) { PLAY -> o?.play?.play(); PAUSE -> o?.play?.let { it.hushed = false; it.pause() }; STOP -> listen.close() }
        val n = listen.now.value
        try {
            ServiceCompat.startForeground(this, ID, note(n), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
        } catch (_: Exception) { end(); return START_NOT_STICKY }
        if (n == null) { end(); return START_NOT_STICKY }
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        if (watch == null) watch = graph.scope.launch {
            // The name of a hidden chat stays inside the app, and every name does when notifications show nothing.
            combine(listen.now.flatMapLatest { x -> if (x == null) flowOf(null) else snapshotFlow { Triple(x, x.play.playing, x.play.speed) } }, graph.engine.settings, graph.engine.dao.seenFlow()) { t, set, chats ->
                t?.let { (x, _, _) -> title = if (set.preview == Preview.NOTHING || chats.any { it.id == x.r.chat && it.hidden }) SOUND else x.r.name.ifEmpty { x.r.title }; dye = if (title == SOUND) 0 else Looks.of(graph.engine.dao.looksFlow().first()).dye(x.r.chat) }; t
            }.collectLatest { t ->
                if (t == null) return@collectLatest end()
                show(t.first)
                if (!t.second) { delay(10 * 60_000L); listen.close() } else while (true) { delay(5_000); state(t.first) } // jumps and left-out silence
            }
        }
        return START_NOT_STICKY
    }

    private fun state(o: Listen.Open) {
        val p = o.play
        val can = PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or (if (p.playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY)
        session?.setPlaybackState(PlaybackState.Builder().setActions(can).setState(if (p.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, p.at, if (p.playing) p.speed else 0f, SystemClock.elapsedRealtime()).build())
    }
    private fun show(o: Listen.Open) {
        session?.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, SOUND).putLong(MediaMetadata.METADATA_KEY_DURATION, o.r.millis).build())
        state(o)
        runCatching { getSystemService(NotificationManager::class.java).notify(ID, note(o)) }
    }

    private fun note(o: Listen.Open?): Notification {
        fun intent(what: String) = PendingIntent.getService(this, what.hashCode(), Intent(this, ReelService::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE)
        if (o == null) return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.mark).setColor(Notifier.COLOR).setContentTitle(title).setShowWhen(false).setVisibility(Notification.VISIBILITY_PRIVATE).build()
        val plays = o.play.playing
        val all = listOf(if (plays) Press("Pause", intent(PAUSE), icon = R.drawable.ic_pause) else Press("Play", intent(PLAY), icon = R.drawable.ic_play_arrow), Press("Stop", intent(STOP), icon = R.drawable.ic_stop))
        return Woven(this, CHANNEL).of(dye).sign(R.drawable.ic_record).setContentTitle(title).setContentText(if (plays) SOUND else "$SOUND · paused").plays(all)
            .setShowWhen(false).setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_TRANSPORT).setOngoing(plays).setDeleteIntent(intent(STOP))
            .setContentIntent(PendingIntent.getActivity(this, 77, graph.notifier.intent("recording/${o.r.id}"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1)).build()
    }

    private fun end() { watch?.cancel(); watch = null; ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }

    override fun onDestroy() { running = false; watch?.cancel(); session?.release(); session = null; super.onDestroy() }

    companion object {
        const val ID = 17
        private const val CHANNEL = "recordings"
        private const val SOUND = "Recorded call"
        const val PLAY = "play"; const val PAUSE = "pause"; const val STOP = "stop"
        @Volatile var running = false
            private set
        fun follow(c: Context) { if (!running) runCatching { ContextCompat.startForegroundService(c, Intent(c, ReelService::class.java)) } }
    }
}

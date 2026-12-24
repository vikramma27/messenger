package app.relay.work

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.relay.R
import app.relay.graph
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps a voice message playing with the screen off and outside the app: a media notification with pause, next and stop, and the
 * buttons of headphones. It ends itself when nothing plays, and after ten minutes of pause.
 */
class VoiceService : Service() {
    private var session: MediaSession? = null
    private var watch: Job? = null
    private var idle: Job? = null
    private val voice get() = graph.voice

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        val m = getSystemService(android.app.NotificationManager::class.java)
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(android.app.NotificationChannel(CHANNEL, "Voice messages", android.app.NotificationManager.IMPORTANCE_LOW).apply { description = "While a voice message plays"; setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PRIVATE })
        session = MediaSession(this, "voice").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = voice.resume()
                override fun onPause() = voice.pause()
                override fun onSkipToNext() = voice.skip()
                override fun onStop() = voice.stop()
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) { PLAY -> voice.resume(); PAUSE -> voice.pause(); NEXT -> voice.skip(); STOP -> voice.stop() }
        val n = voice.now.value
        if (n == null) { end(); return START_NOT_STICKY }
        try {
            ServiceCompat.startForeground(this, ID, note(n), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
        } catch (_: Exception) { end(); return START_NOT_STICKY }
        if (watch == null) watch = graph.scope.launch {
            // The system moves the position itself while it plays; a new notification only when something else changes.
            voice.now.map { it?.let { x -> Shown(x.file.id, x.name, x.playing, x.more, x.speed, x.ear, if (x.playing) -1L else x.at / 1000) } }.distinctUntilChanged().collect { s ->
                val x = voice.now.value
                if (s == null || x == null) return@collect end()
                show(x)
                idle?.cancel()
                if (!x.playing) idle = launch { delay(10 * 60_000L); voice.stop() } // paused and forgotten: give the phone its rest
            }
        }
        return START_NOT_STICKY
    }

    private data class Shown(val id: Long, val name: String, val playing: Boolean, val more: Boolean, val speed: Float, val ear: Boolean, val second: Long)

    private fun show(n: app.relay.ui.Voice.Now) {
        val s = session ?: return
        s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, n.name).putString(MediaMetadata.METADATA_KEY_ARTIST, "Voice message").putLong(MediaMetadata.METADATA_KEY_DURATION, n.file.millis).build())
        val can = PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO or (if (n.playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY) or (if (n.more) PlaybackState.ACTION_SKIP_TO_NEXT else 0L)
        s.setPlaybackState(PlaybackState.Builder().setActions(can).setState(if (n.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, n.at, if (n.playing) n.speed else 0f, SystemClock.elapsedRealtime()).build())
        runCatching { getSystemService(android.app.NotificationManager::class.java).notify(ID, note(n)) }
    }

    private fun note(n: app.relay.ui.Voice.Now): Notification {
        val s = session
        fun act(icon: Int, title: String, what: String) = Notification.Action.Builder(Icon.createWithResource(this, icon), title, PendingIntent.getService(this, what.hashCode(), Intent(this, VoiceService::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE)).build()
        val open = graph.notifier.base(Notifier.ONGOING, n.name, "Voice message", chat = n.chat).build().contentIntent // the same way into the chat as every other notification
        val all = listOfNotNull(if (n.playing) act(R.drawable.ic_pause, "Pause", PAUSE) else act(R.drawable.ic_play_arrow, "Play", PLAY), if (n.more) act(R.drawable.ic_skip_next, "Next", NEXT) else null, act(R.drawable.ic_stop, "Stop", STOP))
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.mark).setColor(Notifier.COLOR).setContentTitle(n.name).setContentText(if (n.playing) "Voice message" else "Voice message · paused")
            .setContentIntent(open).setOngoing(n.playing).setShowWhen(false).setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_TRANSPORT)
            .setDeleteIntent(PendingIntent.getService(this, STOP.hashCode(), Intent(this, VoiceService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE))
            .apply { all.forEach { addAction(it) } }
            .setStyle(Notification.MediaStyle().setMediaSession(s?.sessionToken).setShowActionsInCompactView(*all.indices.toList().toIntArray()))
            .build()
    }

    private fun end() {
        watch?.cancel(); watch = null
        idle?.cancel(); idle = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        watch?.cancel(); idle?.cancel()
        session?.release(); session = null
        super.onDestroy()
    }

    companion object {
        const val ID = 16
        private const val CHANNEL = "voice"
        const val PLAY = "play"; const val PAUSE = "pause"; const val NEXT = "next"; const val STOP = "stop"
        @Volatile var running = false
            private set

        /** Called when something starts to play. Starting it again while it runs is not needed. */
        fun follow(c: Context) {
            if (running) return
            runCatching { ContextCompat.startForegroundService(c, Intent(c, VoiceService::class.java)) }
        }
    }
}

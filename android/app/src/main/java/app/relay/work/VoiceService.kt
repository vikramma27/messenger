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
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.relay.R
import app.relay.core.Preview
import app.relay.graph
import app.relay.ui.Day
import app.relay.ui.Looks
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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
                override fun onSeekTo(pos: Long) = voice.to(pos)
                override fun onStop() = voice.stop()
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) { PLAY -> voice.resume(); PAUSE -> voice.pause(); NEXT -> voice.skip(); STOP -> voice.stop() }
        val n = voice.now.value
        // Android ends an app whose service was asked for and never came to the front, also when the sound ended or failed meanwhile.
        try {
            ServiceCompat.startForeground(this, ID, if (n != null) note(n) else Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.mark).setContentTitle(SOUND).build(),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
        } catch (_: Exception) { end(); return START_NOT_STICKY }
        if (n == null) { end(); return START_NOT_STICKY }
        if (watch == null) watch = graph.scope.launch {
            // The system moves the position itself while it plays; a new notification only when something else changes.
            // The name of a hidden chat stays inside the app, and every name does when notifications show nothing.
            combine(voice.now, graph.engine.settings, graph.engine.dao.seenFlow()) { now, set, chats -> now?.let { x ->
                Shown(x.file.id, if (set.preview == Preview.NOTHING || chats.any { it.id == x.chat && it.hidden }) SOUND else x.name, x.playing, x.more, x.speed, x.ear, if (x.playing) -1L else x.at / 1000, x.jumps)
            } }.distinctUntilChanged().collect { s ->
                val looks = Looks.of(graph.engine.dao.looksFlow().first())
                val x = voice.now.value
                if (s == null || x == null) return@collect end()
                title = s.name
                dye = if (s.name == SOUND) 0 else looks.dye(x.chat)
                show(x)
                idle?.cancel()
                if (!x.playing) idle = launch { delay(10 * 60_000L); voice.stop() } // paused and forgotten: give the phone its rest
            }
        }
        return START_NOT_STICKY
    }

    /** What Android's media controls and the lock screen say; until it is known whether the name may stand there, no name. */
    private var title = SOUND
    /** The colour of the chat, as long as its name may be said; else the app's own. */
    private var dye = 0
    private var art: Pair<Int, Icon>? = null

    private data class Shown(val id: Long, val name: String, val playing: Boolean, val more: Boolean, val speed: Float, val ear: Boolean, val second: Long, val jumps: Int)

    private fun show(n: app.relay.ui.Voice.Now) {
        val s = session ?: return
        s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, "Voice message").putLong(MediaMetadata.METADATA_KEY_DURATION, n.file.millis).build())
        val can = PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO or (if (n.playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY) or (if (n.more) PlaybackState.ACTION_SKIP_TO_NEXT else 0L)
        s.setPlaybackState(PlaybackState.Builder().setActions(can).setState(if (n.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, n.at, if (n.playing) n.speed else 0f, SystemClock.elapsedRealtime()).build())
        runCatching { getSystemService(android.app.NotificationManager::class.java).notify(ID, note(n)) }
    }

    private fun note(n: app.relay.ui.Voice.Now): Notification {
        val s = session
        fun act(icon: Int, title: String, what: String) = Press(title, PendingIntent.getService(this, what.hashCode(), Intent(this, VoiceService::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE), icon = icon)
        val open = graph.notifier.open("chat/${n.chat}") // the same way into the chat as every other notification
        val all = listOfNotNull(if (n.playing) act(R.drawable.ic_pause, "Pause", PAUSE) else act(R.drawable.ic_play_arrow, "Play", PLAY), if (n.more) act(R.drawable.ic_skip_next, "Next", NEXT) else null, act(R.drawable.ic_stop, "Stop", STOP))
        val say = if (n.playing) "Voice message" else "Voice message · paused"
        // From Android 11 on the phone's own player shows what plays, for every app, and takes our picture and its colours. Below that, a picture would lie over the whole locked screen; there the content is the app's own.
        val picture = if (Build.VERSION.SDK_INT < 30) null else (art?.takeIf { it.first == dye } ?: (dye to Icon.createWithBitmap(Drawn.string(dye))).also { art = it }).second
        val own = if (Build.VERSION.SDK_INT >= 31) null else runCatching { Woven(this, CHANNEL).of(dye).sign(R.drawable.ic_mic).setContentTitle(title).setContentText(say).player(all) }.getOrNull()
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.mark).setColor(Day.dyes[dye].solid.toArgb()).setContentTitle(title).setContentText(say).setLargeIcon(picture)
            .setContentIntent(open).setOngoing(n.playing).setShowWhen(false).setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_TRANSPORT)
            .setDeleteIntent(PendingIntent.getService(this, STOP.hashCode(), Intent(this, VoiceService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE))
            .apply { all.forEach { addAction(Notification.Action.Builder(Icon.createWithResource(this@VoiceService, it.icon), it.word, it.go).build()) } }
            .setCustomContentView(own).setCustomBigContentView(own)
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
        private const val SOUND = "Voice message"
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

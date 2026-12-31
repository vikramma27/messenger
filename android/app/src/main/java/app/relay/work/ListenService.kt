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
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.relay.R
import app.relay.core.Preview
import app.relay.graph
import app.relay.ui.Looks
import app.relay.ui.trackName
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Keeps a listening room alive with the screen off and outside the app: Android's media controls and the buttons of headphones. What is pressed there counts for both. */
class ListenService : Service() {
    private var session: MediaSession? = null
    private var watch: Job? = null
    private val room get() = graph.room
    private var title = SOUND
    private var line = ""
    private var dye = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate(); running = true
        val m = getSystemService(NotificationManager::class.java)
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "Listening room", NotificationManager.IMPORTANCE_LOW).apply { description = "While you listen to music together"; setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PRIVATE })
        session = MediaSession(this, "room").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = room.play()
                override fun onPause() { room.pause() }
                override fun onSkipToNext() { room.next() }
                override fun onSkipToPrevious() { room.back() }
                override fun onSeekTo(pos: Long) { room.seek(pos) }
                override fun onStop() { room.leave() }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) { PLAY -> room.play(); PAUSE -> room.pause(); NEXT -> room.next(); LEAVE -> room.leave() }
        try { ServiceCompat.startForeground(this, ID, note(room.now.value), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0) } catch (_: Exception) { end(); return START_NOT_STICKY }
        if (room.now.value == null) { end(); return START_NOT_STICKY }
        if (watch == null) watch = graph.scope.launch {
            // The system moves the place itself while it plays. The name of a hidden chat and its music stay inside the app, as every name does when notifications show nothing.
            combine(room.now, graph.engine.settings, graph.engine.dao.seenFlow()) { n, set, chats -> n?.let { x ->
                val quiet = set.preview == Preview.NOTHING || chats.any { it.id == x.chat && it.hidden }
                Shown(x.chat, quiet, if (quiet) "" else trackName(x.file), x.state.playing, x.state.at, x.state.track, x.book.next(x.state) != null, x.file != null)
            } }.distinctUntilChanged().collect { s ->
                val x = room.now.value; if (s == null || x == null) return@collect end()
                title = if (s.quiet) SOUND else s.name; line = if (s.quiet) "" else graph.engine.tx { contact(s.chat)?.shown }.orEmpty()
                dye = if (s.quiet) 0 else Looks.of(graph.engine.dao.looksFlow().first()).dye(s.chat); show(x)
            }
        }
        return START_NOT_STICKY
    }
    private data class Shown(val chat: String, val quiet: Boolean, val name: String, val playing: Boolean, val pressed: Long, val track: String, val more: Boolean, val here: Boolean)

    private fun show(n: ListenPlay.Now) {
        val s = session ?: return; val long = n.book.track(n.state.track)?.millis ?: 0; val plays = n.state.playing
        s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, if (line.isEmpty()) SOUND else "With $line").putLong(MediaMetadata.METADATA_KEY_DURATION, long).build())
        val can = PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_PREVIOUS or (if (plays) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY) or (if (more(n)) PlaybackState.ACTION_SKIP_TO_NEXT else 0L)
        s.setPlaybackState(PlaybackState.Builder().setActions(can).setState(if (plays) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, n.state.placeAt(graph.engine.listens.clock(), long), if (plays) 1f else 0f, SystemClock.elapsedRealtime()).build())
        runCatching { getSystemService(NotificationManager::class.java).notify(ID, note(n)) }
    }
    private fun more(n: ListenPlay.Now) = n.book.next(n.state) != null

    private fun note(n: ListenPlay.Now?): Notification {
        fun intent(what: String) = PendingIntent.getService(this, what.hashCode(), Intent(this, ListenService::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE)
        if (n == null) return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.mark).setContentTitle(SOUND).setVisibility(Notification.VISIBILITY_PRIVATE).build()
        val plays = n.state.playing
        val all = listOfNotNull(if (plays) Press("Pause", intent(PAUSE), icon = R.drawable.ic_pause) else Press("Play", intent(PLAY), icon = R.drawable.ic_play_arrow), if (more(n)) Press("Next", intent(NEXT), icon = R.drawable.ic_skip_next) else null, Press("Leave", intent(LEAVE), icon = R.drawable.ic_stop))
        return Woven(this, CHANNEL).of(dye).sign(R.drawable.ic_headphones).setContentTitle(title).setContentText(listOf(if (line.isEmpty()) "" else "With $line", if (plays) "" else "Paused").filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { SOUND }).plays(all)
            .setShowWhen(false).setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_TRANSPORT).setOngoing(true).setContentIntent(graph.notifier.open("listen/${n.chat}"))
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(*all.indices.toList().toIntArray())).build()
    }

    private fun end() { watch?.cancel(); watch = null; ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }
    override fun onDestroy() { running = false; watch?.cancel(); session?.release(); session = null; super.onDestroy() }

    companion object {
        const val ID = 27
        private const val CHANNEL = "listen"
        private const val SOUND = "Listening room"
        const val PLAY = "play"; const val PAUSE = "pause"; const val NEXT = "next"; const val LEAVE = "leave"
        @Volatile var running = false
            private set
        fun follow(c: Context) { if (!running) runCatching { ContextCompat.startForegroundService(c, Intent(c, ListenService::class.java)) } }
    }
}

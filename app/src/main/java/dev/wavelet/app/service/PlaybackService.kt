package dev.wavelet.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.wavelet.app.MainActivity
import dev.wavelet.app.R
import dev.wavelet.app.loadBitmap
import dev.wavelet.app.web.NowPlaying
import dev.wavelet.app.web.PlayerEngine
import dev.wavelet.app.web.PlayerException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import androidx.media.app.NotificationCompat as MediaStyleCompat

/**
 * Keeps the process (and so the hidden WebView) alive while music plays, and exposes a
 * MediaSession so the lock screen, notification, headset buttons and TV remote media keys work.
 */
class PlaybackService : Service() {
    companion object {
        private const val TAG = "PlaybackService"
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 7
        private const val A_TOGGLE = "dev.wavelet.app.action.TOGGLE"
        private const val A_NEXT = "dev.wavelet.app.action.NEXT"
        private const val A_PREV = "dev.wavelet.app.action.PREV"
        private const val A_CLOSE = "dev.wavelet.app.action.CLOSE"

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, PlaybackService::class.java))
            } catch (e: Exception) {
                // Android 12+ refuses to start foreground services from the background. Harmless: we retry next time playback starts.
                Log.w(TAG, "could not start service", e)
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, PlaybackService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var session: MediaSessionCompat
    private var art: Bitmap? = null
    private var artUrl = ""
    private var lastMetaKey = ""
    private var lastNotifKey = ""
    private var cpu: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val letGo = Runnable { awake(false) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW).setName("Playback").build(),
        )
        session = MediaSessionCompat(this, "Wavelet").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = PlayerEngine.play()
                override fun onPause() = PlayerEngine.pause()
                override fun onSkipToNext() = PlayerEngine.next()
                override fun onSkipToPrevious() = PlayerEngine.prev()
                override fun onStop() = close()
                override fun onSeekTo(pos: Long) {
                    scope.launch {
                        try {
                            PlayerEngine.call("seek", JSONObject().put("ms", pos), 10_000)
                        } catch (e: PlayerException) {
                            Log.w(TAG, "seek failed", e)
                        }
                    }
                }
            })
            setSessionActivity(openApp())
            isActive = true
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(PlayerEngine.state.value), type)
        scope.launch {
            PlayerEngine.state.collect {
                update(it)
                keepAwake(it.playing || it.ad)
            }
        }
    }

    /**
     * With the screen off the phone may sleep the CPU and Wi-Fi, and the page's timers and the next
     * song's download stall with them: between two songs nothing else holds them. Held while music
     * plays and for a minute after it stops, so a pause or the gap between songs doesn't end it.
     */
    private fun keepAwake(on: Boolean) {
        handler.removeCallbacks(letGo)
        if (on) awake(true) else handler.postDelayed(letGo, 60_000)
    }

    private fun awake(on: Boolean) {
        try {
            if (on) {
                if (cpu == null) {
                    cpu = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wavelet:playback").apply { setReferenceCounted(false) }
                }
                if (wifi == null) {
                    @Suppress("DEPRECATION")
                    wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
                        ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "wavelet:playback")?.apply { setReferenceCounted(false) }
                }
                // Renewed with every update while playing; the time limit only matters if updates stop.
                cpu?.acquire(10 * 60_000L)
                if (wifi?.isHeld == false) wifi?.acquire()
            } else {
                if (cpu?.isHeld == true) cpu?.release()
                if (wifi?.isHeld == true) wifi?.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "wake lock", e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            A_TOGGLE -> PlayerEngine.toggle()
            A_NEXT -> PlayerEngine.next()
            A_PREV -> PlayerEngine.prev()
            A_CLOSE -> close()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(letGo)
        awake(false)
        scope.cancel()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private fun close() {
        PlayerEngine.pause()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun update(st: NowPlaying) {
        if (st.art != artUrl) {
            artUrl = st.art
            art = null
            if (st.art.isNotEmpty()) {
                val url = st.art
                scope.launch {
                    val b = loadBitmap(this@PlaybackService, url, 512)
                    if (artUrl == url) {
                        art = b
                        lastMetaKey = ""
                        lastNotifKey = ""
                        update(PlayerEngine.state.value)
                    }
                }
            }
        }
        val title = if (st.ad) "Advertisement" else st.title
        val metaKey = "$title|${st.artist}|${st.dur}|${art != null}"
        if (metaKey != lastMetaKey) {
            lastMetaKey = metaKey
            session.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, st.artist)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, st.album)
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, st.dur * 1000L)
                    .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art)
                    .build(),
            )
        }
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_STOP,
                )
                .setState(
                    if (st.playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    st.pos * 1000L,
                    if (st.playing) 1f else 0f,
                )
                .build(),
        )
        val notifKey = "$metaKey|${st.playing}"
        if (notifKey != lastNotifKey) {
            lastNotifKey = notifKey
            try {
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, build(st))
            } catch (e: SecurityException) {
                // Notifications not allowed (Android 13+ permission denied). Playback still works.
            }
        }
    }

    private fun build(st: NowPlaying): Notification {
        val playing = st.playing
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_wave)
            .setContentTitle(if (st.ad) "Advertisement" else st.title.ifEmpty { "Wavelet" })
            .setContentText(st.artist)
            .setLargeIcon(art)
            .setContentIntent(openApp())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(playing)
            .addAction(R.drawable.ic_prev, "Previous", action(A_PREV))
            .addAction(if (playing) R.drawable.ic_pause else R.drawable.ic_play, if (playing) "Pause" else "Play", action(A_TOGGLE))
            .addAction(R.drawable.ic_next, "Next", action(A_NEXT))
            .addAction(R.drawable.ic_close, "Close", action(A_CLOSE))
            .setStyle(MediaStyleCompat.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun action(a: String): PendingIntent = PendingIntent.getService(
        this, a.hashCode(), Intent(this, PlaybackService::class.java).setAction(a),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

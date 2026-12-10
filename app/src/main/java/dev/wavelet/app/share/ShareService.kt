package dev.wavelet.app.share

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.wavelet.app.MainActivity
import dev.wavelet.app.R
import dev.wavelet.app.pair.Lan
import dev.wavelet.app.web.NowPlaying
import dev.wavelet.app.web.PlayerEngine
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

/** What the phone is sending, and to whom. */
data class Sharing(val tv: Tv, val connected: Boolean)

/**
 * The phone's side of "Play on TV" (see Share.kt): records the sound the app itself plays and
 * sends it to the TV, with what is playing.
 *
 * Recording an app's sound is Android's "playback capture" (Android 10+). Android only allows it
 * with the user's yes to its "start recording or casting" question, with the microphone permission
 * (although no microphone is used), and inside a foreground service of the "media projection"
 * kind: hence this service. The recording is of this app's own sound only.
 *
 * While it runs the phone's media volume is muted, so the song is heard on the TV only. The
 * recording is taken before that volume is applied. Should a phone record silence because of the
 * mute after all, the mute is taken back (see [run]).
 */
class ShareService : Service() {
    companion object {
        private const val CHANNEL = "share"
        private const val NOTIFICATION_ID = 8
        private const val A_STOP = "dev.wavelet.app.action.SHARE_STOP"
        private const val X_CODE = "code"
        private const val X_DATA = "data"
        private const val X_HOST = "host"
        private const val X_NAME = "name"

        /** Null when nothing is being sent. */
        val state = MutableStateFlow<Sharing?>(null)
        /** Why sharing ended or couldn't start, for a toast. */
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

        val supported: Boolean get() = Build.VERSION.SDK_INT >= 29

        /** [code] and [data] are Android's answer to the "start recording" question. */
        fun start(ctx: Context, code: Int, data: Intent, tv: Tv) {
            state.value = Sharing(tv, connected = false)
            try {
                ContextCompat.startForegroundService(
                    ctx,
                    Intent(ctx, ShareService::class.java).putExtra(X_CODE, code).putExtra(X_DATA, data).putExtra(X_HOST, tv.host).putExtra(X_NAME, tv.name),
                )
            } catch (e: Exception) {
                state.value = null
                messages.tryEmit("Couldn't start sending to the TV (${e.javaClass.simpleName}).")
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, ShareService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    @Volatile private var record: AudioRecord? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var running = false
    @Volatile private var muted = false
    /** The TV said it is ending this itself (Back on its remote). */
    @Volatile private var stoppedOnTv = false
    private var ended = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == A_STOP) {
            end(null)
            return START_NOT_STICKY
        }
        val tv = Tv(intent?.getStringExtra(X_NAME).orEmpty().ifEmpty { "TV" }, intent?.getStringExtra(X_HOST).orEmpty())
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW).setName("Play on TV").build(),
        )
        try {
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(tv), type)
        } catch (e: Exception) {
            PlayerEngine.log("share: Android didn't let the sending service start (${e.javaClass.simpleName}: ${e.message})")
            end("Android didn't allow recording the sound.")
            return START_NOT_STICKY
        }
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(X_DATA)
        if (!supported || data == null || tv.host.isEmpty() || running) {
            if (!running) end("Couldn't start sending to the TV.")
            return START_NOT_STICKY
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            end("Android needs the microphone permission to record the app's own sound. No microphone is used.")
            return START_NOT_STICKY
        }
        val p = try {
            (getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).getMediaProjection(intent.getIntExtra(X_CODE, 0), data)
        } catch (e: Exception) {
            PlayerEngine.log("share: no recording allowed (${e.javaClass.simpleName}: ${e.message})")
            null
        }
        if (p == null) {
            end("Android didn't allow recording the sound.")
            return START_NOT_STICKY
        }
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = end("Android stopped the recording.")
        }, main)
        running = true
        state.value = Sharing(tv, connected = false)
        thread(name = "share-send", isDaemon = true) {
            if (Build.VERSION.SDK_INT >= 29) run(p, tv)
        }
        return START_NOT_STICKY
    }

    @RequiresApi(29)
    @SuppressLint("MissingPermission")
    private fun run(p: MediaProjection, tv: Tv) {
        var why: String? = "The connection to the TV was lost."
        try {
            // Over the home network itself, also with a VPN on.
            val s = Lan.home(this)?.socketFactory?.createSocket() ?: Socket()
            socket = s
            s.tcpNoDelay = true
            try {
                s.connect(InetSocketAddress(tv.host, ShareProto.PORT), 4_000)
            } catch (e: IOException) {
                PlayerEngine.log("share: can't reach ${tv.name} (${e.javaClass.simpleName}: ${e.message})")
                why = "Couldn't reach ${tv.name}. Is Wavelet open on the TV, and are both on the same Wi-Fi?" +
                    if (Lan.vpnOn(this)) " A VPN is on: allow local network (LAN) access in the VPN app." else ""
                return
            }
            s.soTimeout = 12_000
            val out = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 32 * 1024))
            val input = DataInputStream(s.getInputStream())
            out.write((ShareProto.HELLO + " " + ShareProto.deviceName() + "\n").toByteArray())
            out.flush()
            val answer = StringBuilder()
            while (answer.length < 200) {
                val b = input.read()
                if (b < 0 || b == '\n'.code) break
                answer.append(b.toChar())
            }
            if (!answer.startsWith(ShareProto.HERE)) {
                why = "That device didn't answer like a TV with Wavelet."
                return
            }

            val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(ShareProto.RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
            val min = AudioRecord.getMinBufferSize(ShareProto.RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try {
                AudioRecord.Builder()
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(maxOf(min * 4, ShareProto.BYTES_PER_SECOND / 2))
                    // Only what this app plays: no other app's sound, no microphone.
                    .setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration.Builder(p).addMatchingUid(Process.myUid()).build())
                    .build()
            } catch (e: Exception) {
                PlayerEngine.log("share: the recorder can't be made (${e.javaClass.simpleName}: ${e.message})")
                why = "This phone can't record the app's sound (${e.javaClass.simpleName})."
                return
            }
            record = rec
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                why = "This phone didn't start recording the app's sound."
                return
            }
            PlayerEngine.log("share: sending to ${tv.name}")
            main.post { if (running) state.value = Sharing(tv, connected = true) }
            mute(true)

            // What the TV sends back: keys of its remote.
            thread(name = "share-keys", isDaemon = true) {
                try {
                    while (running) {
                        val kind = input.read()
                        if (kind < 0) break
                        val n = input.readInt()
                        if (n < 0 || n > 4096) break
                        val data = ByteArray(n)
                        input.readFully(data)
                        if (kind == ShareProto.BYE) {
                            stoppedOnTv = true
                            break
                        }
                        if (kind == ShareProto.COMMAND) {
                            val c = JSONObject(String(data)).optString("c")
                            main.post {
                                when (c) {
                                    "toggle" -> PlayerEngine.toggle()
                                    "next" -> PlayerEngine.next()
                                    "prev" -> PlayerEngine.prev()
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    // the sending loop notices and says why
                }
                try { s.close() } catch (e: IOException) { }
            }

            val buf = ByteArray(4096)
            val chunkMs = buf.size * 1000L / ShareProto.BYTES_PER_SECOND
            var quietMs = 0L
            var quietWhilePlayingMs = 0L
            var mayMute = true
            var sent: NowPlaying? = null
            var lastWrite = 0L
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) {
                    why = "Recording the app's sound stopped (error $n)."
                    break
                }
                if (n == 0) continue
                val now = PlayerEngine.state.value
                if (now != sent) {
                    sent = now
                    ShareProto.writeFrame(out, ShareProto.META, ShareProto.meta(now))
                    lastWrite = SystemClock.elapsedRealtime()
                }
                var silent = true
                for (i in 0 until n) if (buf[i] != 0.toByte()) { silent = false; break }
                if (silent) {
                    quietMs += chunkMs
                    if (now.playing && !now.ad) quietWhilePlayingMs += chunkMs else quietWhilePlayingMs = 0
                    // A song is playing and nothing is recorded: on this phone the mute silences the
                    // recording too. Take it back; the phone's own volume keys still turn it down.
                    if (muted && mayMute && quietWhilePlayingMs > 4_000) {
                        mayMute = false
                        mute(false)
                        PlayerEngine.log("share: with the phone muted nothing was recorded, so the phone's sound is back on")
                    }
                } else {
                    quietMs = 0
                    quietWhilePlayingMs = 0
                }
                // Silence isn't sent (paused, between songs): after a short tail the TV just has nothing to play.
                if (quietMs < 400) {
                    ShareProto.writeFrame(out, ShareProto.AUDIO, buf, n)
                    lastWrite = SystemClock.elapsedRealtime()
                } else if (SystemClock.elapsedRealtime() - lastWrite > 2_000) {
                    ShareProto.writeFrame(out, ShareProto.PING, ByteArray(0))
                    lastWrite = SystemClock.elapsedRealtime()
                }
            }
            if (!running) why = null
        } catch (e: Exception) {
            when {
                !running -> why = null
                stoppedOnTv -> why = "Stopped on the TV."
                else -> PlayerEngine.log("share: stopped (${e.javaClass.simpleName}: ${e.message})")
            }
        } finally {
            main.post { end(why) }
        }
    }

    /** Mutes or unmutes the phone's media volume. The recording is taken before it. */
    private fun mute(on: Boolean) {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (on) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
            muted = on
        } catch (e: Exception) {
            PlayerEngine.log("share: the phone's volume can't be ${if (on) "muted" else "unmuted"} (${e.javaClass.simpleName})")
        }
    }

    /** Main thread. Stops everything; [why] is told to the user when it wasn't their own doing. */
    private fun end(why: String?) {
        if (ended) return
        ended = true
        running = false
        if (muted) mute(false)
        try { record?.stop() } catch (e: Exception) { }
        try { record?.release() } catch (e: Exception) { }
        record = null
        try { socket?.close() } catch (e: Exception) { }
        try { projection?.stop() } catch (e: Exception) { }
        projection = null
        if (state.value != null) PlayerEngine.log("share: sending ended" + (why?.let { " ($it)" } ?: ""))
        state.value = null
        if (why != null) messages.tryEmit(why)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        end(null)
        super.onDestroy()
    }

    private fun notification(tv: Tv) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_wave)
        .setContentTitle("Playing on ${tv.name}")
        .setContentText("This phone's sound is muted while it plays on the TV")
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        .addAction(
            0, "Stop",
            PendingIntent.getService(this, 1, Intent(this, ShareService::class.java).setAction(A_STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        .build()
}

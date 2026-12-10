package dev.wavelet.app.share

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.ConnectivityManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.wavelet.app.pair.Lan
import dev.wavelet.app.web.NowPlaying
import dev.wavelet.app.web.PlayerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/*
 * "Play on TV": a phone that plays sends its sound to a TV in the same home, and the TV shows what
 * is playing. The TV needs no login and no working Spotify player of its own (the owner's 2015 TV
 * has none): it only plays the sound it is sent.
 *
 *   TV     ShareReceiver   listens on port 8790 (TCP and UDP) while the app is open
 *   phone  ShareFinder     finds TVs: a UDP broadcast, then a walk over the home network's addresses
 *          ShareService    records the app's own sound (Android 10+), sends it with the song's details
 *
 * Everything goes over the home network (Wi-Fi or cable) itself, also with a VPN on (see Lan): the
 * phone's sockets are tied to that network, so the sound never takes the way through the VPN.
 *
 * One TCP connection per session. The phone starts with one line of text, then both sides send
 * frames: one byte for the kind, four bytes for the length, then that many bytes.
 *   phone -> TV   A  sound: 16-bit stereo PCM at 44.1 kHz, as recorded
 *                 M  JSON: what is playing (title, artist, album, art, playing, pos, dur, ad)
 *                 P  nothing: still here
 *   TV -> phone   C  JSON {"c": "toggle" | "next" | "prev"}: a key on the TV's remote
 *                 P  nothing: still here
 *                 B  nothing: stopped on the TV (Back), right before it hangs up
 * Nothing is encrypted and nobody is asked: any device in the home can play sound on the TV while
 * the app is open there. Senders outside of the home network are turned away.
 */
object ShareProto {
    const val PORT = 8790
    const val RATE = 44100
    const val CHANNELS = 2
    /** Bytes of sound per second. */
    const val BYTES_PER_SECOND = RATE * CHANNELS * 2

    const val HELLO = "WAVELET-SHARE 1"
    const val PROBE = "WAVELET-PROBE 1"
    const val FIND = "WAVELET-FIND 1"
    const val HERE = "WAVELET-TV 1"

    const val AUDIO = 'A'.code
    const val META = 'M'.code
    const val PING = 'P'.code
    const val COMMAND = 'C'.code
    const val BYE = 'B'.code

    /** Longest frame either side accepts. A second of sound is 176 kB. */
    const val MAX_FRAME = 512 * 1024

    fun deviceName(): String {
        val model = Build.MODEL.orEmpty().filter { it.code in 32..126 }.trim()
        val maker = Build.MANUFACTURER.orEmpty().filter { it.code in 32..126 }.trim().replaceFirstChar { it.uppercase() }
        return (if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model").trim().take(40).ifEmpty { "Android" }
    }

    fun writeFrame(out: DataOutputStream, kind: Int, data: ByteArray, length: Int = data.size) {
        synchronized(out) {
            out.writeByte(kind)
            out.writeInt(length)
            out.write(data, 0, length)
            out.flush()
        }
    }

    fun meta(n: NowPlaying): ByteArray = JSONObject()
        .put("title", n.title).put("artist", n.artist).put("album", n.album).put("art", n.art)
        .put("playing", n.playing).put("pos", n.pos).put("dur", n.dur).put("ad", n.ad)
        .toString().toByteArray()

    fun now(data: ByteArray): NowPlaying {
        val o = JSONObject(String(data))
        return NowPlaying(
            title = o.optString("title").take(200), artist = o.optString("artist").take(200), album = o.optString("album").take(200),
            // Only a picture address on the web: this text comes from another device.
            art = o.optString("art").takeIf { it.startsWith("https://") }.orEmpty().take(500),
            playing = o.optBoolean("playing"), pos = o.optInt("pos").coerceAtLeast(0), dur = o.optInt("dur").coerceAtLeast(0),
            ad = o.optBoolean("ad"),
        )
    }

    /** Is this an address inside a home network (or this device itself)? */
    fun isHome(a: InetAddress?): Boolean = a != null && (a.isSiteLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress)
}

/** What a TV is being sent right now. */
data class Incoming(val from: String, val now: NowPlaying, val since: Long = System.currentTimeMillis())

/**
 * The TV's side: waits for a phone, plays its sound, and says what is playing in [session].
 * Runs from the start of the app until the process ends. One phone at a time; a new one takes over.
 */
object ShareReceiver {
    private const val TAG = "ShareReceiver"
    /** Sound kept waiting before any is played, and again after it ran dry: evens out the network. */
    private const val CUSHION = ShareProto.BYTES_PER_SECOND / 4
    /** More than this waiting means the TV is falling behind the phone: skip ahead. */
    private const val TOO_MUCH = ShareProto.BYTES_PER_SECOND * 3 / 2

    val session = MutableStateFlow<Incoming?>(null)

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var started = false
    @Volatile private var current: Link? = null
    private val ids = AtomicInteger()

    fun start() {
        if (started) return
        started = true
        thread(name = "share-tcp", isDaemon = true) { serve() }
        thread(name = "share-udp", isDaemon = true) { answerSearches() }
    }

    /** The user pressed Back on the TV. */
    fun stop() {
        val link = current ?: return
        thread(isDaemon = true) {
            try { ShareProto.writeFrame(link.out, ShareProto.BYE, ByteArray(0)) } catch (e: IOException) { }
            link.close("stopped on the TV")
        }
    }

    /** A key on the TV's remote, for the phone to act on. False when no phone is connected. */
    fun command(what: String): Boolean {
        val link = current ?: return false
        thread(isDaemon = true) {
            try {
                ShareProto.writeFrame(link.out, ShareProto.COMMAND, JSONObject().put("c", what).toString().toByteArray())
            } catch (e: IOException) {
                link.close("the phone is gone")
            }
        }
        return true
    }

    private fun serve() {
        while (true) {
            val server = try {
                ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(ShareProto.PORT)) }
            } catch (e: IOException) {
                Log.w(TAG, "can't listen", e)
                Thread.sleep(5_000)
                continue
            }
            try {
                while (true) {
                    val s = server.accept()
                    thread(name = "share-link", isDaemon = true) { greet(s) }
                }
            } catch (e: IOException) {
                Log.w(TAG, "listening stopped", e)
            } finally {
                try { server.close() } catch (e: IOException) { }
            }
            Thread.sleep(2_000)
        }
    }

    private fun answerSearches() {
        while (true) {
            try {
                DatagramSocket(null).use { s ->
                    s.reuseAddress = true
                    s.bind(InetSocketAddress(ShareProto.PORT))
                    val buf = ByteArray(256)
                    while (true) {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        if (!ShareProto.isHome(p.address) || !String(p.data, 0, p.length).startsWith(ShareProto.FIND)) continue
                        val answer = (ShareProto.HERE + " " + ShareProto.deviceName()).toByteArray()
                        s.send(DatagramPacket(answer, answer.size, p.address, p.port))
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "search answers stopped", e)
            }
            Thread.sleep(5_000)
        }
    }

    private fun greet(s: Socket) {
        try {
            if (!ShareProto.isHome(s.inetAddress)) {
                s.close()
                return
            }
            s.soTimeout = 10_000
            s.tcpNoDelay = true
            val input = DataInputStream(BufferedInputStream(s.getInputStream(), 64 * 1024))
            val out = DataOutputStream(BufferedOutputStream(s.getOutputStream()))
            val hello = readLine(input)
            if (hello.startsWith(ShareProto.PROBE)) {
                out.write((ShareProto.HERE + " " + ShareProto.deviceName() + "\n").toByteArray())
                out.flush()
                s.close()
                return
            }
            if (!hello.startsWith(ShareProto.HELLO)) {
                s.close()
                return
            }
            val from = hello.removePrefix(ShareProto.HELLO).trim().filter { it.code in 32..126 }.take(40).ifEmpty { "a phone" }
            out.write((ShareProto.HERE + " " + ShareProto.deviceName() + "\n").toByteArray())
            out.flush()
            Link(ids.incrementAndGet(), s, input, out, from).run()
        } catch (e: Exception) {
            try { s.close() } catch (e2: IOException) { }
        }
    }

    private fun readLine(input: DataInputStream): String {
        val sb = StringBuilder()
        while (sb.length < 200) {
            val b = input.read()
            if (b < 0 || b == '\n'.code) break
            sb.append(b.toChar())
        }
        return sb.toString().trim()
    }

    /** One phone, from its hello until it leaves. */
    private class Link(val id: Int, val socket: Socket, val input: DataInputStream, val out: DataOutputStream, val from: String) {
        private val waiting = LinkedBlockingDeque<ByteArray>()
        private val waitingBytes = AtomicInteger()
        @Volatile private var open = true

        fun run() {
            current?.close("another phone took over")
            current = this
            PlayerEngine.log("share: receiving from $from")
            main.post {
                // This TV's own player, if it has one that plays, makes way.
                if (PlayerEngine.state.value.playing) PlayerEngine.pause()
                session.value = Incoming(from, NowPlaying())
            }
            val player = thread(name = "share-play", isDaemon = true) { play() }
            val pinger = thread(name = "share-ping", isDaemon = true) {
                try {
                    while (open) {
                        Thread.sleep(3_000)
                        ShareProto.writeFrame(out, ShareProto.PING, ByteArray(0))
                    }
                } catch (e: Exception) {
                    close("the phone is gone")
                }
            }
            try {
                while (open) {
                    val kind = input.read()
                    if (kind < 0) break
                    val n = input.readInt()
                    if (n < 0 || n > ShareProto.MAX_FRAME) throw IOException("bad frame")
                    val data = ByteArray(n)
                    input.readFully(data)
                    when (kind) {
                        ShareProto.AUDIO -> {
                            waiting.addLast(data)
                            if (waitingBytes.addAndGet(n) > TOO_MUCH) {
                                // The phone records a little faster than this TV plays, or the network held a lot back at once.
                                while (waitingBytes.get() > CUSHION) waitingBytes.addAndGet(-(waiting.pollFirst() ?: break).size)
                            }
                        }
                        ShareProto.META -> {
                            val now = try { ShareProto.now(data) } catch (e: Exception) { null }
                            if (now != null) main.post { if (current === this) session.value = session.value?.copy(now = now) ?: Incoming(from, now) }
                        }
                    }
                }
                close("the phone stopped")
            } catch (e: Exception) {
                close("the connection to the phone was lost")
            }
            player.interrupt()
            pinger.interrupt()
        }

        private fun play() {
            val min = AudioTrack.getMinBufferSize(ShareProto.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val size = maxOf(min * 2, ShareProto.BYTES_PER_SECOND / 5)
            val track = try {
                if (Build.VERSION.SDK_INT >= 23) {
                    AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setAudioFormat(
                            AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(ShareProto.RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build(),
                        )
                        .setBufferSizeInBytes(size).setTransferMode(AudioTrack.MODE_STREAM).build()
                } else {
                    @Suppress("DEPRECATION")
                    AudioTrack(AudioManager.STREAM_MUSIC, ShareProto.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM)
                }
            } catch (e: Exception) {
                PlayerEngine.log("share: this TV can't open its sound output (${e.javaClass.simpleName}: ${e.message})")
                close("this TV can't play the sound")
                return
            }
            try {
                track.play()
                var dry = true
                while (open) {
                    if (dry) {
                        // Nothing played for a moment (start, pause, a gap): let a little pile up first.
                        if (waitingBytes.get() < CUSHION) {
                            Thread.sleep(20)
                            continue
                        }
                        dry = false
                    }
                    val chunk = waiting.pollFirst(300, TimeUnit.MILLISECONDS)
                    if (chunk == null) {
                        dry = true
                        continue
                    }
                    waitingBytes.addAndGet(-chunk.size)
                    track.write(chunk, 0, chunk.size)
                }
            } catch (e: InterruptedException) {
                // closing
            } catch (e: Exception) {
                PlayerEngine.log("share: playing stopped (${e.javaClass.simpleName}: ${e.message})")
            } finally {
                try { track.pause(); track.flush() } catch (e: Exception) { }
                try { track.release() } catch (e: Exception) { }
            }
        }

        fun close(why: String) {
            if (!open) return
            open = false
            try { socket.close() } catch (e: IOException) { }
            PlayerEngine.log("share: ended ($why)")
            main.post {
                if (current === this) {
                    current = null
                    session.value = null
                }
            }
        }
    }
}

/** A TV found in the home network. */
data class Tv(val name: String, val host: String)

/** The phone's side of finding TVs. */
object ShareFinder {
    /**
     * TVs with Wavelet open, in the phone's home network. First asks everybody at once (a
     * broadcast); routers that don't pass those on get every address of the network tried.
     * Null when the phone is on no Wi-Fi or cable network.
     */
    suspend fun find(ctx: Context): List<Tv>? = withContext(Dispatchers.IO) {
        val net = Lan.home(ctx) ?: return@withContext null
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val mine = cm.getLinkProperties(net)?.linkAddresses?.firstOrNull { it.address is Inet4Address && it.address.isSiteLocalAddress }
            ?: return@withContext null
        val found = ConcurrentHashMap<String, Tv>()
        val me = mine.address.address

        // 1. Ask everybody.
        try {
            DatagramSocket().use { s ->
                try { net.bindSocket(s) } catch (e: Exception) { }
                s.broadcast = true
                s.soTimeout = 300
                val ask = ShareProto.FIND.toByteArray()
                val mask = if (mine.prefixLength in 1..31) (-1 shl (32 - mine.prefixLength)) else -256
                val ip = ((me[0].toInt() and 255) shl 24) or ((me[1].toInt() and 255) shl 16) or ((me[2].toInt() and 255) shl 8) or (me[3].toInt() and 255)
                val all = ip or mask.inv()
                val everyone = InetAddress.getByAddress(byteArrayOf((all ushr 24).toByte(), (all ushr 16).toByte(), (all ushr 8).toByte(), all.toByte()))
                val buf = ByteArray(256)
                val until = System.currentTimeMillis() + 1_500
                var sent = 0L
                while (System.currentTimeMillis() < until) {
                    if (System.currentTimeMillis() - sent > 450) {
                        sent = System.currentTimeMillis()
                        for (to in listOf(everyone, InetAddress.getByName("255.255.255.255"))) {
                            try { s.send(DatagramPacket(ask, ask.size, to, ShareProto.PORT)) } catch (e: IOException) { }
                        }
                    }
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        val text = String(p.data, 0, p.length)
                        val host = p.address.hostAddress
                        if (text.startsWith(ShareProto.HERE) && host != null && !p.address.address.contentEquals(me)) {
                            found[host] = Tv(tvName(text), host)
                        }
                    } catch (e: IOException) {
                        // nobody answered in this stretch
                    }
                }
            }
        } catch (e: Exception) {
            // no broadcast on this network: try the addresses
        }
        if (found.isNotEmpty()) return@withContext found.values.sortedBy { it.name }

        // 2. Knock on every address next to the phone's (the 254 that share its first three numbers).
        val pool = Executors.newFixedThreadPool(48)
        try {
            for (last in 1..254) {
                if (last == (me[3].toInt() and 255)) continue
                val addr = InetAddress.getByAddress(byteArrayOf(me[0], me[1], me[2], last.toByte()))
                pool.execute {
                    probe(net, addr)?.let { found[addr.hostAddress.orEmpty()] = it }
                }
            }
            pool.shutdown()
            pool.awaitTermination(6, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
        found.values.sortedBy { it.name }
    }

    private fun tvName(answer: String) = answer.removePrefix(ShareProto.HERE).trim().filter { it.code in 32..126 }.take(40).ifEmpty { "TV" }

    private fun probe(net: android.net.Network, addr: InetAddress): Tv? = try {
        net.socketFactory.createSocket().use { s ->
            s.connect(InetSocketAddress(addr, ShareProto.PORT), 500)
            s.soTimeout = 1_500
            s.getOutputStream().write((ShareProto.PROBE + "\n").toByteArray())
            s.getOutputStream().flush()
            val line = s.getInputStream().bufferedReader().readLine().orEmpty()
            if (line.startsWith(ShareProto.HERE)) Tv(tvName(line), addr.hostAddress.orEmpty()) else null
        }
    } catch (e: Exception) {
        null
    }
}

package dev.wavelet.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.SystemClock
import dev.wavelet.app.web.NowPlaying
import dev.wavelet.app.web.PlayerEngine
import java.security.MessageDigest

/** Only the installed, signed LARP RPC app can ask for this on-device snapshot. */
object LarpLink {
    private const val PACKAGE = "app.larp.rpc"
    private const val CERT = "fb8720ec226f53c5fb900de16cf0b74cfa4339fcab21e50c8c56f7b601eded3b"
    private const val DOWNLOAD = "https://github.com/Vuks1n/Larpc/releases/latest"
    private val trackId = Regex("[A-Za-z0-9]{22}")
    // Send only the public Spotify image identifier. Never forward a URL, query or local URI.
    private val cover = Regex(
        """(?:https://(?:i\.scdn\.co|image-cdn-(?:ak|fa)\.spotifycdn\.com)/image/|spotify:image:)([a-fA-F0-9]{40})"""
    )

    @Suppress("DEPRECATION")
    fun trusted(context: Context, uid: Int? = null): Boolean = try {
        val info = context.packageManager.getPackageInfo(PACKAGE, PackageManager.GET_SIGNATURES)
        val sig = info.signatures?.singleOrNull()
        val signer = sig?.let { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()) }
        (uid == null || uid == info.applicationInfo?.uid) &&
            info.versionCode >= 9 && signer?.joinToString("") { "%02x".format(it) } == CERT
    } catch (_: Exception) {
        false
    }

    fun open(context: Context): Boolean {
        val intent = if (trusted(context)) {
            Intent("$PACKAGE.SHOW_WAVELET").setClassName(PACKAGE, "$PACKAGE.MainActivity")
        } else Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOAD))
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun snapshot(enabled: Boolean, track: NowPlaying, elapsed: Long): Bundle = Bundle().apply {
        val state = when {
            !enabled -> "off"
            track.ad -> "ad"
            !track.hasTrack -> "idle"
            !track.playing -> "paused"
            elapsed - track.sampledAt !in 0L..12_000L -> "idle"
            track.title.isBlank() -> "idle"
            track.dur > 0 && track.pos >= track.dur -> "idle"
            else -> "playing"
        }
        putString("state", state)
        if (state != "playing") return@apply
        putString("title", track.title.trim().take(160))
        putString("artist", track.artist.trim().take(160))
        if (trackId.matches(track.trackId)) putString("track", track.trackId)
        val art = track.art.substringBefore('?').substringBefore('#')
        cover.matchEntire(art)?.let { putString("coverId", it.groupValues[1].lowercase()) }
        if (track.pos in 0..86399 && track.dur in 1..86400) {
            putLong("position", track.pos * 1000L)
            putLong("duration", track.dur * 1000L)
            putLong("sample", track.sampledAt)
        }
    }
}

class LarpProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "now.v1") return null
        if (!LarpLink.trusted(requireNotNull(context), Binder.getCallingUid())) {
            throw SecurityException("Only LARP RPC can request playback")
        }
        return LarpLink.snapshot(
            Prefs.larp.value && Prefs.loggedIn.value,
            PlayerEngine.state.value,
            SystemClock.elapsedRealtime(),
        )
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}

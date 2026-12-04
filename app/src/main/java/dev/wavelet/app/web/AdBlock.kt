package dev.wavelet.app.web

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Network half of the ad blocker (the audio half is in assets/wavelet.js).
 * Blocks ad and tracking hosts plus Spotify's own ad endpoints. Kept deliberately small:
 * blocking too much stops tracks from loading.
 */
object AdBlock {
    private val hosts = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "googletagservices.com",
        "googletagmanager.com",
        "google-analytics.com",
        "imasdk.googleapis.com",
        "adservice.google.com",
        "adeventtracker.spotify.com",
        "ads-fa.spotify.com",
        "spclick.spotify.com",
        "scorecardresearch.com",
        "branch.io",
        "app.link",
        "hotjar.com",
        "bat.bing.com",
        "connect.facebook.net",
    )

    /** Paths on Spotify's own servers (spclient etc.) that serve ad slots and ad telemetry. */
    private val spotifyPaths = listOf("/ads/", "/ad-logic/", "/gabo-receiver-service/", "/pagead/")

    fun isAd(url: Uri): Boolean {
        val host = url.host ?: return false
        if (hosts.any { host == it || host.endsWith(".$it") }) return true
        if (host == "spotify.com" || host.endsWith(".spotify.com")) {
            val path = url.path ?: return false
            return spotifyPaths.any { path.contains(it) }
        }
        return false
    }

    /** Empty response without CORS headers: fetch() in the page fails the same way a blocked request would. */
    fun blocked() = WebResourceResponse(
        "text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)),
    )
}

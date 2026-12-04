package dev.wavelet.app.web

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Network half of the ad blocker (the audio half is in assets/wavelet.js).
 *
 * Only other companies' ad servers and trackers are refused. Spotify's own ad requests and the ad
 * audio files are let through on purpose: on a free account Spotify's server puts ads into the
 * queue, and when the page can't load one, the ad stays the current item for good and Spotify
 * refuses every play and skip. wavelet.js plays those ads silently at 16x speed instead.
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
        "2mdn.net",
        "scorecardresearch.com",
        "fastly-insights.com",
        "hotjar.com",
        "bat.bing.com",
    )

    fun isAd(url: Uri): Boolean {
        val host = url.host?.lowercase() ?: return false
        return hosts.any { host == it || host.endsWith(".$it") }
    }

    /** Empty response without CORS headers: fetch() in the page fails the same way a blocked request would. */
    fun blocked() = WebResourceResponse(
        "text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)),
    )
}

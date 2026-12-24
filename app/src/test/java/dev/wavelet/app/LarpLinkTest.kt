package dev.wavelet.app

import dev.wavelet.app.web.NowPlaying
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LarpLinkTest {
    private val current = NowPlaying(
        title = "Night shift", artist = "Sample artist", album = "private", art = "private",
        playing = true, pos = 37, dur = 211, trackId = "abcdefghijk01234567890",
    )

    @Test fun onlyActiveSongFields() {
        val fields = LarpLink.snapshot(true, current, current.sampledAt + 600)
        assertEquals(setOf("title", "artist", "state", "track", "duration", "position", "sample"), fields.keySet())
        assertEquals("playing", fields.getString("state"))
        assertEquals(37000L, fields.getLong("position"))
        assertEquals(211000L, fields.getLong("duration"))
        assertEquals("Night shift", fields.getString("title"))
        val partial = current.copy(trackId = "https://example.test/secret", dur = 0)
        val safe = LarpLink.snapshot(true, partial, partial.sampledAt)
        assertEquals(setOf("title", "artist", "state"), safe.keySet())
    }

    @Test fun disabledPausedAdsAndStalledPlayersExposeNothing() {
        val withheld = listOf(
            LarpLink.snapshot(false, current, current.sampledAt) to "off",
            LarpLink.snapshot(true, current.copy(ad = true), current.sampledAt) to "ad",
            LarpLink.snapshot(true, current.copy(playing = false), current.sampledAt) to "paused",
            LarpLink.snapshot(true, current, current.sampledAt + 12001) to "idle",
            LarpLink.snapshot(true, current.copy(title = " "), current.sampledAt) to "idle",
            LarpLink.snapshot(true, current.copy(pos = 211), current.sampledAt) to "idle",
        )
        for ((fields, state) in withheld) {
            assertEquals(setOf("state"), fields.keySet())
            assertEquals(state, fields.getString("state"))
        }
    }
}

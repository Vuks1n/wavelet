package dev.wavelet.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import dev.wavelet.app.api.*
import dev.wavelet.app.ui.*
import dev.wavelet.app.web.NowPlaying
import dev.wavelet.app.web.PlayerEngine
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit

/** Real Compose frames and synthetic metadata only. No account, network or audio. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w400dp-h852dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MotionTest {
    @Test fun motionAndStillFrames() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        Prefs.init(activity)
        PlayerEngine.init(activity.application)
        ScreenCache.init(activity)
        val vm = MainViewModel(activity.application)
        var intro by mutableStateOf(true)
        val covers = listOf("Midnight Metro", "Sunday edits", "Studio nights", "Long way home", "First light", "Echoes", "Orchard")
            .mapIndexed { i, t -> Item("item$i", "list:$i", Kind.PLAYLIST, t, "Wavelet mix", null) }
        val shelf = Shelf("Made for you", covers.reversed())
        val genres = listOf("Jazz", "Pop", "Dance", "Ambient", "Rock", "R&B").map { Category(it,it,null) }
        vm.home.value = Section(false, HomeData("Good evening", covers, listOf(shelf)))
        vm.library.value = Section(false, LibraryData(covers, emptyList(), emptyList()))
        vm.discover.value = Section(false, DiscoverData(listOf(shelf), genres))
        val track = NowPlaying(title = "Last train home", artist = "Mira Vale", album = "Night bus",
            trackId = "abcdefghijk01234567890", playing = true, pos = 52, dur = 213)
        activity.setContent {
            WaveletTheme(DefaultColors, PhoneDims) {
                if (intro) PhoneLoginScreen(vm) else PhoneShell(vm)
            }
        }
        val root = activity.findViewById<View>(android.R.id.content)
        val main = shadowOf(Looper.getMainLooper())
        val image = Bitmap.createBitmap(800, 1704, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        fun advance(ms: Long) {
            main.idleFor(ms, TimeUnit.MILLISECONDS)
            root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1704, View.MeasureSpec.EXACTLY))
            root.layout(0,0,800,1704)
            root.draw(canvas)
        }
        fun pixels(): IntArray = IntArray(800*740).also { image.getPixels(it,0,800,0,0,800,740) }
        try {
            Prefs.setReduceMotion(false)
            repeat(6) { advance(32) }
            repeat(6) { advance(32) }
            val a = pixels()
            repeat(20) { advance(32) }
            val b = pixels()
            assertTrue("Night train should move", a.indices.count { a[it] != b[it] } > 1500)
            Prefs.setReduceMotion(true)
            repeat(8) { advance(32) }
            val still = pixels()
            repeat(20) { advance(32) }
            assertArrayEquals("Reduced motion should freeze the scene", still, pixels())
            Prefs.setReduceMotion(false)
            repeat(12) { advance(32) }
            assertFalse("Motion should resume", still.contentEquals(pixels()))

            // Optional 30 fps documentation capture. The regular test suite saves no video frames.
            if (System.getenv("WAVELET_PREVIEW") == "1") {
                val dir = File("build/preview").also { it.mkdirs() }
                for (i in 0 until 450) {
                    when (i) {
                        89 -> { PlayerEngine.state.value = track; intro = false }
                        145 -> vm.selectTab(MainViewModel.Tab.DISCOVER)
                        184 -> vm.selectTab(MainViewModel.Tab.SEARCH)
                        214 -> vm.selectTab(MainViewModel.Tab.LIBRARY)
                        249 -> vm.showNow = true
                        306 -> PlayerEngine.state.value = track.copy(playing = false, pos = 59)
                        333 -> PlayerEngine.state.value = track.copy(playing = true, pos = 59, liked = 1)
                        364 -> vm.showNow = false
                        379 -> vm.selectTab(MainViewModel.Tab.HOME)
                        397 -> vm.showSettings = true
                        422 -> Prefs.setLarp(true)
                    }
                    if (i in 90..305 && i % 30 == 0) PlayerEngine.state.value = track.copy(pos = 52 + (i-90)/30)
                    advance(if (i % 3 == 0) 34 else 33)
                    File(dir,"%04d.jpg".format(i)).outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                }
            }
        } finally {
            Prefs.setReduceMotion(false)
            Prefs.setLarp(false)
            PlayerEngine.state.value = NowPlaying()
            controller.pause().stop().destroy()
        }
    }
}

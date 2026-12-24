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
import java.io.File
import java.util.concurrent.TimeUnit

/** Offline Compose smoke tests. Never load a web player, account or audio. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w400dp-h852dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenTest {
    @Test fun phone() = render("phone", 400, 852)

    @Test @Config(qualifiers = "w320dp-h505dp-port-xhdpi")
    fun compact() = render("compact", 320, 505)

    @Test @Config(qualifiers = "w760dp-h360dp-land-xhdpi")
    fun landscape() = render("land", 760, 360)

    @Test @Config(qualifiers = "w960dp-h540dp-land-xhdpi")
    fun television() = render("tv", 960, 540)

    private fun render(mode: String, w: Int, h: Int) {
        // Give animations a deterministic clock instead of running infinite vsync callbacks to idle.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val a = controller.get()
        Prefs.init(a)
        PlayerEngine.init(a.application)
        ScreenCache.init(a)
        val vm = MainViewModel(a.application)
        val covers = listOf("Midnight Metro", "Sunday edits", "Studio nights", "Long way home", "First light", "Echoes", "Orchard")
            .mapIndexed { i, t -> Item("item$i", "list:$i", Kind.PLAYLIST, t, "Wavelet mix", null) }
        val shelf = Shelf("Made for you", covers.reversed())
        val genres = listOf("Jazz", "Pop", "Dance", "Ambient", "Rock", "R&B").map { Category(it, it, null) }
        vm.home.value = Section(false, HomeData("Good evening", covers, listOf(shelf)))
        vm.library.value = Section(false, LibraryData(covers, emptyList(), emptyList()))
        vm.discover.value = Section(false, DiscoverData(listOf(shelf), genres))
        val track = NowPlaying(title = "Last train home", artist = "Mira Vale", album = "Night bus", trackId = "abcdefghijk01234567890",
            liked = 1, playing = true, pos = 52, dur = 213)
        val tv = mode == "tv"
        var login by mutableStateOf(!tv)
        var lastImage: IntArray? = null
        fun snap(name: String) {
            // Use an independent composition so crossfades cannot leave the previous screen in a capture.
            val view = androidx.compose.ui.platform.ComposeView(a)
            a.setContentView(view)
            view.setContent {
                WaveletTheme(DefaultColors, if (tv) TvDims else PhoneDims) {
                    when {
                        login -> PhoneLoginScreen(vm)
                        tv -> TvShell(vm)
                        else -> PhoneShell(vm)
                    }
                }
            }
            val root = a.findViewById<View>(android.R.id.content)
            val main = shadowOf(Looper.getMainLooper())
            repeat(2) {
                main.idleFor(450, TimeUnit.MILLISECONDS)
                root.measure(View.MeasureSpec.makeMeasureSpec(w * 2, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h * 2, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, w * 2, h * 2)
            }
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            val output = File("build/screens/$mode-$name.png")
            output.parentFile?.mkdirs()
            output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val sample = IntArray(1000) { i -> image.getPixel(i * 83 % root.width, i * 47 % root.height) }
            assertFalse("Unchanged screen $name", sample.contentEquals(lastImage))
            lastImage = sample
            val unique = mutableSetOf<Int>()
            for (x in 0 until root.width step 10) for (y in 0 until root.height step 10) unique.add(image.getPixel(x,y))
            assertTrue("Empty screen $name", unique.size > 20)
        }
        if (!tv) snap("login")
        login = false
        PlayerEngine.state.value = track
        snap("home")
        if (mode == "phone") {
            vm.selectTab(MainViewModel.Tab.DISCOVER)
            snap("discover")
            vm.selectTab(MainViewModel.Tab.SEARCH)
            snap("search")
            vm.selectTab(MainViewModel.Tab.LIBRARY)
            snap("library")
            vm.libFilter = LibFilter.ARTISTS
            snap("empty")
        }
        if (!tv) {
            vm.showNow = true
            snap("player")
            PlayerEngine.state.value = track.copy(title = "The longest way back through the night with all of you", playing = false)
            snap("paused")
            vm.showNow = false
            PlayerEngine.state.value = track
            vm.showSettings = true
            snap("settings")
            Prefs.setLarp(true)
            snap("link")
        }
        controller.pause().stop().destroy()
    }
}

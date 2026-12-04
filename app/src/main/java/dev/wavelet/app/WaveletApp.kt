package dev.wavelet.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import dev.wavelet.app.service.PlaybackService
import dev.wavelet.app.web.PlayerEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class WaveletApp : Application() {
    private val scope = MainScope()

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        PlayerEngine.init(this)
        // Start the foreground service whenever music starts, so Android doesn't kill playback.
        scope.launch {
            PlayerEngine.state.map { it.playing }.distinctUntilChanged().collect { playing ->
                if (playing) PlaybackService.start(this@WaveletApp)
            }
        }
    }
}

/** Downloads an image as a software bitmap (for palette colors and the media notification). */
suspend fun loadBitmap(ctx: Context, url: String, size: Int): Bitmap? = try {
    val result = ctx.imageLoader.execute(
        ImageRequest.Builder(ctx).data(url).size(size).allowHardware(false).build(),
    )
    (result as? SuccessResult)?.drawable?.toBitmap()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

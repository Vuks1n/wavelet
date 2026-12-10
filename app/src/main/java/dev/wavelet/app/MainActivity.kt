package dev.wavelet.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import dev.wavelet.app.share.ShareReceiver
import dev.wavelet.app.ui.WaveletRoot
import dev.wavelet.app.web.PlayerEngine

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Session.syncFromCookies()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val tv = isTv(this)
        setContent { WaveletRoot(tv) }
    }

    override fun onStop() {
        super.onStop()
        // A login is only on disk once the cookies are written; an app swiped away right after logging in would lose it.
        PlayerEngine.flushCookies()
    }

    /** Media keys on TV remotes and keyboards while the app is open. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // While a phone plays on this TV, the remote's keys are for the phone.
        if (ShareReceiver.session.value != null) {
            val what = when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> "toggle"
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "next"
                KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> "prev"
                else -> return super.onKeyDown(keyCode, event)
            }
            ShareReceiver.command(what)
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> PlayerEngine.toggle()
            KeyEvent.KEYCODE_MEDIA_PLAY -> PlayerEngine.play()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> PlayerEngine.pause()
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> PlayerEngine.next()
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> PlayerEngine.prev()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }
}

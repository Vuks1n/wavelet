# Minify is off by default. If you turn it on, keep the message channel of old WebViews.
-keepclassmembers class dev.wavelet.app.web.PlayerEngine$LegacyBridge {
    @android.webkit.JavascriptInterface <methods>;
}

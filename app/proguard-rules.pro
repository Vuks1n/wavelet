# Minify is off by default. If you turn it on, keep the JavaScript bridge.
-keepclassmembers class dev.wavelet.app.web.JsBridge {
    @android.webkit.JavascriptInterface <methods>;
}

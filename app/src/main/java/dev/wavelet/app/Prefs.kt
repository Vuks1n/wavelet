package dev.wavelet.app

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import android.webkit.WebStorage
import dev.wavelet.app.api.Item
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet
import org.json.JSONArray
import org.json.JSONObject

/** A past search: either the text typed, or the result the user opened. */
data class HistoryEntry(val query: String? = null, val item: Item? = null) {
    val key: String get() = item?.uri ?: ("q:" + query.orEmpty().lowercase())

    fun toJson(): JSONObject = JSONObject().apply {
        if (query != null) put("q", query)
        if (item != null) put("item", item.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject): HistoryEntry? = when {
            o.has("q") -> HistoryEntry(query = o.getString("q"))
            o.has("item") -> Item.fromJson(o.getJSONObject("item"))?.let { HistoryEntry(item = it) }
            else -> null
        }
    }
}

/** App settings and local data. Everything stays on the device. */
object Prefs {
    private const val MAX_HISTORY = 20
    private lateinit var sp: SharedPreferences

    val loggedIn = MutableStateFlow(false)
    val larp = MutableStateFlow(false)
    val reduceMotion = MutableStateFlow(false)
    val adblock = MutableStateFlow(true)
    val dynamicColor = MutableStateFlow(true)
    val blocked = MutableStateFlow(0)
    val history = MutableStateFlow<List<HistoryEntry>>(emptyList())

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("wavelet", Context.MODE_PRIVATE)
        larp.value = sp.getBoolean("larp", false)
        reduceMotion.value = sp.getBoolean("reduce_motion", false)
        adblock.value = sp.getBoolean("adblock", true)
        dynamicColor.value = sp.getBoolean("dynamic_color", true)
        blocked.value = sp.getInt("blocked", 0)
        history.value = loadHistory()
        // Builds before 0.2 had no "signed_in": there, having the cookie was being logged in.
        loggedIn.value = sp.getBoolean("signed_in", spDc != null)
    }

    /**
     * The app's copy of Spotify's session cookie: what a phone sends to a TV, and what is put back
     * when the WebView lost its own. Null when it was never read. Being logged in is [loggedIn].
     */
    var spDc: String?
        get() = sp.getString("sp_dc", null)
        set(v) {
            sp.edit().apply { if (v == null) remove("sp_dc") else putString("sp_dc", v) }.apply()
        }

    /** Logged in. [cookie] is the session cookie when it could be read. */
    fun signIn(cookie: String?) {
        sp.edit().apply {
            putBoolean("signed_in", true)
            if (cookie != null) putString("sp_dc", cookie)
        }.apply()
        loggedIn.value = true
    }

    fun signOut() {
        setLarp(false)
        sp.edit().putBoolean("signed_in", false).remove("sp_dc").remove("last_device").apply()
        loggedIn.value = false
    }

    /**
     * The Spotify device the web player registered as last time: {"id", "url", "seq"} as JSON text.
     * The next start signs it off if the app was killed before the page could (see goodbye() in wavelet.js).
     */
    var lastDevice: String?
        get() = sp.getString("last_device", null)
        set(v) {
            sp.edit().apply { if (v == null) remove("last_device") else putString("last_device", v) }.apply()
        }

    /** GraphQL operation hashes wavelet.js read from Spotify's files: {"build": "...", "ops": {...}}. */
    var opsCache: String
        get() = sp.getString("ops_cache", "") ?: ""
        set(v) {
            sp.edit().putString("ops_cache", v).apply()
        }

    fun setReduceMotion(on: Boolean) {
        reduceMotion.value = on
        sp.edit().putBoolean("reduce_motion", on).apply()
    }

    fun setAdblock(on: Boolean) {
        adblock.value = on
        sp.edit().putBoolean("adblock", on).apply()
    }

    fun setLarp(on: Boolean) {
        larp.value = on
        sp.edit().putBoolean("larp", on).apply()
    }

    fun setDynamicColor(on: Boolean) {
        dynamicColor.value = on
        sp.edit().putBoolean("dynamic_color", on).apply()
    }

    fun addBlocked() {
        val n = blocked.updateAndGet { it + 1 }
        sp.edit().putInt("blocked", n).apply()
    }

    fun addHistory(e: HistoryEntry) = saveHistory(listOf(e) + history.value.filter { it.key != e.key })
    fun removeHistory(index: Int) = saveHistory(history.value.filterIndexed { i, _ -> i != index })
    fun clearHistory() = saveHistory(emptyList())

    private fun saveHistory(list: List<HistoryEntry>) {
        val l = list.take(MAX_HISTORY)
        history.value = l
        val arr = JSONArray()
        l.forEach { arr.put(it.toJson()) }
        sp.edit().putString("history", arr.toString()).apply()
    }

    private fun loadHistory(): List<HistoryEntry> = try {
        val a = JSONArray(sp.getString("history", "[]"))
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { HistoryEntry.fromJson(it) } }
    } catch (e: Exception) {
        emptyList()
    }
}

/**
 * Spotify's session cookie, sp_dc. It's HttpOnly, so page JS can't read it, but CookieManager can.
 * A pasted or QR-received cookie logs the app in right away; a login with Spotify's page counts
 * once the web player itself has a session (see PlayerEngine).
 */
object Session {
    private const val COOKIE_URL = "https://open.spotify.com"

    private fun cookieLine(v: String) = "sp_dc=$v; Domain=.spotify.com; Path=/; Max-Age=31536000; Secure; HttpOnly"

    fun cookieSpDc(): String? {
        val all = try { CookieManager.getInstance().getCookie(COOKIE_URL) } catch (e: Exception) { null } ?: return null
        return all.split(';').map { it.trim() }
            .firstOrNull { it.startsWith("sp_dc=") }
            ?.removePrefix("sp_dc=")
            ?.takeIf { it.isNotBlank() }
    }

    /** The freshest copy: Spotify may rotate the cookie, so prefer the cookie jar. */
    fun current(): String? = cookieSpDc() ?: Prefs.spDc

    /** Keeps the app's copy of the cookie fresh. Never logs in by itself: a cookie alone doesn't prove a session. */
    fun syncFromCookies() {
        if (!Prefs.loggedIn.value) return
        val c = cookieSpDc()
        if (c != null && c != Prefs.spDc) Prefs.spDc = c
    }

    fun valid(v: String): Boolean {
        val s = v.trim().removePrefix("sp_dc=")
        return s.length >= 40 && s.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    }

    /** Store a pasted or QR-received sp_dc and mark the app logged in. Main thread only. */
    fun applySpDc(value: String, done: () -> Unit = {}) {
        val v = value.trim().removePrefix("sp_dc=")
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setCookie(COOKIE_URL, cookieLine(v)) {
            cm.flush()
            Prefs.signIn(v)
            done()
        }
    }

    /** Puts a cookie the WebView lost back into its jar. Main thread only. */
    fun restoreCookie(value: String, done: () -> Unit) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setCookie(COOKIE_URL, cookieLine(value)) {
            cm.flush()
            done()
        }
    }

    /** Forgets every cookie and everything pages stored, then calls [done]. Main thread only. */
    fun wipeWeb(done: () -> Unit = {}) {
        val cm = CookieManager.getInstance()
        WebStorage.getInstance().deleteAllData()
        cm.removeAllCookies {
            cm.flush()
            done()
        }
    }

    fun clear() {
        wipeWeb()
        Prefs.signOut()
    }
}

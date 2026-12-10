package dev.wavelet.app

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * The last answer for each screen (Home, Library, Browse, a list's songs), kept on disk as the
 * JSON text wavelet.js handed over. A screen shows this copy at once when the app opens and is
 * replaced when the fresh answer arrives, so the app doesn't wait for Spotify's page to start
 * before it has something to show. Cleared at log-out: the content belongs to the account.
 *
 * Only lists and names are kept here. Cover images are cached by the image loader; audio can't be
 * kept (it is protected and never leaves the web player).
 */
object ScreenCache {
    private const val MAX_FILES = 80
    private lateinit var dir: File

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "screens")
    }

    private fun file(key: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, "$hash.json")
    }

    /** The saved answer, or null. Reads a file: call it off the main thread. */
    fun read(key: String): String? = try {
        file(key).takeIf { it.isFile }?.readText()
    } catch (e: Exception) {
        null
    }

    /** Saves an answer and forgets the oldest ones beyond [MAX_FILES]. Call it off the main thread. */
    fun write(key: String, json: String) {
        try {
            dir.mkdirs()
            val target = file(key)
            val tmp = File(dir, target.name + ".tmp")
            tmp.writeText(json)
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
            val all = dir.listFiles { f -> f.name.endsWith(".json") } ?: return
            if (all.size > MAX_FILES) all.sortedBy { it.lastModified() }.take(all.size - MAX_FILES).forEach { it.delete() }
        } catch (e: Exception) {
            // a screen that isn't saved is only slower next time
        }
    }

    fun clear() {
        try {
            dir.listFiles()?.forEach { it.delete() }
        } catch (e: Exception) {
            // nothing to clear
        }
    }
}

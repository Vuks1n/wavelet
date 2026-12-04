package dev.wavelet.app.api

import org.json.JSONObject

enum class Kind { TRACK, ALBUM, ARTIST, PLAYLIST, COLLECTION }

/** Anything the UI can show as a card or a row: a song, album, artist, playlist, or Liked songs. */
data class Item(
    val id: String,
    val uri: String,
    val kind: Kind,
    val title: String,
    val subtitle: String,
    val image: String?,
) {
    val round: Boolean get() = kind == Kind.ARTIST

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("uri", uri).put("kind", kind.name)
        .put("title", title).put("subtitle", subtitle).put("image", image ?: "")

    companion object {
        fun fromJson(o: JSONObject): Item? = try {
            Item(
                o.getString("id"), o.getString("uri"), Kind.valueOf(o.getString("kind")),
                o.optString("title"), o.optString("subtitle"), o.optString("image").ifEmpty { null },
            )
        } catch (e: Exception) {
            null
        }
    }
}

data class Category(val id: String, val name: String, val image: String?)

/** A titled row of cards, like the shelves on Spotify's home page. */
data class Shelf(val title: String, val items: List<Item>)

data class SearchData(
    val tracks: List<Item>,
    val artists: List<Item>,
    val albums: List<Item>,
    val playlists: List<Item>,
) {
    val isEmpty: Boolean get() = tracks.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty()
}

package app.drift

import org.json.JSONObject

/**
 * The Jellyfin API (#56), as plain functions with no Android parts, so they're unit-tested.
 * The login goes in a header (never in an address), and the password is only used once to get a
 * token; Drift keeps the token, not the password.
 */
object Jellyfin {
    const val PAGE = 500

    private fun q(s: String) = s.replace("\\", "").replace("\"", "")

    /** The Authorization header Jellyfin expects (with the token once signed in). */
    fun authHeader(deviceId: String, token: String? = null): String = buildString {
        append("MediaBrowser Client=\"Drift\", Device=\"Android\", DeviceId=\"${q(deviceId)}\", Version=\"1\"")
        if (token != null) append(", Token=\"${q(token)}\"")
    }

    fun loginBody(user: String, password: String): String =
        JSONObject().put("Username", user).put("Pw", password).toString()

    /** (userId, token) from an AuthenticateByName reply. */
    fun login(json: String): Pair<String, String> {
        val o = JSONObject(json)
        val token = Subsonic.clean(o.optString("AccessToken"), 200)
        val user = Subsonic.clean(o.optJSONObject("User")?.optString("Id"), 100)
        if (token.isEmpty() || user.isEmpty()) throw IllegalStateException("Jellyfin didn't sign us in")
        return user to token
    }

    /** One page of songs, and how many there are in total. */
    fun songs(json: String): Pair<List<Subsonic.Song>, Int> {
        val o = JSONObject(json)
        val arr = o.optJSONArray("Items") ?: return emptyList<Subsonic.Song>() to 0
        val list = (0 until arr.length()).mapNotNull { i ->
            val it = arr.optJSONObject(i) ?: return@mapNotNull null
            if (it.optString("Type", "Audio") != "Audio") return@mapNotNull null
            val id = Subsonic.clean(it.optString("Id"), 100).filter { c -> c.isLetterOrDigit() || c == '-' }
            if (id.isEmpty()) return@mapNotNull null
            val artists = it.optJSONArray("Artists")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            val artist = artists.filter { a -> a.isNotBlank() }.joinToString("; ").ifEmpty { it.optString("AlbumArtist") }
            val container = Subsonic.clean(it.optString("Container"), 20).substringBefore(',').lowercase().filter { c -> c.isLetterOrDigit() }
            // The album's picture when the song has none of its own.
            val cover = when {
                it.optJSONObject("ImageTags")?.has("Primary") == true -> id
                it.optString("AlbumPrimaryImageTag").isNotEmpty() -> Subsonic.clean(it.optString("AlbumId"), 100)
                else -> ""
            }
            Subsonic.Song(
                id = id,
                title = Subsonic.clean(it.optString("Name")).ifEmpty { "Unknown" },
                artist = Subsonic.clean(artist),
                album = Subsonic.clean(it.optString("Album")),
                durationSec = (it.optLong("RunTimeTicks", 0L) / 10_000_000L).coerceIn(0L, 24 * 3600L),
                size = 0L,
                suffix = container,
                contentType = mimeFor(container),
                createdSec = Subsonic.isoSeconds(it.optString("DateCreated")),
                path = Subsonic.clean(it.optString("Path"), 400),
                coverArt = cover.filter { c -> c.isLetterOrDigit() || c == '-' },
            )
        }
        return list to o.optInt("TotalRecordCount", list.size)
    }

    fun mimeFor(container: String): String = when (container) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "m4a", "mp4", "aac" -> "audio/mp4"
        "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/opus"
        "wav" -> "audio/wav"
        else -> "audio/mpeg"
    }
}

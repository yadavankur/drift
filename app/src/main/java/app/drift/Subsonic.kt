package app.drift

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The Subsonic API (Navidrome and friends), as plain functions with no Android parts, so they're
 * unit-tested. Everything a server sends is untrusted: sizes are capped and text is cleaned.
 */
object Subsonic {
    const val API_VERSION = "1.16.1"
    const val CLIENT = "drift"
    const val PAGE = 500
    const val MAX_PAGES = 400            // up to 200,000 songs
    const val MAX_BODY = 8L * 1024 * 1024 // per response

    data class Song(
        val id: String,
        val title: String,
        val artist: String,
        val album: String,
        val durationSec: Long,
        val size: Long,
        val suffix: String,
        val contentType: String,
        val createdSec: Long,
        val path: String,
        val coverArt: String = "",
    )

    /**
     * The address you typed, made safe: https only, no login or path tricks.
     * Returns the base URL ("https://host[:port][/sub]") or throws with a friendly message.
     */
    fun normaliseUrl(input: String): String {
        var s = input.trim().trimEnd('/')
        if (s.isEmpty()) throw IllegalArgumentException("Enter the server's address")
        if (!s.contains("://")) s = "https://$s"
        val u = runCatching { URI(s) }.getOrNull() ?: throw IllegalArgumentException("That address doesn't look right")
        if (!u.scheme.equals("https", ignoreCase = true)) throw IllegalArgumentException("Only https:// servers are allowed")
        val host = u.host ?: throw IllegalArgumentException("That address has no server name")
        if (u.userInfo != null) throw IllegalArgumentException("Put the username in its own box, not in the address")
        if (u.query != null || u.fragment != null) throw IllegalArgumentException("Leave out anything after ? or #")
        val port = if (u.port > 0) ":${u.port}" else ""
        val path = (u.path ?: "").trimEnd('/').removeSuffix("/rest")
        return "https://${host.lowercase()}$port$path"
    }

    /** Text from a server: no control characters, trimmed, at most [max] characters. */
    fun clean(s: String?, max: Int = 200): String =
        s.orEmpty().filter { !it.isISOControl() }.trim().take(max)

    fun randomSalt(): String {
        val b = ByteArray(12).also { SecureRandom().nextBytes(it) }
        return b.joinToString("") { "%02x".format(it) }
    }

    /** Subsonic's legacy login: md5(password + salt). Weak, so it's only ever sent over HTTPS. */
    fun token(password: String, salt: String): String =
        MessageDigest.getInstance("MD5").digest((password + salt).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** Query parameters that prove who we are, for an API key or for user + password. */
    fun authParams(user: String, apiKey: String?, password: String?, salt: String = randomSalt()): List<Pair<String, String>> {
        val common = listOf("v" to API_VERSION, "c" to CLIENT, "f" to "json")
        return when {
            !apiKey.isNullOrEmpty() -> common + ("apiKey" to apiKey)
            !password.isNullOrEmpty() -> common + listOf("u" to user, "t" to token(password, salt), "s" to salt)
            else -> throw IllegalStateException("No login saved for this server")
        }
    }

    /** The inner object of a reply, or an exception with the server's message. */
    fun body(json: String): JSONObject {
        val root = JSONObject(json).optJSONObject("subsonic-response") ?: throw IllegalStateException("Not a Subsonic server")
        if (root.optString("status") != "ok") {
            val err = root.optJSONObject("error")
            val code = err?.optInt("code") ?: 0
            val msg = clean(err?.optString("message"), 120)
            throw IllegalStateException(
                when (code) {
                    40, 41, 44 -> "Wrong username, password or API key"
                    42, 43 -> "This server doesn't accept that way of signing in"
                    50 -> "This account isn't allowed to do that"
                    else -> msg.ifEmpty { "The server said no (code $code)" }
                },
            )
        }
        return root
    }

    /** The songs in a search3 reply (one page). */
    fun songs(json: String): List<Song> {
        val r = body(json).optJSONObject("searchResult3") ?: return emptyList()
        val arr: JSONArray = r.optJSONArray("song") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (o.optBoolean("isVideo", false)) return@mapNotNull null
            val id = clean(o.optString("id"), 100).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Song(
                id = id,
                title = clean(o.optString("title")).ifEmpty { "Unknown" },
                artist = clean(o.optString("artist")),
                album = clean(o.optString("album")),
                durationSec = o.optLong("duration", 0L).coerceIn(0L, 24 * 3600L),
                size = o.optLong("size", 0L).coerceAtLeast(0L),
                suffix = clean(o.optString("suffix"), 10).lowercase().filter { it.isLetterOrDigit() },
                contentType = clean(o.optString("contentType"), 60).takeIf { it.startsWith("audio/") } ?: "audio/mpeg",
                createdSec = isoSeconds(o.optString("created")),
                path = clean(o.optString("path"), 400),
                coverArt = clean(o.optString("coverArt"), 100),
            )
        }
    }

    /** "2024-03-01T10:20:30.000Z" → seconds since 1970 (0 if missing or odd). */
    fun isoSeconds(s: String?): Long = runCatching {
        java.time.OffsetDateTime.parse(s).toEpochSecond()
    }.recoverCatching { java.time.Instant.parse(s).epochSecond }.getOrDefault(0L)
}

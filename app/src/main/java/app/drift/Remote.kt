package app.drift

import android.content.Context
import android.net.Uri
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Music servers (#56): Navidrome and other Subsonic-API servers, shared by every listener on this
 * phone. servers.json holds names, addresses, usernames and pinned certificates (no secrets, so it
 * can be backed up). Logins live in [Secrets]. Each server's song list is cached in
 * remote_<id>.cache so the library opens instantly and works offline.
 */
object Remote {
    data class Server(
        val id: String,
        val name: String,
        val url: String,
        val user: String,
        /** True: signs in with an API key. False: username + password (Subsonic token). */
        val apiKey: Boolean,
        /** Confirmed self-signed certificate fingerprints, for trust on first use. */
        val pins: List<String> = emptyList(),
        /** "subsonic" (Navidrome and friends) or "jellyfin". */
        val type: String = SUBSONIC,
        /** Jellyfin only: the signed-in user's id and this phone's device id (not secrets). */
        val userId: String = "",
        val deviceId: String = "",
    ) {
        val host: String get() = Uri.parse(url).host.orEmpty().lowercase()
        val isJellyfin: Boolean get() = type == JELLYFIN
    }

    const val SUBSONIC = "subsonic"
    const val JELLYFIN = "jellyfin"
    /** Another phone running Drift's Share on Wi-Fi (#60): Subsonic API, paired with its code. */
    const val DRIFT = "drift"

    const val SCHEME = "drift-remote"
    private const val FILE = "servers.json"
    private var servers: List<Server>? = null

    // ---------- Servers ----------

    @Synchronized
    fun servers(context: Context): List<Server> = servers ?: runCatching {
        val a = JSONArray(File(context.filesDir, FILE).readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Server(
                o.getString("id"), o.getString("name"), o.getString("url"), o.optString("user"),
                o.optBoolean("apiKey"),
                o.optJSONArray("pins")?.let { p -> (0 until p.length()).map { p.getString(it) } }.orEmpty(),
                o.optString("type", SUBSONIC), o.optString("userId"), o.optString("deviceId"),
            )
        }
    }.getOrElse { emptyList() }.also { servers = it; syncPins(it) }

    @Synchronized
    private fun save(context: Context, list: List<Server>) {
        val a = JSONArray()
        list.forEach { s ->
            a.put(JSONObject().put("id", s.id).put("name", s.name).put("url", s.url).put("user", s.user)
                .put("apiKey", s.apiKey).put("pins", JSONArray(s.pins))
                .put("type", s.type).put("userId", s.userId).put("deviceId", s.deviceId))
        }
        val f = File(context.filesDir, FILE)
        val tmp = File(context.filesDir, "$FILE.tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(f)
        servers = list
        syncPins(list)
    }

    private fun syncPins(list: List<Server>) {
        Trust.pins = list.groupBy { it.host }.mapValues { (_, v) -> v.flatMap { it.pins }.toSet() }
    }

    fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    /** Saves a server and its login (API key, password or token), replacing one with the same id. */
    fun put(context: Context, s: Server, secret: String) {
        Secrets.put(context, "srv:${s.id}:secret", secret)
        save(context, servers(context).filter { it.id != s.id } + s)
    }

    /**
     * Signs in and saves the server. Subsonic keeps the API key or password (its protocol needs it).
     * Jellyfin swaps the password for a token straight away and keeps only the token.
     */
    fun signIn(context: Context, s: Server, secret: String): Server {
        if (s.type == DRIFT) {
            // Saved first so a just-trusted certificate is pinned; then swap the code for a long key.
            save(context, servers(context).filter { it.id != s.id } + s)
            val req = Request.Builder().url("${s.url}/pair")
                .post("code=${secret.filter { it.isDigit() }.take(6)}".toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                .build()
            val key = Trust.client.newCall(req).execute().use { r ->
                when {
                    r.code == 401 -> throw IllegalStateException("Wrong code")
                    r.code == 429 -> throw IllegalStateException("Too many wrong codes: wait 5 minutes")
                    !r.isSuccessful -> throw IllegalStateException("The phone replied ${r.code}")
                }
                JSONObject(r.body!!.source().also { if (it.request(4097)) throw IllegalStateException("Odd reply") }.readUtf8())
                    .optString("key").filter { it.isLetterOrDigit() }
            }
            if (key.length != 64) throw IllegalStateException("The phone didn't pair")
            val paired = s.copy(apiKey = true, user = "")
            put(context, paired, key)
            return paired
        }
        if (!s.isJellyfin) {
            put(context, s, secret)
            return s
        }
        val dev = s.deviceId.ifEmpty { newId() + newId() }
        // Saved first (without a login) so a just-trusted certificate is already pinned for the sign-in call.
        save(context, servers(context).filter { it.id != s.id } + s.copy(deviceId = dev))
        val req = Request.Builder().url("${s.url}/Users/AuthenticateByName")
            .header("Authorization", Jellyfin.authHeader(dev))
            .post(Jellyfin.loginBody(s.user, secret).toRequestBody("application/json".toMediaType()))
            .build()
        val (userId, token) = Jellyfin.login(call(req))
        val signed = s.copy(userId = userId, deviceId = dev)
        put(context, signed, token)
        return signed
    }

    /** Forgets a server: its login, its song list and its cached audio. */
    fun remove(context: Context, id: String) {
        Secrets.removeAll(context, "srv:$id:")
        cacheFile(context, id).delete()
        Streams.wipe(context, id)
        Offline.wipe(context, id)
        save(context, servers(context).filter { it.id != id })
        tracksCache = null
        Catalog.invalidate()
        version.intValue++
    }

    private fun secret(context: Context, s: Server): String? = Secrets.get(context, "srv:${s.id}:secret")

    private fun auth(context: Context, s: Server): List<Pair<String, String>> {
        val secret = secret(context, s) ?: throw IllegalStateException("Sign in to ${s.name} again")
        return Subsonic.authParams(s.user, if (s.apiKey) secret else null, if (s.apiKey) null else secret)
    }

    private fun endpoint(context: Context, s: Server, method: String, extra: List<Pair<String, String>> = emptyList()): HttpUrl {
        val b = "${s.url}/rest/$method".toHttpUrl().newBuilder()
        (auth(context, s) + extra).forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    /** GET with a size cap; returns the text. Never logs the URL (it carries the login). */
    private fun get(url: HttpUrl): String = call(Request.Builder().url(url).build())

    /** Jellyfin: GET with the token in a header. */
    private fun jget(context: Context, s: Server, path: String, query: List<Pair<String, String>> = emptyList()): String {
        val b = "${s.url}$path".toHttpUrl().newBuilder()
        query.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return call(Request.Builder().url(b.build()).header("Authorization", jauth(context, s)).build())
    }

    private fun jauth(context: Context, s: Server): String =
        Jellyfin.authHeader(s.deviceId, secret(context, s) ?: throw IllegalStateException("Sign in to ${s.name} again"))

    private fun call(req: Request): String {
        Trust.client.newCall(req).execute().use { r ->
            if (r.code == 401) throw IllegalStateException("Wrong username or password (or the sign-in expired)")
            if (!r.isSuccessful) throw IllegalStateException("The server replied ${r.code}")
            val body = r.body ?: throw IllegalStateException("Empty reply")
            val src = body.source()
            if (src.request(Subsonic.MAX_BODY + 1)) throw IllegalStateException("The server's reply was too big")
            return src.readUtf8()
        }
    }

    /** Checks address and login. Throws with a friendly message (or a certificate error for trust on first use). */
    fun test(context: Context, s: Server) {
        if (s.isJellyfin) jget(context, s, "/System/Info") else Subsonic.body(get(endpoint(context, s, "ping.view")))
    }

    // ---------- Songs ----------

    private fun cacheFile(context: Context, id: String) = File(context.filesDir, "remote_$id.cache")

    /** Downloads the server's whole song list (in pages) and keeps it for offline use. Returns how many. */
    fun refresh(context: Context, s: Server): Int {
        val all = ArrayList<Subsonic.Song>()
        if (s.isJellyfin) for (page in 0 until Subsonic.MAX_PAGES) {
            val (songs, total) = Jellyfin.songs(jget(context, s, "/Items", listOf(
                "userId" to s.userId, "Recursive" to "true", "IncludeItemTypes" to "Audio",
                "Fields" to "DateCreated,Path", "SortBy" to "SortName",
                "StartIndex" to (page * Jellyfin.PAGE).toString(), "Limit" to Jellyfin.PAGE.toString(),
            )))
            all += songs
            if (songs.isEmpty() || (page + 1) * Jellyfin.PAGE >= total) break
        } else for (page in 0 until Subsonic.MAX_PAGES) {
            val songs = Subsonic.songs(get(endpoint(context, s, "search3.view", listOf(
                "query" to "", "artistCount" to "0", "albumCount" to "0",
                "songCount" to Subsonic.PAGE.toString(), "songOffset" to (page * Subsonic.PAGE).toString(),
            ))))
            all += songs
            if (songs.size < Subsonic.PAGE) break
        }
        val a = JSONArray()
        all.distinctBy { it.id }.forEach { g ->
            a.put(JSONObject().put("id", g.id).put("title", g.title).put("artist", g.artist).put("album", g.album)
                .put("dur", g.durationSec).put("size", g.size).put("suffix", g.suffix).put("type", g.contentType)
                .put("created", g.createdSec).put("path", g.path).put("cover", g.coverArt))
        }
        val f = cacheFile(context, s.id)
        val tmp = File(context.filesDir, f.name + ".tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(f)
        tracksCache = null
        context.getSharedPreferences("drift", Context.MODE_PRIVATE).edit()
            .putLong("srv_refreshed_${s.id}", System.currentTimeMillis()).apply()
        Catalog.invalidate()
        version.intValue++
        return a.length()
    }

    /** Bumps whenever a server's song list changes, so the library reloads. */
    val version = androidx.compose.runtime.mutableIntStateOf(0)

    /** Refreshes song lists older than a day, on Wi-Fi only, then updates the offline copies. Call off the main thread. */
    fun autoRefresh(context: Context) {
        if (!Features.serversOn(context) || servers(context).isEmpty()) return
        if (Offline.unmetered(context)) {
            val p = context.getSharedPreferences("drift", Context.MODE_PRIVATE)
            servers(context).forEach { s ->
                if (System.currentTimeMillis() - p.getLong("srv_refreshed_${s.id}", 0L) > 24 * 3600_000L) {
                    runCatching { refresh(context, s) }
                }
            }
        }
        runCatching { Offline.sync(context) }
    }

    // ---------- Cover art ----------

    /** Song id → (server, cover id), for [cover]. */
    private var covers: Map<Long, Pair<String, String>> = emptyMap()

    /**
     * The cover for a server song: bytes, or null when the server has none. Throws on a network
     * problem (so the caller can try again later rather than remember "no cover").
     */
    fun cover(context: Context, songId: Long): ByteArray? {
        tracks(context)
        val (sid, cover) = covers[songId] ?: return null
        if (cover.isEmpty()) return null
        val s = servers(context).firstOrNull { it.id == sid } ?: return null
        val req = if (s.isJellyfin) {
            Request.Builder().url("${s.url}/Items/$cover/Images/Primary?maxWidth=600").header("Authorization", jauth(context, s)).build()
        } else Request.Builder().url(endpoint(context, s, "getCoverArt.view", listOf("id" to cover, "size" to "600"))).build()
        Trust.client.newCall(req).execute().use { r ->
                if (r.code == 404) return null
                if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                if (r.header("Content-Type")?.startsWith("image/") != true) return null
                val src = r.body!!.source()
                if (src.request(5L * 1024 * 1024 + 1)) return null // too big to be a cover
                return src.readByteArray()
            }
    }

    private var tracksCache: List<Track>? = null

    /** Every server's songs as Drift tracks, from the saved lists (no network). */
    @Synchronized
    fun tracks(context: Context): List<Track> {
        tracksCache?.let { return it }
        val cov = HashMap<Long, Pair<String, String>>()
        val list = servers(context).flatMap { s ->
            runCatching {
                val a = JSONArray(cacheFile(context, s.id).readText())
                (0 until a.length()).map { i ->
                    val o = a.getJSONObject(i)
                    toTrack(s, o).also { t -> cov[t.id] = s.id to o.optString("cover") }
                }
            }.getOrElse { emptyList() }
        }
        covers = cov
        tracksCache = list
        return list
    }

    private fun toTrack(s: Server, o: JSONObject): Track {
        val songId = o.getString("id")
        val key = "srv:${s.id}:$songId"
        val title = Names.clean(o.optString("title"))
        val artist = o.optString("artist")
        val album = o.optString("album")
        val folder = "☁ ${s.name}/"
        val parts = SongLine.of(title, artist.ifEmpty { null }, album.ifEmpty { null }, folder, null)
        val suffix = o.optString("suffix")
        val fileName = o.optString("path").substringAfterLast('/').ifEmpty { if (suffix.isEmpty()) title else "$title.$suffix" }
        return Track(
            id = stableId(key),
            title = title,
            subtitle = parts.line,
            search = "$title ${parts.line} $artist $album".lowercase(),
            durationMs = o.optLong("dur") * 1000,
            addedSec = o.optLong("created"),
            uri = Uri.Builder().scheme(SCHEME).authority(s.id).appendPath(songId).build(),
            folder = folder,
            fileName = fileName,
            sizeBytes = o.optLong("size"),
            mime = o.optString("type", "audio/mpeg"),
            key = key,
            artist = artist,
            album = album,
            albumShown = parts.album,
            folderShown = parts.folder,
            underTitle = parts.underTitle,
        )
    }

    /** A negative id that's the same every time for the same song (local MediaStore ids are positive). */
    fun stableId(key: String): Long {
        var h = 1125899906842597L
        key.forEach { h = 31 * h + it.code }
        return -1L - (h and 0x3FFF_FFFF_FFFF_FFFFL)
    }

    /**
     * drift-remote://<server>/<song> → the real address plus headers, with a fresh login, made at
     * the last moment and never stored. Jellyfin's token goes in a header, never the address.
     */
    fun streamRequest(context: Context, uri: Uri): Pair<Uri, Map<String, String>> {
        val s = servers(context).firstOrNull { it.id == uri.authority } ?: throw IllegalStateException("Server removed")
        val songId = uri.pathSegments.firstOrNull() ?: throw IllegalStateException("No song")
        if (s.isJellyfin) {
            val id = songId.filter { it.isLetterOrDigit() || it == '-' }
            return Uri.parse("${s.url}/Audio/$id/stream?static=true") to mapOf("Authorization" to jauth(context, s))
        }
        return Uri.parse(endpoint(context, s, "stream.view", listOf("id" to songId, "format" to "raw")).toString()) to emptyMap()
    }
}

/** A song from a music server rather than this phone (#56). */
val Track.isRemote: Boolean get() = key.startsWith("srv:")

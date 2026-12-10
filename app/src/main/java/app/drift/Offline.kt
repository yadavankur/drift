package app.drift

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import okhttp3.Request
import java.io.File

/**
 * Server songs kept on the phone for good (#56): everyone's ♥ songs that live on a music server,
 * downloaded on Wi-Fi only, into Drift's private storage. They play with no signal (the car) and get
 * measured for proper fades like phone songs. Unhearted songs are deleted again on the next sync.
 */
object Offline {
    const val MAX_BYTES = 4L * 1024 * 1024 * 1024

    fun enabled(context: Context) = prefs(context).getBoolean("offline_favs", true)
    fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean("offline_favs", on).apply()
    private fun prefs(context: Context) = context.getSharedPreferences("drift", Context.MODE_PRIVATE)

    /** Stream server songs over mobile data (on by default: the car needs it). */
    fun mobileAllowed(context: Context) = prefs(context).getBoolean("stream_mobile", true)
    fun setMobileAllowed(context: Context, on: Boolean) = prefs(context).edit().putBoolean("stream_mobile", on).apply()

    private fun dir(context: Context) = File(context.filesDir, "offline").apply { mkdirs() }

    private fun name(key: String) = key.replace(Regex("[^A-Za-z0-9_-]"), "_")

    fun fileFor(context: Context, key: String): File = File(dir(context), name(key) + ".audio")

    /** The kept copy for a drift-remote:// address, if there is one. */
    fun fileForUri(context: Context, uri: Uri): File? {
        val server = uri.authority ?: return null
        val song = uri.pathSegments.firstOrNull() ?: return null
        return fileFor(context, "srv:$server:$song").takeIf { it.exists() }
    }

    fun unmetered(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Every listener's hearted server songs. */
    private fun wanted(): Set<String> =
        PlaylistStore.peek()?.playlists.orEmpty()
            .filter { it.isAnyFavourites }
            .flatMap { p -> p.entries.map { it.key } }
            .filter { it.startsWith("srv:") }
            .toSet()

    /** Brings the kept copies in line with the hearts. Wi-Fi only; safe to call often. Returns how many were downloaded. */
    fun sync(context: Context): Int {
        val want = if (enabled(context)) wanted() else emptySet()
        // Drop copies nobody hearts any more.
        val keepNames = want.map { name(it) + ".audio" }.toSet()
        dir(context).listFiles()?.forEach { f -> if (f.name !in keepNames) f.delete() }
        if (want.isEmpty() || !unmetered(context)) return 0
        var used = dir(context).listFiles()?.sumOf { it.length() } ?: 0L
        var got = 0
        val byKey = Catalog.byKey(context)
        for (key in want) {
            val f = fileFor(context, key)
            if (f.exists()) continue
            val t = byKey[key] ?: continue
            if (used + t.sizeBytes > MAX_BYTES || !unmetered(context)) break
            val tmp = File(f.parentFile, f.name + ".part")
            val ok = runCatching {
                val (url, headers) = Remote.streamRequest(context, t.uri)
                val req = Request.Builder().url(url.toString()).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
                Trust.client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                    val type = r.header("Content-Type").orEmpty()
                    if (type.isNotEmpty() && !type.startsWith("audio/") && !type.startsWith("application/octet-stream")) {
                        throw IllegalStateException("Not audio")
                    }
                    r.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                }
                tmp.renameTo(f)
            }.getOrDefault(false)
            if (ok) { got++; used += f.length() } else tmp.delete()
        }
        return got
    }

    /** A removed server: delete its kept songs. */
    fun wipe(context: Context, serverId: String) {
        val prefix = name("srv:$serverId:")
        dir(context).listFiles()?.forEach { if (it.name.startsWith(prefix)) it.delete() }
    }
}

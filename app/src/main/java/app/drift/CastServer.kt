package app.drift

import android.content.Context
import android.net.ConnectivityManager
import java.io.BufferedReader
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors

/**
 * A tiny web server on the phone, only while casting: a Chromecast plays music by fetching it
 * over Wi-Fi, so each song (and its cover) gets an address like http://192.168.1.20:4xxxx/<secret>/t/<id>.
 * The random secret in every address keeps other devices on the network from browsing the library.
 */
object CastServer {
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()
    private val secret = UUID.randomUUID().toString().replace("-", "").take(16)
    private lateinit var app: Context

    @Synchronized
    fun start(context: Context) {
        app = context.applicationContext
        if (server?.isClosed == false) return
        val s = ServerSocket(0)
        server = s
        pool.execute {
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                pool.execute { runCatching { handle(c) }; runCatching { c.close() } }
            }
        }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
    }

    /** The phone's address on the Wi-Fi network. */
    private fun ip(): String? {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return null
        val lp = cm.getLinkProperties(cm.activeNetwork) ?: return null
        return lp.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    }

    private fun base(): String? {
        val s = server ?: return null
        val host = ip() ?: return null
        return "http://$host:${s.localPort}/$secret"
    }

    fun trackUrl(id: Long): String? = base()?.let { "$it/t/$id" }
    fun artUrl(id: Long): String? = base()?.let { "$it/a/$id" }

    private fun handle(c: Socket) {
        c.soTimeout = 30_000
        val input = BufferedReader(InputStreamReader(c.getInputStream()))
        val line = input.readLine() ?: return
        val parts = line.split(" ")
        if (parts.size < 2) return
        val method = parts[0]
        var range: String? = null
        while (true) {
            val h = input.readLine() ?: break
            if (h.isEmpty()) break
            if (h.startsWith("range:", ignoreCase = true)) range = h.substringAfter(":").trim()
        }
        val out = c.getOutputStream()
        val path = parts[1].split("/").filter { it.isNotEmpty() }
        if (path.size != 3 || path[0] != secret) return status(out, 404)
        val track = path[2].toLongOrNull()?.let { Catalog.byId(app)[it] } ?: return status(out, 404)
        when (path[1]) {
            "t" -> sendTrack(out, method, range, track)
            "a" -> {
                val bytes = runCatching {
                    app.contentResolver.openInputStream(ArtProvider.uriForTrack(track))?.use { it.readBytes() }
                }.getOrNull() ?: return status(out, 404)
                out.write(head(200, "image/png", bytes.size.toLong(), null))
                if (method != "HEAD") out.write(bytes)
            }
            else -> status(out, 404)
        }
        out.flush()
    }

    private fun sendTrack(out: OutputStream, method: String, range: String?, t: Track) {
        if (t.isRemote) return sendRemote(out, method, range, t)
        val afd = app.contentResolver.openAssetFileDescriptor(t.uri, "r") ?: return status(out, 404)
        afd.use {
            val total = if (afd.length >= 0) afd.length else afd.parcelFileDescriptor.statSize
            var start = 0L
            var end = total - 1
            var code = 200
            if (range != null && range.startsWith("bytes=")) {
                val (a, b) = range.removePrefix("bytes=").split(",")[0].split("-").let { it[0] to it.getOrElse(1) { "" } }
                if (a.isNotEmpty()) {
                    start = a.toLong()
                    if (b.isNotEmpty()) end = minOf(b.toLong(), total - 1)
                } else if (b.isNotEmpty()) {
                    start = (total - b.toLong()).coerceAtLeast(0)
                }
                code = 206
                if (start > end) return status(out, 416)
            }
            val len = end - start + 1
            out.write(head(code, t.mime.ifBlank { "audio/mpeg" }, len, if (code == 206) "bytes $start-$end/$total" else null))
            if (method == "HEAD") return
            FileInputStream(afd.fileDescriptor).use { fis ->
                fis.channel.position(afd.startOffset + start)
                val buf = ByteArray(64 * 1024)
                var left = len
                while (left > 0) {
                    val n = fis.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    left -= n
                }
            }
        }
    }

    private fun head(code: Int, type: String, len: Long, contentRange: String?): ByteArray {
        val reason = mapOf(200 to "OK", 206 to "Partial Content", 404 to "Not Found", 416 to "Range Not Satisfiable")[code] ?: "OK"
        val sb = StringBuilder("HTTP/1.1 $code $reason\r\n")
        sb.append("Content-Type: $type\r\n")
        if (len >= 0) sb.append("Content-Length: $len\r\n")
        sb.append("Accept-Ranges: bytes\r\n")
        sb.append("Access-Control-Allow-Origin: *\r\nConnection: close\r\n")
        if (contentRange != null) sb.append("Content-Range: $contentRange\r\n")
        sb.append("\r\n")
        return sb.toString().toByteArray()
    }

    private fun status(out: OutputStream, code: Int) {
        out.write(head(code, "text/plain", 0, null))
    }

    /**
     * A song from a music server (#56): the phone fetches it (from its cache when it can) and passes
     * it on, so the server's login never reaches the TV. Same secret path and Range rules as phone songs.
     */
    private fun sendRemote(out: OutputStream, method: String, range: String?, t: Track) {
        val total = t.sizeBytes
        var start = 0L
        var end = if (total > 0) total - 1 else -1L
        var code = 200
        if (range != null && range.startsWith("bytes=") && total > 0) {
            val (a, b) = range.removePrefix("bytes=").split(",")[0].split("-").let { it[0] to it.getOrElse(1) { "" } }
            if (a.isNotEmpty()) {
                start = a.toLongOrNull() ?: 0L
                if (b.isNotEmpty()) end = minOf(b.toLongOrNull() ?: end, total - 1)
            } else if (b.isNotEmpty()) {
                start = (total - (b.toLongOrNull() ?: 0L)).coerceAtLeast(0)
            }
            code = 206
            if (start > end) return status(out, 416)
        }
        val len = if (end >= 0) end - start + 1 else -1L
        val type = t.mime.ifBlank { "audio/mpeg" }
        if (method == "HEAD") {
            out.write(head(code, type, len, if (code == 206) "bytes $start-$end/$total" else null))
            return
        }
        val ds = Streams.factory(app).createDataSource()
        try {
            ds.open(androidx.media3.datasource.DataSpec.Builder().setUri(t.uri).setPosition(start)
                .setLength(if (len > 0) len else androidx.media3.common.C.LENGTH_UNSET.toLong()).build())
            out.write(head(code, type, len, if (code == 206) "bytes $start-$end/$total" else null))
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ds.read(buf, 0, buf.size)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        } catch (e: Exception) {
            runCatching { status(out, 502) }
        } finally {
            runCatching { ds.close() }
        }
    }
}

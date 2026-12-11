package app.drift

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toArgb
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.security.auth.x500.X500Principal

/**
 * Share this phone's music on home Wi-Fi (bold setting): anyone on the same Wi-Fi opens an https
 * address in a browser, types the 6-digit code shown on this phone, and gets a small read-only
 * player. Phone songs only (never a music server's), never on mobile data, stops by itself.
 *
 * Security: HTTPS with a key made in the Android Keystore (browsers warn once: a phone can't get a
 * publicly trusted certificate); only addresses on the local network may connect; the code is
 * new each time, wrong guesses lock out; sessions are random 256-bit tokens in an HttpOnly, Secure,
 * SameSite=Strict cookie; nothing can be changed; strict security headers on every reply.
 */
object ShareServer {
    data class State(val url: String, val code: String, val until: Long, val fingerprint: String)

    /** Null when not sharing. */
    val state = mutableStateOf<State?>(null)

    private const val ALIAS = "drift_share_tls_v1"
    private const val PORT = 4545
    private const val MAX_CLIENTS = 12

    private var server: SSLServerSocket? = null
    private var pool = Executors.newCachedThreadPool()
    private val active = AtomicInteger(0)
    private val sessions = ConcurrentHashMap<String, Long>()
    private val failures = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val totalFailures = AtomicInteger(0)
    /** Signed-in devices (by address) and when each last fetched something, for the notification (#63). */
    private val seen = ConcurrentHashMap<String, Long>()
    private lateinit var app: Context
    private var code = ""

    // ---------- TLS key and certificate ----------

    private fun keyEntry(): Pair<PrivateKey, X509Certificate> {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(ALIAS)) {
            val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            val now = System.currentTimeMillis()
            gen.initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(X500Principal("CN=Drift on this phone"))
                    .setCertificateSerialNumber(BigInteger(63, SecureRandom()))
                    .setCertificateNotBefore(Date(now - 86_400_000L))
                    .setCertificateNotAfter(Date(now + 10L * 365 * 86_400_000L))
                    .build(),
            )
            gen.generateKeyPair()
        }
        val key = ks.getKey(ALIAS, null) as PrivateKey
        val cert = ks.getCertificate(ALIAS) as X509Certificate
        return key to cert
    }

    /** Also used by the remote control (#67): the same key, so one fingerprint per phone. */
    internal fun sslContext(): Pair<SSLContext, String> {
        val (key, cert) = keyEntry()
        val km = object : X509ExtendedKeyManager() {
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = null
            override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = null
            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf("drift")
            override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = "drift"
            override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = "drift"
            override fun getCertificateChain(alias: String?) = arrayOf(cert)
            override fun getPrivateKey(alias: String?) = key
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(arrayOf(km), null, SecureRandom())
        return ctx to Trust.fingerprint(cert)
    }

    // ---------- Wi-Fi only ----------

    /** This phone's IPv4 address on Wi-Fi, or null when not on Wi-Fi. */
    fun wifiAddress(context: Context): Inet4Address? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(net) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null
        return cm.getLinkProperties(net)?.linkAddresses?.map { it.address }?.filterIsInstance<Inet4Address>()
            ?.firstOrNull { it.isSiteLocalAddress }
    }

    /** Only devices on the home network (and this phone) may connect. */
    private fun localClient(a: InetAddress): Boolean =
        a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress

    // ---------- Start / stop ----------

    @Synchronized
    fun start(context: Context, minutes: Int): String? {
        app = context.applicationContext
        if (server != null) return null
        val ip = wifiAddress(app) ?: return "Connect to Wi-Fi first (sharing never runs on mobile data)"
        val (ctx, fp) = runCatching { sslContext() }.getOrElse { return "This phone couldn't set up HTTPS" }
        var port = PORT
        var sock: SSLServerSocket? = null
        while (sock == null && port < PORT + 10) {
            sock = runCatching { ctx.serverSocketFactory.createServerSocket(port, 16, ip) as SSLServerSocket }.getOrNull()
            if (sock == null) port++
        }
        val s = sock ?: return "Couldn't open a port"
        s.enabledProtocols = s.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
        server = s
        sessions.clear(); failures.clear(); totalFailures.set(0); seen.clear()
        code = (100000 + SecureRandom().nextInt(900000)).toString()
        if (pool.isShutdown) pool = Executors.newCachedThreadPool()
        state.value = State("https://${ip.hostAddress}:$port", code, System.currentTimeMillis() + minutes * 60_000L, fp)
        Thread({ acceptLoop(s) }, "drift-share").start()
        advertise(port)
        return null
    }

    @Synchronized
    fun stop() {
        unadvertise()
        runCatching { server?.close() }
        server = null
        sessions.clear()
        seen.clear()
        code = ""
        state.value = null
    }

    private fun acceptLoop(s: SSLServerSocket) {
        while (!s.isClosed) {
            val c = try { s.accept() } catch (e: SocketException) { break } catch (e: Exception) { continue }
            if (!localClient(c.inetAddress) || active.get() >= MAX_CLIENTS) { runCatching { c.close() }; continue }
            active.incrementAndGet()
            pool.execute {
                try { c.use { handle(it) } } catch (_: Exception) { } finally {
                    active.decrementAndGet()
                    // A long song download just ended: that device was still listening.
                    runCatching { c.inetAddress?.hostAddress?.let { ip -> if (seen.containsKey(ip)) seen[ip] = System.currentTimeMillis() } }
                }
            }
        }
    }

    // ---------- HTTP ----------

    private class Req(val method: String, val path: String, val headers: Map<String, String>, val body: String)

    private fun readLine(i: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = i.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > 4096) throw IllegalStateException("line too long")
        }
    }

    private fun read(c: Socket): Req? {
        c.soTimeout = 20_000
        val i = BufferedInputStream(c.getInputStream())
        val first = readLine(i) ?: return null
        val parts = first.split(" ")
        if (parts.size < 3) return null
        val headers = HashMap<String, String>()
        repeat(60) {
            val h = readLine(i) ?: return@repeat
            if (h.isEmpty()) return Req(parts[0], parts[1], headers, readBody(i, headers))
            val k = h.substringBefore(':').trim().lowercase()
            headers[k] = h.substringAfter(':', "").trim()
        }
        return null
    }

    private fun readBody(i: InputStream, h: Map<String, String>): String {
        val n = h["content-length"]?.toIntOrNull()?.coerceIn(0, 512) ?: 0
        val buf = ByteArray(n)
        var got = 0
        while (got < n) { val r = i.read(buf, got, n - got); if (r < 0) break; got += r }
        return String(buf, 0, got, Charsets.UTF_8)
    }

    private fun head(code: Int, type: String, len: Long, extra: List<String> = emptyList()): ByteArray {
        val reason = mapOf(200 to "OK", 206 to "Partial Content", 303 to "See Other", 401 to "Unauthorized",
            404 to "Not Found", 405 to "Method Not Allowed", 416 to "Range Not Satisfiable", 429 to "Too Many Requests")[code] ?: "OK"
        val sb = StringBuilder("HTTP/1.1 $code $reason\r\n")
        sb.append("Content-Type: $type\r\n")
        if (len >= 0) sb.append("Content-Length: $len\r\n")
        sb.append("Connection: close\r\n")
        sb.append("X-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\n")
        sb.append("Strict-Transport-Security: max-age=600\r\nCache-Control: no-store\r\n")
        sb.append("Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; media-src 'self'; font-src 'self'; connect-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'\r\n")
        extra.forEach { sb.append(it).append("\r\n") }
        sb.append("\r\n")
        return sb.toString().toByteArray()
    }

    private fun send(o: OutputStream, code: Int, type: String, body: ByteArray, extra: List<String> = emptyList()) {
        o.write(head(code, type, body.size.toLong(), extra)); o.write(body); o.flush()
    }

    private fun mark(c: Socket) {
        c.inetAddress?.hostAddress?.let { seen[it] = System.currentTimeMillis() }
    }

    /** Devices that signed in and fetched songs or the library in the last few minutes. */
    fun listeners(): Int {
        val since = System.currentTimeMillis() - LISTENING_MS
        seen.entries.removeIf { it.value < since }
        return seen.size
    }

    private const val LISTENING_MS = 5 * 60_000L

    private fun session(r: Req): Boolean {
        val tok = r.headers["cookie"].orEmpty().split(";").map { it.trim() }
            .firstOrNull { it.startsWith("drift=") }?.substringAfter("=") ?: return false
        val until = sessions[tok] ?: return false
        return until > System.currentTimeMillis()
    }

    private fun handle(c: Socket) {
        val r = read(c) ?: return
        val o = c.getOutputStream()
        val st = state.value ?: return
        if (System.currentTimeMillis() > st.until) { stop(); return }
        val path = r.path.substringBefore('?')
        when {
            path == "/app.css" -> send(o, 200, "text/css; charset=utf-8", ShareWeb.CSS.toByteArray())
            path == "/app.js" -> send(o, 200, "text/javascript; charset=utf-8", ShareWeb.JS.toByteArray())
            // A listener's skin colours and fonts (#71): public, like app.css, so the sign-in page matches.
            path == "/skin.css" -> send(o, 200, "text/css; charset=utf-8", skinCss(query(r)["p"]).toByteArray())
            path.startsWith("/f/") -> font(o, path.removePrefix("/f/"))
            path == "/login" && r.method == "POST" -> login(c, o, r)
            // Drift to Drift (#60): pair once with the code, then the Subsonic API with the key it gives.
            path == "/pair" && r.method == "POST" -> pair(c, o, r)
            path.startsWith("/rest/") -> subsonic(o, r, path.removePrefix("/rest/").removeSuffix(".view"), c)
            path == "/" -> send(o, 200, "text/html; charset=utf-8",
                (if (session(r)) ShareWeb.APP else ShareWeb.LOGIN).toByteArray())
            !session(r) -> send(o, 401, "text/plain", "Sign in first".toByteArray())
            r.method != "GET" && r.method != "HEAD" -> send(o, 405, "text/plain", ByteArray(0))
            path == "/api/library" -> { mark(c); send(o, 200, "application/json", library().toByteArray()) }
            path == "/api/weights" -> send(o, 200, "application/json", weights(query(r)["p"]).toByteArray())
            path.startsWith("/s/") -> { mark(c); song(o, r, path.removePrefix("/s/")) }
            path.startsWith("/a/") -> art(o, path.removePrefix("/a/"))
            else -> send(o, 404, "text/plain", ByteArray(0))
        }
    }

    private fun login(c: Socket, o: OutputStream, r: Req) {
        val ip = c.inetAddress.hostAddress ?: "?"
        val now = System.currentTimeMillis()
        val (n, at) = failures[ip] ?: (0 to 0L)
        if (n >= 5 && now - at < 5 * 60_000L) return send(o, 429, "text/plain", "Too many wrong codes. Wait 5 minutes.".toByteArray())
        val typed = r.body.substringAfter("code=", "").substringBefore('&').filter { it.isDigit() }.take(6)
        val ok = code.isNotEmpty() && typed.length == 6 &&
            java.security.MessageDigest.isEqual(typed.toByteArray(), code.toByteArray())
        if (!ok) {
            failures[ip] = (if (now - at > 5 * 60_000L) 1 else n + 1) to now
            // Someone guessing hard: stop sharing altogether.
            if (totalFailures.incrementAndGet() >= 30) { stop(); return }
            return send(o, 303, "text/plain", ByteArray(0), listOf("Location: /?wrong=1"))
        }
        failures.remove(ip)
        val tok = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        sessions[tok] = state.value?.until ?: now
        send(o, 303, "text/plain", ByteArray(0), listOf(
            "Set-Cookie: drift=$tok; Path=/; HttpOnly; Secure; SameSite=Strict",
            "Location: /",
        ))
    }

    /** Phone songs and lists only (a music server's songs are never passed on). */
    private fun library(): String {
        val tracks = Catalog.base(app).filter { !it.isRemote }
        val ids = tracks.map { it.id }.toSet()
        val pirateDay = (0 until Profiles.COUNT).any { SkinStore.pirateFor(app, it) }
        val songs = JSONArray()
        tracks.forEach { t ->
            val j = JSONObject().put("id", t.id).put("t", t.title).put("s", t.subtitle).put("d", t.durationMs / 1000)
            // Pirate titles are for showing only: search still uses the normal title (#71).
            if (pirateDay) j.put("r", Seasonal.pirate(t.title))
            songs.put(j)
        }
        val lists = JSONArray()
        PlaylistStore.peek()?.let { store ->
            val byId = Catalog.byId(app)
            val byKey = Catalog.byKey(app)
            store.playlists.forEach { p ->
                val ls = store.resolve(p, byId, byKey, tracks).map { it.id }.filter { it in ids }
                if (ls.isNotEmpty()) lists.put(JSONObject().put("n", p.name).put("ids", JSONArray(ls)))
            }
        }
        return JSONObject().put("songs", songs).put("lists", lists).put("who", who())
            .put("day", SkinStore.festival?.emoji ?: "").toString()
    }

    /** Who can listen (#71): the phone's listeners and Guest, as the phone shows them. No passwords. */
    private fun who(): JSONArray = JSONArray().also { a ->
        val people = if (Profiles.solo.value) listOf(0) else (0 until Profiles.COUNT).toList()
        people.forEach { i ->
            val name = Profiles.name(i)
            val emoji = emojiAvatar(i)
            val plain = emoji?.let { name.removePrefix(it).trim() }?.ifEmpty { null } ?: name
            a.put(JSONObject().put("i", i).put("n", plain).put("e", emoji ?: "")
                .put("c", hex(listenerArgb(i).takeIf { i != Profiles.GUEST } ?: 0xFFECEFF5.toInt()))
                .put("m", SkinStore.webSkin(app, i).emblem).put("r", SkinStore.pirateFor(app, i)))
        }
    }

    private fun hex(argb: Int) = "#%06X".format(argb and 0xFFFFFF)

    private fun profileOf(p: String?): Int = p?.toIntOrNull()?.takeIf { it in 0 until Profiles.COUNT } ?: 0

    /** The listener's skin as CSS variables. Only hex colours and fixed font names go in, never skin text. */
    private fun skinCss(p: String?): String {
        val skin = SkinStore.webSkin(app, profileOf(p))
        val c = skin.colors
        fun h(x: androidx.compose.ui.graphics.Color) = hex(x.toArgb())
        val sb = StringBuilder(":root{")
        sb.append("color-scheme:").append(if (skin.isLight) "light" else "dark")
        sb.append(";--ink:").append(h(c.background)).append(";--deep:").append(h(c.surface))
        sb.append(";--coral:").append(h(c.accent)).append(";--amber:").append(h(c.accent2))
        sb.append(";--foam:").append(h(c.accent3)).append(";--mist:").append(h(c.textLo))
        sb.append(";--hi:").append(h(c.textHi))
        sb.append(";--title:").append(fontStack(skin.fonts.title)).append(";--text:").append(fontStack(skin.fonts.text)).append("}\n")
        (setOf(skin.fonts.title, skin.fonts.text)).forEach { f -> FONT_FILES[f]?.forEach { (file, bold) ->
            sb.append("@font-face{font-family:'drift-${f.id}';src:url(/f/$file.ttf) format('truetype');font-weight:")
                .append(if (bold) "700" else "400").append(";font-display:swap}\n")
        } }
        return sb.toString()
    }

    private fun fontStack(f: FontChoice): String = when (f) {
        FontChoice.Sans -> "system-ui,sans-serif"
        FontChoice.Serif -> "Georgia,serif"
        FontChoice.Mono -> "ui-monospace,monospace"
        else -> "'drift-${f.id}',system-ui,sans-serif"
    }

    /** Drift's bundled fonts (OFL), by the name the web page asks for. */
    private val FONT_FILES = mapOf(
        FontChoice.Orbitron to listOf("orbitron_regular" to false, "orbitron_bold" to true),
        FontChoice.Cinzel to listOf("cinzel_regular" to false, "cinzel_bold" to true),
        FontChoice.Bebas to listOf("bebas_regular" to false),
    )
    private val FONT_RES = mapOf(
        "orbitron_regular.ttf" to R.font.orbitron_regular, "orbitron_bold.ttf" to R.font.orbitron_bold,
        "cinzel_regular.ttf" to R.font.cinzel_regular, "cinzel_bold.ttf" to R.font.cinzel_bold,
        "bebas_regular.ttf" to R.font.bebas_regular,
    )

    private fun font(o: OutputStream, name: String) {
        val res = FONT_RES[name] ?: return send(o, 404, "text/plain", ByteArray(0))
        val bytes = runCatching { app.resources.openRawResource(res).use { it.readBytes() } }.getOrNull()
            ?: return send(o, 404, "text/plain", ByteArray(0))
        send(o, 200, "font/ttf", bytes, listOf("Cache-Control: max-age=86400"))
    }

    /**
     * One listener's smart-shuffle weights (#71), so the browser can shuffle the way Drift would
     * for them. Read-only: playing on the web never changes them. Guest shuffles plainly.
     */
    private fun weights(p: String?): String {
        val i = profileOf(p)
        val w = JSONObject()
        if (i == Profiles.GUEST) return JSONObject().put("w", w).toString()
        val tracks = Catalog.base(app).filter { !it.isRemote }
        val store = PlaylistStore.peek()
        val fav = store?.get(Profiles.favId(i))?.entries?.map { it.key }?.toSet().orEmpty()
        val inList = store?.playlistKeys().orEmpty()
        val byKey = Scores.peekWeights(app, i, tracks.map { it.key }, fav, inList)
        tracks.forEach { t -> w.put(t.id.toString(), Math.round((byKey[t.key] ?: 1.0) * 1000) / 1000.0) }
        return JSONObject().put("w", w).toString()
    }

    private fun track(id: String): Track? =
        id.toLongOrNull()?.takeIf { it >= 0 }?.let { Catalog.byId(app)[it] }?.takeIf { !it.isRemote }

    private fun song(o: OutputStream, r: Req, id: String) {
        val t = track(id) ?: return send(o, 404, "text/plain", ByteArray(0))
        val afd = app.contentResolver.openAssetFileDescriptor(t.uri, "r") ?: return send(o, 404, "text/plain", ByteArray(0))
        afd.use {
            val total = if (afd.length >= 0) afd.length else afd.parcelFileDescriptor.statSize
            var start = 0L
            var end = total - 1
            var code = 200
            val range = r.headers["range"]
            if (range != null && range.startsWith("bytes=")) {
                val (a, b) = range.removePrefix("bytes=").split(",")[0].split("-").let { it[0] to it.getOrElse(1) { "" } }
                if (a.isNotEmpty()) {
                    start = a.toLongOrNull() ?: 0L
                    if (b.isNotEmpty()) end = minOf(b.toLongOrNull() ?: end, total - 1)
                } else if (b.isNotEmpty()) start = (total - (b.toLongOrNull() ?: 0L)).coerceAtLeast(0)
                code = 206
                if (start > end) return send(o, 416, "text/plain", ByteArray(0))
            }
            val len = end - start + 1
            o.write(head(code, t.mime.ifBlank { "audio/mpeg" }, len,
                listOf("Accept-Ranges: bytes") + if (code == 206) listOf("Content-Range: bytes $start-$end/$total") else emptyList()))
            if (r.method == "HEAD") return
            java.io.FileInputStream(afd.fileDescriptor).use { fis ->
                fis.channel.position(afd.startOffset + start)
                val buf = ByteArray(64 * 1024)
                var left = len
                while (left > 0) {
                    val n = fis.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n <= 0) break
                    o.write(buf, 0, n)
                    left -= n
                }
            }
        }
    }

    private fun art(o: OutputStream, id: String) {
        val t = track(id) ?: return send(o, 404, "text/plain", ByteArray(0))
        val bytes = runCatching {
            app.contentResolver.openInputStream(ArtProvider.uriForTrack(t))?.use { it.readBytes() }
        }.getOrNull() ?: return send(o, 404, "text/plain", ByteArray(0))
        send(o, 200, "image/png", bytes, listOf("Cache-Control: private, max-age=86400"))
    }

    // ---------- Drift to Drift (#60) ----------

    /** A wrong code counts against this address (and everyone); true when the code is right. */
    private fun checkCode(o: OutputStream, ip: String, typed: String): Boolean? {
        val now = System.currentTimeMillis()
        val (n, at) = failures[ip] ?: (0 to 0L)
        if (n >= 5 && now - at < 5 * 60_000L) { send(o, 429, "text/plain", "Too many wrong codes. Wait 5 minutes.".toByteArray()); return null }
        val ok = code.isNotEmpty() && typed.length == 6 && java.security.MessageDigest.isEqual(typed.toByteArray(), code.toByteArray())
        if (!ok) {
            failures[ip] = (if (now - at > 5 * 60_000L) 1 else n + 1) to now
            if (totalFailures.incrementAndGet() >= 30) { stop(); return null }
            return false
        }
        failures.remove(ip)
        return true
    }

    private fun sha(s: String) = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Paired phones: only a hash of each key is kept (share_clients.bin, not backed up). */
    private fun clientsFile() = java.io.File(app.filesDir, "share_clients.bin")
    private fun clients(): MutableSet<String> = runCatching { clientsFile().readLines().filter { it.length == 64 }.toMutableSet() }
        .getOrElse { mutableSetOf() }

    fun forgetPaired(context: Context) { java.io.File(context.filesDir, "share_clients.bin").delete() }
    fun pairedCount(context: Context): Int =
        runCatching { java.io.File(context.filesDir, "share_clients.bin").readLines().count { it.length == 64 } }.getOrDefault(0)

    /** POST /pair code=123456 → {"key": "..."}: a long random key the other Drift keeps as its API key. */
    private fun pair(c: Socket, o: OutputStream, r: Req) {
        val typed = r.body.substringAfter("code=", "").substringBefore('&').filter { it.isDigit() }.take(6)
        when (checkCode(o, c.inetAddress.hostAddress ?: "?", typed)) {
            null -> return
            false -> return send(o, 401, "application/json", """{"error":"Wrong code"}""".toByteArray())
            true -> {
                val key = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
                synchronized(this) {
                    val set = clients(); set.add(sha(key)); clientsFile().writeText(set.joinToString("\n"))
                }
                send(o, 200, "application/json", JSONObject().put("key", key).toString().toByteArray())
            }
        }
    }

    private fun query(r: Req): Map<String, String> = r.path.substringAfter('?', "").split('&').mapNotNull {
        val k = it.substringBefore('=').takeIf { k -> k.isNotEmpty() } ?: return@mapNotNull null
        k to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
    }.toMap()

    private fun ok(o: OutputStream, body: JSONObject = JSONObject()) {
        val r = body.put("status", "ok").put("version", Subsonic.API_VERSION).put("type", "drift").put("openSubsonic", true)
        send(o, 200, "application/json", JSONObject().put("subsonic-response", r).toString().toByteArray())
    }

    private fun failed(o: OutputStream, code: Int, msg: String) {
        val r = JSONObject().put("status", "failed").put("version", Subsonic.API_VERSION)
            .put("error", JSONObject().put("code", code).put("message", msg))
        send(o, 200, "application/json", JSONObject().put("subsonic-response", r).toString().toByteArray())
    }

    /** Just enough of the Subsonic API for Drift (and other Subsonic apps): ping, search3, stream, getCoverArt. */
    private fun subsonic(o: OutputStream, r: Req, method: String, c: Socket) {
        val q = query(r)
        val key = q["apiKey"].orEmpty()
        if (key.length != 64 || sha(key) !in clients()) return failed(o, 44, "Pair with the code first")
        if (method == "stream" || method == "download" || method == "search3") mark(c)
        when (method) {
            "ping" -> ok(o)
            "search3" -> {
                val all = Catalog.base(app).filter { !it.isRemote }
                val query = q["query"].orEmpty().trim().trim('"').lowercase()
                val hits = if (query.isEmpty()) all else all.filter { it.search.contains(query) }
                val count = (q["songCount"]?.toIntOrNull() ?: 20).coerceIn(0, 500)
                val offset = (q["songOffset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
                val arr = JSONArray()
                hits.drop(offset).take(count).forEach { t ->
                    arr.put(JSONObject().put("id", t.id.toString()).put("title", t.title).put("artist", t.artist)
                        .put("album", t.album).put("duration", t.durationMs / 1000).put("size", t.sizeBytes)
                        .put("suffix", t.fileName.substringAfterLast('.', "").lowercase())
                        .put("contentType", t.mime.ifBlank { "audio/mpeg" })
                        .put("created", java.time.Instant.ofEpochSecond(t.addedSec).toString())
                        .put("path", t.folder + t.fileName).put("coverArt", t.id.toString()).put("isVideo", false))
                }
                ok(o, JSONObject().put("searchResult3", JSONObject().put("song", arr)))
            }
            "stream", "download" -> song(o, r, q["id"].orEmpty())
            "getCoverArt" -> art(o, q["id"].orEmpty())
            else -> failed(o, 0, "Not available on a Drift phone")
        }
    }

    // ---------- Found on the Wi-Fi by other Drifts ----------

    const val SERVICE_TYPE = "_drift._tcp."
    private var nsd: android.net.nsd.NsdManager.RegistrationListener? = null

    private fun advertise(port: Int) {
        val mgr = app.getSystemService(Context.NSD_SERVICE) as android.net.nsd.NsdManager
        val info = android.net.nsd.NsdServiceInfo().apply {
            serviceName = "Drift on ${android.os.Build.MODEL}"
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val l = object : android.net.nsd.NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: android.net.nsd.NsdServiceInfo) {}
            override fun onRegistrationFailed(i: android.net.nsd.NsdServiceInfo, e: Int) {}
            override fun onServiceUnregistered(i: android.net.nsd.NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: android.net.nsd.NsdServiceInfo, e: Int) {}
        }
        runCatching { mgr.registerService(info, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, l); nsd = l }
    }

    private fun unadvertise() {
        val l = nsd ?: return
        nsd = null
        if (::app.isInitialized) runCatching {
            (app.getSystemService(Context.NSD_SERVICE) as android.net.nsd.NsdManager).unregisterService(l)
        }
    }
}

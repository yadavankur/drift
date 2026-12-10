package app.drift

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket

/**
 * Remote control (#67), the playing phone's side: another Drift phone, paired once with a code,
 * can see what's playing and control it (play, pause, skip, seek, volume, ♥, start a list), while
 * this phone keeps playing to its speaker or Bluetooth.
 *
 * Safety:
 * - Off until switched on in the settings for the bold; runs only while Drift's player is running.
 * - Listens only on this phone's Wi-Fi address(es), and on its Tailscale address only when that's
 *   switched on too. Never on mobile data. Wi-Fi sockets accept only private addresses, the
 *   Tailscale socket only Tailscale addresses.
 * - HTTPS with the same Keystore key as Share on Wi-Fi; the remote pins that exact certificate.
 * - Pairing needs a 6-digit code that this phone shows for 3 minutes, for one phone; wrong codes lock out.
 * - Each paired phone gets its own 256-bit key; only a hash is kept (not backed up), and it can be forgotten.
 * - Plays only what the car could play here, through the same paths; never files, settings or data.
 */
object RemoteHost {
    interface Controls {
        /** What's playing now. Called on the main thread. */
        fun state(): JSONObject
        /** play, pause, toggle, next, prev, seek, back10, fwd10, shuffle, repeat, fav, vol. Main thread. */
        fun command(action: String, value: Long): Boolean
        /** The car's tree: children of [id] ("root" first). Main thread. */
        fun browse(id: String): JSONArray
        /** Plays a playable id from [browse], like a tap in the car. Main thread. */
        fun play(id: String): Boolean
    }

    data class Pairing(val code: String, val until: Long, val check: String)
    data class Controller(val hash: String, val name: String, val added: Long)

    const val PORT = 4546
    const val SERVICE_TYPE = "_driftremote._tcp."
    private const val MAX_CLIENTS = 8
    private const val PAIR_MS = 3 * 60_000L
    private const val FILE = "remote_controllers.bin"
    private const val PREF_TS = "remote_tailscale"

    /** True while listening. */
    val running = mutableStateOf(false)
    /** The pairing code on show, or null. */
    val pairing = mutableStateOf<Pairing?>(null)
    /** Also listen on Tailscale (off unless switched on). */
    val tailscale = mutableStateOf(false)
    /** Where it's listening now, for the screen ("192.168.1.20", "100.x.y.z (Tailscale)"). */
    val listening = mutableStateOf<List<String>>(emptyList())

    @Volatile private var controls: Controls? = null
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var pool = Executors.newCachedThreadPool()
    private var ticker: ScheduledExecutorService? = null
    private var ssl: SSLContext? = null
    private var fingerprint = ""
    /** Bound address → (socket, is it the Tailscale one). */
    private val binds = ConcurrentHashMap<String, Pair<SSLServerSocket, Boolean>>()
    private val active = AtomicInteger(0)
    private val failures = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val totalFailures = AtomicInteger(0)
    private var hashes: MutableSet<String>? = null

    // ---------- Lifecycle ----------

    /** Called by the playback service when it starts; listens if the setting is on. */
    fun attach(context: Context, c: Controls) {
        app = context.applicationContext
        controls = c
        tailscale.value = prefs().getBoolean(PREF_TS, false)
        sync()
    }

    /** Called when the playback service ends. */
    fun detach() {
        controls = null
        stop()
    }

    private fun prefs() = app.getSharedPreferences("drift", Context.MODE_PRIVATE)

    /** Starts or stops to match the setting. */
    @Synchronized
    fun sync() {
        if (!::app.isInitialized) return
        if (controls != null && Features.remoteOn(app)) start() else stop()
    }

    fun setTailscale(context: Context, on: Boolean) {
        context.getSharedPreferences("drift", Context.MODE_PRIVATE).edit().putBoolean(PREF_TS, on).apply()
        tailscale.value = on
        if (::app.isInitialized && running.value) ticker?.execute { rebind() }
    }

    @Synchronized
    private fun start() {
        if (running.value) return
        val (ctx, fp) = runCatching { ShareServer.sslContext() }.getOrElse { return }
        ssl = ctx
        fingerprint = fp
        failures.clear(); totalFailures.set(0)
        if (pool.isShutdown) pool = Executors.newCachedThreadPool()
        running.value = true
        ticker = Executors.newSingleThreadScheduledExecutor().also {
            // Wi-Fi and Tailscale come and go: re-check where to listen every 10 s.
            it.scheduleWithFixedDelay({ runCatching { rebind() } }, 0, 10, TimeUnit.SECONDS)
        }
    }

    @Synchronized
    fun stop() {
        if (!running.value && binds.isEmpty()) return
        unadvertise()
        ticker?.shutdownNow(); ticker = null
        binds.values.forEach { runCatching { it.first.close() } }
        binds.clear()
        pairing.value = null
        listening.value = emptyList()
        running.value = false
    }

    /** Opens a socket on each allowed address, and closes those that went away. */
    @Synchronized
    private fun rebind() {
        if (!running.value) return
        val want = HashMap<String, Pair<InetAddress, Boolean>>()
        RemoteNet.wifiAddresses(app).forEach { want[it.hostAddress!!] = it to false }
        if (tailscale.value) RemoteNet.tailscaleAddresses(app).forEach { want[it.hostAddress!!] = it to true }
        binds.keys.filter { it !in want }.forEach { k -> binds.remove(k)?.let { runCatching { it.first.close() } } }
        val ctx = ssl ?: return
        want.forEach { (k, v) ->
            if (binds.containsKey(k)) return@forEach
            var s: SSLServerSocket? = null
            var port = PORT
            while (s == null && port < PORT + 10) {
                s = runCatching { ctx.serverSocketFactory.createServerSocket(port, 16, v.first) as SSLServerSocket }.getOrNull()
                if (s == null) port++
            }
            val sock = s ?: return@forEach
            sock.enabledProtocols = sock.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
            binds[k] = sock to v.second
            Thread({ acceptLoop(sock, v.second) }, "drift-remote").start()
        }
        // Found by other Drifts on the Wi-Fi (on the Wi-Fi socket's port).
        val wifiPort = binds.values.firstOrNull { !it.second }?.first?.localPort
        if (wifiPort == null) unadvertise() else if (nsd == null) advertise(wifiPort)
        listening.value = binds.entries.sortedBy { it.value.second }.map { (k, v) ->
            "$k:${v.first.localPort}" + if (v.second) " (Tailscale)" else ""
        }
    }

    /** host:port for each place this phone is listening, so a paired remote can find it next time. */
    private fun addresses(): JSONArray = JSONArray().also { a ->
        binds.entries.sortedBy { it.value.second }.forEach { (k, v) -> a.put("$k:${v.first.localPort}") }
    }

    private fun acceptLoop(s: SSLServerSocket, isTailscale: Boolean) {
        while (!s.isClosed) {
            val c = try { s.accept() } catch (e: SocketException) { break } catch (e: Exception) { continue }
            if (!RemoteNet.allowed(c.inetAddress, isTailscale) || active.get() >= MAX_CLIENTS) {
                runCatching { c.close() }; continue
            }
            active.incrementAndGet()
            pool.execute {
                try { c.use { handle(it) } } catch (_: Exception) { } finally { active.decrementAndGet() }
            }
        }
    }

    // ---------- Pairing ----------

    /** Shows a code for 3 minutes; one phone can pair with it. */
    fun openPairing(): Pairing? {
        if (!running.value) return null
        failures.clear(); totalFailures.set(0)
        val p = Pairing((100000 + SecureRandom().nextInt(900000)).toString(), System.currentTimeMillis() + PAIR_MS, check(fingerprint))
        pairing.value = p
        return p
    }

    fun closePairing() { pairing.value = null }

    /** The first 4 bytes of the certificate's fingerprint, to compare on both phones. */
    fun check(fp: String): String = fp.split(':').take(4).joinToString(":")

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun file(context: Context) = File(context.filesDir, FILE)

    fun controllers(context: Context): List<Controller> = runCatching {
        val a = JSONArray(file(context).readText())
        (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("h").length == 64 }
            .map { Controller(it.getString("h"), it.optString("n", "A phone"), it.optLong("t")) }
    }.getOrElse { emptyList() }

    @Synchronized
    private fun saveControllers(context: Context, list: List<Controller>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("h", it.hash).put("n", it.name).put("t", it.added)) }
        val tmp = File(context.filesDir, "$FILE.tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(file(context))
        hashes = list.map { it.hash }.toMutableSet()
    }

    fun forget(context: Context, hash: String) = saveControllers(context, controllers(context).filter { it.hash != hash })

    private fun known(key: String): Boolean {
        if (key.length != 64 || !key.all { it in '0'..'9' || it in 'a'..'f' }) return false
        val set = hashes ?: controllers(app).map { it.hash }.toMutableSet().also { hashes = it }
        return sha(key) in set
    }

    private fun pair(c: Socket, o: OutputStream, r: Req) {
        val ip = c.inetAddress.hostAddress ?: "?"
        val now = System.currentTimeMillis()
        val p = pairing.value
        if (p == null || now > p.until) return json(o, 403, JSONObject().put("error", "Show a pairing code on the other phone first"))
        val (n, at) = failures[ip] ?: (0 to 0L)
        if (n >= 5 && now - at < 5 * 60_000L) return json(o, 429, JSONObject().put("error", "Too many wrong codes. Wait 5 minutes."))
        val form = form(r.body)
        val typed = form["code"].orEmpty().filter { it.isDigit() }.take(6)
        if (typed.length != 6 || !MessageDigest.isEqual(typed.toByteArray(), p.code.toByteArray())) {
            failures[ip] = (if (now - at > 5 * 60_000L) 1 else n + 1) to now
            if (totalFailures.incrementAndGet() >= 20) closePairing()
            return json(o, 401, JSONObject().put("error", "Wrong code"))
        }
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val name = Subsonic.clean(form["name"].orEmpty(), 40).ifBlank { "A phone" }
        synchronized(this) { saveControllers(app, controllers(app) + Controller(sha(key), name, now)) }
        closePairing() // one phone per code
        json(o, 200, JSONObject().put("key", key).put("name", hostName()).put("addr", addresses()))
    }

    fun hostName(): String = "Drift on ${android.os.Build.MODEL}"

    // ---------- Requests ----------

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
        c.soTimeout = 15_000
        val i = BufferedInputStream(c.getInputStream())
        val first = readLine(i) ?: return null
        val parts = first.split(" ")
        if (parts.size < 3) return null
        val headers = HashMap<String, String>()
        repeat(40) {
            val h = readLine(i) ?: return null
            if (h.isEmpty()) {
                val n = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 1024) ?: 0
                val buf = ByteArray(n)
                var got = 0
                while (got < n) { val k = i.read(buf, got, n - got); if (k < 0) break; got += k }
                return Req(parts[0], parts[1], headers, String(buf, 0, got, Charsets.UTF_8))
            }
            headers[h.substringBefore(':').trim().lowercase()] = h.substringAfter(':', "").trim()
        }
        return null
    }

    private fun form(s: String): Map<String, String> = s.split('&').mapNotNull {
        val k = it.substringBefore('=').takeIf { k -> k.isNotEmpty() } ?: return@mapNotNull null
        k to runCatching { java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
    }.toMap()

    private fun send(o: OutputStream, code: Int, type: String, body: ByteArray) {
        val reason = mapOf(200 to "OK", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found",
            405 to "Method Not Allowed", 429 to "Too Many Requests", 503 to "Service Unavailable")[code] ?: "OK"
        val h = "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n" +
            "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n\r\n"
        o.write(h.toByteArray()); o.write(body); o.flush()
    }

    private fun json(o: OutputStream, code: Int, body: JSONObject) =
        send(o, code, "application/json", body.toString().toByteArray())

    /** Runs [block] on the main thread (where the player lives) and waits a little for the answer. */
    private fun <T> onMain(block: () -> T): T? {
        val out = AtomicReference<T?>(null)
        val done = CountDownLatch(1)
        main.post { try { out.set(block()) } catch (_: Exception) { } finally { done.countDown() } }
        return if (done.await(4, TimeUnit.SECONDS)) out.get() else null
    }

    private fun state(): JSONObject? = onMain { controls?.state() }?.put("addr", addresses())?.put("name", hostName())

    private fun handle(c: Socket) {
        val r = read(c) ?: return
        val o = c.getOutputStream()
        val path = r.path.substringBefore('?')
        if (path == "/pair") return if (r.method == "POST") pair(c, o, r) else send(o, 405, "text/plain", ByteArray(0))
        if (!known(r.headers["x-drift-key"].orEmpty())) return json(o, 401, JSONObject().put("error", "Not paired"))
        val ctl = controls ?: return send(o, 503, "text/plain", ByteArray(0))
        val q = form(r.path.substringAfter('?', ""))
        when {
            path == "/state" && r.method == "GET" ->
                state()?.let { json(o, 200, it) } ?: send(o, 503, "text/plain", ByteArray(0))
            path == "/cmd" && r.method == "POST" -> {
                val f = form(r.body)
                val action = f["a"].orEmpty().take(12)
                onMain { ctl.command(action, f["v"]?.toLongOrNull() ?: 0L) }
                state()?.let { json(o, 200, it) } ?: send(o, 503, "text/plain", ByteArray(0))
            }
            path == "/browse" && r.method == "GET" -> {
                val id = q["id"].orEmpty().ifBlank { "root" }.take(300)
                val items = onMain { ctl.browse(id) } ?: JSONArray()
                json(o, 200, JSONObject().put("items", items))
            }
            path == "/play" && r.method == "POST" -> {
                val id = form(r.body)["id"].orEmpty().take(300)
                val ok = id.isNotBlank() && onMain { ctl.play(id) } == true
                state()?.put("started", ok)?.let { json(o, 200, it) } ?: send(o, 503, "text/plain", ByteArray(0))
            }
            path == "/art" && r.method == "GET" -> art(o, q["id"].orEmpty())
            else -> send(o, 404, "text/plain", ByteArray(0))
        }
    }

    private fun art(o: OutputStream, id: String) {
        val t = id.toLongOrNull()?.let { Catalog.byId(app)[it] } ?: return send(o, 404, "text/plain", ByteArray(0))
        val bytes = runCatching {
            app.contentResolver.openInputStream(ArtProvider.uriForTrack(t))?.use { it.readBytes() }
        }.getOrNull()?.takeIf { it.size < 4_000_000 } ?: return send(o, 404, "text/plain", ByteArray(0))
        send(o, 200, "image/png", bytes)
    }

    // ---------- Found on the Wi-Fi ----------

    private var nsd: android.net.nsd.NsdManager.RegistrationListener? = null

    private fun advertise(wifiPort: Int) {
        val mgr = app.getSystemService(Context.NSD_SERVICE) as android.net.nsd.NsdManager
        val info = android.net.nsd.NsdServiceInfo().apply {
            serviceName = hostName()
            serviceType = SERVICE_TYPE
            port = wifiPort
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
        runCatching { (app.getSystemService(Context.NSD_SERVICE) as android.net.nsd.NsdManager).unregisterService(l) }
    }
}

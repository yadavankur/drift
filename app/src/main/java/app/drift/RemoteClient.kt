package app.drift

import android.content.Context
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Remote control (#67), the remote's side: phones this one has paired with, and the calls to them.
 * Each phone's certificate is pinned at pairing (you compare a short check on both screens), and
 * only that exact certificate is accepted afterwards, on any of its addresses. The key it gave is
 * kept encrypted (Secrets), never in backups.
 */
object RemoteClient {
    data class Host(val id: String, val name: String, val fp: String, val addrs: List<String>)

    class NotPaired : IOException("That phone doesn't know this one any more. Pair again.")

    private const val FILE = "remote_hosts.bin"
    private var cache: List<Host>? = null
    /** host id → the address that answered last. */
    private val lastGood = ConcurrentHashMap<String, String>()
    private val clients = ConcurrentHashMap<String, OkHttpClient>()

    // ---------- Paired phones ----------

    @Synchronized
    fun hosts(context: Context): List<Host> = cache ?: runCatching {
        val a = JSONArray(File(context.filesDir, FILE).readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val addrs = o.optJSONArray("addrs")
            Host(o.getString("id"), o.optString("name", "Drift phone"), o.getString("fp"),
                (0 until (addrs?.length() ?: 0)).map { addrs!!.getString(it) })
        }
    }.getOrElse { emptyList() }.also { cache = it }

    @Synchronized
    private fun save(context: Context, list: List<Host>) {
        val a = JSONArray()
        list.forEach { h -> a.put(JSONObject().put("id", h.id).put("name", h.name).put("fp", h.fp).put("addrs", JSONArray(h.addrs))) }
        val tmp = File(context.filesDir, "$FILE.tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(File(context.filesDir, FILE))
        cache = list
    }

    fun forget(context: Context, id: String) {
        Secrets.put(context, "rc:$id", null)
        save(context, hosts(context).filter { it.id != id })
        lastGood.remove(id)
    }

    // ---------- HTTPS pinned to one certificate ----------

    private fun client(fp: String): OkHttpClient = clients.getOrPut(fp) {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = throw CertificateException()
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
                val leaf = chain.firstOrNull() ?: throw CertificateException("No certificate")
                if (Trust.fingerprint(leaf) != fp) throw CertificateException("Not the paired phone")
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(tm), null) }
        OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, tm)
            // Phones are reached by IP address: the pinned certificate is the identity.
            .hostnameVerifier { _, session ->
                runCatching { Trust.fingerprint(session.peerCertificates.first() as X509Certificate) == fp }.getOrDefault(false)
            }
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /** Reads a phone's certificate (nothing else is sent), for the check shown before pairing. */
    fun peek(address: String): X509Certificate? {
        val (host, port) = RemoteNet.parseAddress(address, RemoteHost.PORT) ?: return null
        return Trust.peekCertificate(host, port)
    }

    /** Swaps the code shown on the other phone for a key, and saves that phone. Call off the main thread. */
    fun pair(context: Context, address: String, fp: String, code: String): Host {
        val (host, port) = RemoteNet.parseAddress(address, RemoteHost.PORT) ?: throw IOException("That address doesn't look right")
        val body = FormBody.Builder()
            .add("code", code.filter { it.isDigit() }.take(6))
            .add("name", android.os.Build.MODEL.take(40))
            .build()
        val req = Request.Builder().url("https://$host:$port/pair").post(body).build()
        val o = client(fp).newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty().take(8192)
            val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            if (!r.isSuccessful) throw IOException(json.optString("error").ifBlank { "The phone replied ${r.code}" })
            json
        }
        val key = o.optString("key").filter { it in '0'..'9' || it in 'a'..'f' }
        if (key.length != 64) throw IOException("The phone didn't pair")
        val addrs = (listOf("$host:$port") + strings(o.optJSONArray("addr"))).distinct().take(6)
        val h = Host(Remote.newId(), Subsonic.clean(o.optString("name"), 40).ifBlank { "Drift phone" }, fp, addrs)
        Secrets.put(context, "rc:${h.id}", key)
        save(context, hosts(context).filter { it.fp != fp } + h)
        lastGood[h.id] = "$host:$port"
        return h
    }

    private fun strings(a: JSONArray?): List<String> =
        (0 until (a?.length() ?: 0)).mapNotNull { a!!.optString(it).takeIf { s -> RemoteNet.parseAddress(s, RemoteHost.PORT) != null } }

    // ---------- Calls ----------

    /** Tries the address that worked last, then the others. Call off the main thread. */
    private fun call(context: Context, h: Host, path: String, form: Map<String, String>? = null): okhttp3.Response {
        val key = Secrets.get(context, "rc:${h.id}") ?: throw NotPaired()
        val order = listOfNotNull(lastGood[h.id]) + h.addrs.filter { it != lastGood[h.id] }
        var last: IOException = IOException("Can't reach ${h.name}")
        for (addr in order) {
            val (host, port) = RemoteNet.parseAddress(addr, RemoteHost.PORT) ?: continue
            val b = Request.Builder().url("https://$host:$port$path").header("X-Drift-Key", key)
            if (form != null) b.post(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build())
            try {
                val r = client(h.fp).newCall(b.build()).execute()
                if (r.code == 401) { r.close(); throw NotPaired() }
                lastGood[h.id] = addr
                return r
            } catch (e: NotPaired) {
                throw e
            } catch (e: IOException) {
                last = e
            }
        }
        throw last
    }

    private fun json(context: Context, h: Host, path: String, form: Map<String, String>? = null): JSONObject =
        call(context, h, path, form).use { r ->
            if (!r.isSuccessful) throw IOException("${h.name} replied ${r.code}")
            JSONObject(r.body?.string().orEmpty().take(1_000_000))
        }

    /** Keeps the phone's addresses current (a new Wi-Fi address, Tailscale switched on). */
    private fun learn(context: Context, h: Host, o: JSONObject) {
        val fresh = strings(o.optJSONArray("addr"))
        if (fresh.isEmpty()) return
        val merged = (fresh + h.addrs).distinct().take(6)
        if (merged != h.addrs) save(context, hosts(context).map { if (it.id == h.id) it.copy(addrs = merged) else it })
    }

    fun state(context: Context, h: Host): JSONObject = json(context, h, "/state").also { learn(context, h, it) }

    fun command(context: Context, h: Host, action: String, value: Long = 0): JSONObject =
        json(context, h, "/cmd", mapOf("a" to action, "v" to value.toString()))

    fun play(context: Context, h: Host, id: String): JSONObject = json(context, h, "/play", mapOf("id" to id))

    data class Item(val id: String, val title: String, val sub: String, val browsable: Boolean, val playable: Boolean)

    fun browse(context: Context, h: Host, id: String): List<Item> {
        val a = json(context, h, "/browse?id=" + java.net.URLEncoder.encode(id, "UTF-8")).optJSONArray("items") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Item(it.optString("id"), it.optString("t"), it.optString("s"), it.optBoolean("b"), it.optBoolean("p"))
        }
    }

    fun art(context: Context, h: Host, trackId: Long): ByteArray? = runCatching {
        call(context, h, "/art?id=$trackId").use { r -> if (r.isSuccessful) r.body?.bytes()?.takeIf { it.size < 4_000_000 } else null }
    }.getOrNull()
}

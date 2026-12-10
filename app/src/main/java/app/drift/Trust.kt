package app.drift

import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * HTTPS for music servers (#56). Normal certificates are checked by Android as usual. A home
 * server's self-signed certificate is trusted only after you've confirmed its SHA-256 fingerprint
 * (trust on first use); from then on that exact certificate, and only for that host, is accepted.
 * A changed certificate is refused. There is no "trust everything" path.
 */
object Trust {
    /** host → pinned SHA-256 fingerprints (hex, uppercase, colon-separated). */
    @Volatile var pins: Map<String, Set<String>> = emptyMap()

    private val system: X509TrustManager by lazy {
        val f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        f.init(null as KeyStore?)
        f.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    fun fingerprint(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

    private val allPins: Set<String> get() = pins.values.flatten().toSet()

    /** The system's checks first; failing that, a certificate you pinned for some server. */
    private val trustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
            system.checkClientTrusted(chain, authType)

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            try {
                system.checkServerTrusted(chain, authType)
            } catch (e: CertificateException) {
                val leaf = chain.firstOrNull() ?: throw e
                if (fingerprint(leaf) !in allPins) throw e
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
    }

    /** The normal hostname check; failing that, the pinned certificate must be pinned for this very host. */
    private val hostnames = HostnameVerifier { host, session ->
        val leaf = runCatching { session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
            ?: return@HostnameVerifier false
        val fp = fingerprint(leaf)
        val mine = pins[host.lowercase()].orEmpty()
        when {
            fp in mine -> true                       // pinned for exactly this host
            fp in allPins -> false                   // pinned, but for a different host: refuse
            else -> HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session) // normal certificate
        }
    }

    val client: OkHttpClient by lazy {
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trustManager), null) }
        OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, trustManager)
            .hostnameVerifier(hostnames)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false) // never from https down to http
            .build()
    }

    /**
     * For the "trust this server?" question only: completes a TLS handshake to read the server's
     * certificate, sending nothing else (no request, no login), then hangs up.
     */
    fun peekCertificate(host: String, port: Int): X509Certificate? = runCatching {
        val peek = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>, a: String) = throw CertificateException()
            override fun checkServerTrusted(c: Array<out X509Certificate>, a: String) {} // read-only peek, no data sent
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(peek), null) }
        (ctx.socketFactory.createSocket(host, port) as SSLSocket).use { s ->
            s.soTimeout = 10_000
            s.startHandshake()
            s.session.peerCertificates.firstOrNull() as? X509Certificate
        }
    }.getOrNull()

    /** True when [e] means "this certificate isn't trusted" (so trust-on-first-use applies). */
    fun isUntrustedCert(e: Throwable): Boolean {
        var c: Throwable? = e
        while (c != null) {
            if (c is SSLPeerUnverifiedException || c is CertificateException ||
                c.javaClass.name.contains("SSLHandshake")) return true
            c = c.cause
        }
        return false
    }
}

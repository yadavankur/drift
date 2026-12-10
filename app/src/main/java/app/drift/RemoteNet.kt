package app.drift

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Where the remote control (#67) may listen and who may connect: home Wi-Fi, and Tailscale only
 * when switched on. Never mobile data. The address checks are plain functions, tested on their own.
 */
object RemoteNet {
    /** Tailscale's addresses: 100.64.0.0/10 and fd7a:115c:a1e0::/48. */
    fun isTailscale(a: InetAddress): Boolean {
        val b = a.address
        return when (a) {
            is Inet4Address -> (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 64
            is Inet6Address -> b.size == 16 && (b[0].toInt() and 0xFF) == 0xFD && (b[1].toInt() and 0xFF) == 0x7A &&
                (b[2].toInt() and 0xFF) == 0x11 && (b[3].toInt() and 0xFF) == 0x5C &&
                (b[4].toInt() and 0xFF) == 0xA1 && (b[5].toInt() and 0xFF) == 0xE0
            else -> false
        }
    }

    /** A device on the home network: private IPv4 (10/8, 172.16/12, 192.168/16) or link-local. */
    fun isLanPeer(a: InetAddress): Boolean = a is Inet4Address && (a.isSiteLocalAddress || a.isLinkLocalAddress)

    /** May [peer] talk to the socket bound on [local]? [tailscaleLocal] says which kind of socket it is. */
    fun allowed(peer: InetAddress, tailscaleLocal: Boolean): Boolean =
        if (tailscaleLocal) isTailscale(peer) else isLanPeer(peer)

    /** True for a Tailscale address or MagicDNS name, from its text alone (no lookup). */
    fun looksTailscale(address: String): Boolean {
        val host = parseAddress(address, 0)?.first ?: return false
        if (host.endsWith(".ts.net")) return true
        val parts = host.split('.').map { it.toIntOrNull() ?: return false }
        return parts.size == 4 && parts.all { it in 0..255 } && parts[0] == 100 && parts[1] in 64..127
    }

    /** "100.101.102.103", "phone.tail1234.ts.net:4546", "https://192.168.1.20:4546/" → host to port; null if it doesn't look like one. */
    fun parseAddress(text: String, defaultPort: Int): Pair<String, Int>? {
        var s = text.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
        if (s.isEmpty() || s.contains('/') || s.contains('@') || s.contains(' ')) return null
        var port = defaultPort
        val colon = s.lastIndexOf(':')
        if (colon > 0) {
            port = s.substring(colon + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            s = s.substring(0, colon)
        }
        if (s.contains(':')) return null // IPv6 isn't typed in here
        if (!s.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
        if (s.startsWith('.') || s.endsWith('.') || s.startsWith('-')) return null
        return s.lowercase() to port
    }

    // ---------- This phone's addresses ----------

    private fun cm(context: Context) = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    /** This phone's private IPv4 addresses on Wi-Fi (not through a VPN). */
    @Suppress("DEPRECATION")
    fun wifiAddresses(context: Context): List<Inet4Address> = runCatching {
        val cm = cm(context)
        cm.allNetworks.filter { n ->
            val c = cm.getNetworkCapabilities(n) ?: return@filter false
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }.flatMap { n -> cm.getLinkProperties(n)?.linkAddresses.orEmpty().map { it.address } }
            .filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.distinct()
    }.getOrElse { emptyList() }

    /** This phone's Tailscale IPv4 address(es), when the Tailscale app's VPN is on. */
    @Suppress("DEPRECATION")
    fun tailscaleAddresses(context: Context): List<Inet4Address> = runCatching {
        val cm = cm(context)
        cm.allNetworks.filter { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }.flatMap { n -> cm.getLinkProperties(n)?.linkAddresses.orEmpty().map { it.address } }
            .filterIsInstance<Inet4Address>().filter { isTailscale(it) }.distinct()
    }.getOrElse { emptyList() }
}

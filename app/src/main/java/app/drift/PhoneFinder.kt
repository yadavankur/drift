package app.drift

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper

/** Finds other phones sharing Drift on this Wi-Fi (#60). Returns a function that stops looking. */
object PhoneFinder {
    @Suppress("DEPRECATION")
    fun start(context: Context, type: String = ShareServer.SERVICE_TYPE, onFound: (name: String, url: String) -> Unit): () -> Unit {
        val mgr = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val main = Handler(Looper.getMainLooper())
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onServiceFound(info: NsdServiceInfo) {
                runCatching {
                    mgr.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(i: NsdServiceInfo, e: Int) {}
                        override fun onServiceResolved(i: NsdServiceInfo) {
                            val host = i.host ?: return
                            // Only phones on the home network.
                            if (!(host.isSiteLocalAddress || host.isLinkLocalAddress)) return
                            val name = Subsonic.clean(i.serviceName, 40)
                            val url = "https://${host.hostAddress}:${i.port}"
                            main.post { onFound(name, url) }
                        }
                    })
                }
            }
        }
        runCatching { mgr.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }
        return { runCatching { mgr.stopServiceDiscovery(listener) } }
    }
}

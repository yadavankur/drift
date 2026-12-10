package app.drift

import android.content.Context
import androidx.compose.runtime.mutableStateOf

/**
 * Network features, off until you switch them on in the settings for the bold:
 * listening to music servers (#56) and sharing this phone's music on Wi-Fi.
 */
object Features {
    val servers = mutableStateOf(false)
    val share = mutableStateOf(false)
    /** Remote control (#67): pair phones to control each other's playback. */
    val remote = mutableStateOf(false)
    private var loaded = false

    private fun prefs(context: Context) = context.getSharedPreferences("drift", Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        servers.value = prefs(context).getBoolean("feature_servers", false)
        share.value = prefs(context).getBoolean("feature_share", false)
        remote.value = prefs(context).getBoolean("feature_remote", false)
    }

    fun serversOn(context: Context): Boolean { load(context); return servers.value }
    fun shareOn(context: Context): Boolean { load(context); return share.value }
    fun remoteOn(context: Context): Boolean { load(context); return remote.value }

    fun setRemote(context: Context, on: Boolean) {
        load(context)
        remote.value = on
        prefs(context).edit().putBoolean("feature_remote", on).apply()
        RemoteHost.sync()
    }

    fun setServers(context: Context, on: Boolean) {
        servers.value = on
        prefs(context).edit().putBoolean("feature_servers", on).apply()
        Catalog.invalidate()
        Remote.version.intValue++
    }

    fun setShare(context: Context, on: Boolean) {
        share.value = on
        prefs(context).edit().putBoolean("feature_share", on).apply()
        if (!on) ShareService.stop(context)
    }
}

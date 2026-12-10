package app.drift

import android.content.Context
import android.net.Uri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.io.File

/**
 * Where song bytes come from (#56). Phone songs read straight from storage as before. Server songs
 * go through a cache (private to Drift, most recently played kept, up to [CACHE_BYTES]) so they keep
 * playing with no signal; on a miss, the address is resolved with a fresh login at the last moment,
 * so logins never end up in the queue, the saved queue, the cache's keys or anything sent to the TV.
 */
object Streams {
    const val CACHE_BYTES = 2L * 1024 * 1024 * 1024

    private var cache: SimpleCache? = null

    @Synchronized
    fun cache(context: Context): SimpleCache = cache ?: SimpleCache(
        File(context.applicationContext.filesDir, "stream-cache"),
        LeastRecentlyUsedCacheEvictor(CACHE_BYTES),
        StandaloneDatabaseProvider(context.applicationContext),
    ).also { cache = it }

    fun factory(context: Context): DataSource.Factory {
        val app = context.applicationContext
        val local = DefaultDataSource.Factory(app)
        val remote = CacheDataSource.Factory()
            .setCache(cache(app))
            .setUpstreamDataSourceFactory(
                ResolvingDataSource.Factory(OkHttpDataSource.Factory(Trust.client)) { spec ->
                    // Only reached when the song isn't cached: respect "stream on mobile data".
                    if (!Offline.mobileAllowed(app) && !Offline.unmetered(app)) {
                        throw java.io.IOException("Streaming on mobile data is off")
                    }
                    val (url, headers) = Remote.streamRequest(app, spec.uri)
                    spec.withUri(url).withAdditionalHeaders(headers)
                },
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DataSource.Factory { Routing(app, local.createDataSource(), remote.createDataSource()) }
    }

    /** Forgets a removed server's cached audio. */
    fun wipe(context: Context, serverId: String) {
        runCatching {
            val c = cache(context)
            c.keys.filter { it.startsWith("${Remote.SCHEME}://$serverId/") }.forEach { c.removeResource(it) }
        }
    }

    /** Picks the phone or the server path per song. */
    private class Routing(private val context: Context, private val local: DataSource, private val remote: DataSource) : DataSource {
        private var current: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            local.addTransferListener(transferListener)
            remote.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            if (dataSpec.uri.scheme == Remote.SCHEME) {
                // A hearted server song kept on the phone: play that copy, no network at all.
                Offline.fileForUri(context, dataSpec.uri)?.let { f ->
                    current = local
                    return local.open(dataSpec.buildUpon().setUri(Uri.fromFile(f)).build())
                }
                current = remote
                return remote.open(dataSpec)
            }
            current = local
            return local.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current!!.read(buffer, offset, length)
        override fun getUri(): Uri? = current?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
        override fun close() {
            try { current?.close() } finally { current = null }
        }
    }
}

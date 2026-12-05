package app.drift

import android.content.Context
import android.net.Uri
import androidx.media3.cast.CastPlayer
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions

/** Tells Google Cast to use the standard receiver (no registration needed) and to show in Android's output switcher. */
class DriftCastOptions : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .setRemoteToLocalEnabled(true)
            .setStopReceiverApplicationWhenEndingSession(true)
            // Drift's own media session and notification stay in charge while casting.
            .setCastMediaOptions(CastMediaOptions.Builder().setMediaSessionEnabled(false).setNotificationOptions(null).build())
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/**
 * The Chromecast side of the player. Songs live on the phone as content:// files the TV can't
 * reach, so every song handed to it is rewritten to an address on [CastServer].
 */
class CastBridge(private val context: Context, cast: CastPlayer) : ForwardingPlayer(cast) {
    fun toCast(item: MediaItem): MediaItem {
        val t = item.mediaId.toLongOrNull()?.let { Catalog.byId(context)[it] } ?: return item
        val url = CastServer.trackUrl(t.id) ?: return item
        val md = item.mediaMetadata.buildUpon()
            .setArtworkUri(CastServer.artUrl(t.id)?.let(Uri::parse))
            .build()
        return item.buildUpon()
            .setUri(url)
            .setMimeType(t.mime.ifBlank { MimeTypes.AUDIO_MPEG })
            .setMediaMetadata(md)
            .build()
    }

    private fun conv(items: List<MediaItem>) = items.map(::toCast)

    override fun setMediaItems(mediaItems: MutableList<MediaItem>) = super.setMediaItems(conv(mediaItems))
    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) =
        super.setMediaItems(conv(mediaItems), resetPosition)
    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) =
        super.setMediaItems(conv(mediaItems), startIndex, startPositionMs)
    override fun setMediaItem(mediaItem: MediaItem) = super.setMediaItem(toCast(mediaItem))
    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) = super.setMediaItem(toCast(mediaItem), startPositionMs)
    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) = super.setMediaItem(toCast(mediaItem), resetPosition)
    override fun addMediaItem(mediaItem: MediaItem) = super.addMediaItem(toCast(mediaItem))
    override fun addMediaItem(index: Int, mediaItem: MediaItem) = super.addMediaItem(index, toCast(mediaItem))
    override fun addMediaItems(mediaItems: MutableList<MediaItem>) = super.addMediaItems(conv(mediaItems))
    override fun addMediaItems(index: Int, mediaItems: MutableList<MediaItem>) = super.addMediaItems(index, conv(mediaItems))
    override fun replaceMediaItem(index: Int, mediaItem: MediaItem) = super.replaceMediaItem(index, toCast(mediaItem))
    override fun replaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: MutableList<MediaItem>) =
        super.replaceMediaItems(fromIndex, toIndex, conv(mediaItems))
}

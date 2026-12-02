package app.drift

import androidx.media3.common.C
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Taps the decoded audio (no microphone permission) and keeps a rough loudness
 * level, 0..1, for the Now Playing glow. Audio is decoded slightly ahead of what
 * you hear, so the pulse is loose rather than beat-exact.
 */
object Loudness : TeeAudioProcessor.AudioBufferSink {
    @Volatile var level = 0f
    private var encoding = C.ENCODING_PCM_16BIT

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        this.encoding = encoding
        level = 0f
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        val b = buffer.duplicate().order(ByteOrder.nativeOrder())
        var sum = 0.0
        var n = 0
        when (encoding) {
            C.ENCODING_PCM_FLOAT -> while (b.remaining() >= 4 && n < 4096) {
                val v = b.float; sum += v * v; n++
            }
            C.ENCODING_PCM_16BIT -> while (b.remaining() >= 2 && n < 4096) {
                val v = b.short / 32768f; sum += v * v; n++
            }
        }
        if (n > 0) level = sqrt(sum / n).toFloat()
    }
}

fun isEmoji(cp: Int): Boolean =
    cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF || cp in 0x1F900..0x1F9FF

/** "🤖AI" → "🤖 /AI/", "OST" → "/OST/". */
fun playlistTag(name: String): String {
    val n = name.trim()
    if (n.isEmpty()) return "//"
    val cp = n.codePointAt(0)
    if (isEmoji(cp)) {
        var i = Character.charCount(cp)
        // Keep variation selectors / joiners with the emoji.
        while (i < n.length && (n[i] == '️' || n[i] == '‍')) i++
        val rest = n.substring(i).trim()
        return if (rest.isEmpty()) n.substring(0, i) else "${n.substring(0, i)} /$rest/"
    }
    return "/$n/"
}

/** "/Nintendo//OST/", or "/Nintendo//OST//…/" when in more than two playlists. */
fun playlistLabel(names: List<String>): String? {
    if (names.isEmpty()) return null
    val shown = names.take(2).joinToString("") { playlistTag(it) }
    return if (names.size > 2) "$shown/…/" else shown
}

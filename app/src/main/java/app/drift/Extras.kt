package app.drift

import androidx.media3.common.C
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Taps the decoded audio (no microphone permission) and keeps a rough loudness
 * level, plus bass / mids / highs, for the Now Playing glow and live waves. Audio is decoded slightly ahead of what
 * you hear, so the pulse is loose rather than beat-exact.
 */
object Loudness : TeeAudioProcessor.AudioBufferSink {
    @Volatile var level = 0f
    @Volatile var bass = 0f
    @Volatile var mids = 0f
    @Volatile var highs = 0f
    private var encoding = C.ENCODING_PCM_16BIT
    private var channels = 2
    private var aLow = 0.035
    private var aHigh = 0.43
    private var lpLow = 0.0
    private var lpHigh = 0.0

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        this.encoding = encoding
        channels = channelCount.coerceAtLeast(1)
        val sr = sampleRateHz.coerceAtLeast(8000).toDouble()
        aLow = 1 - exp(-2 * PI * 250 / sr)
        aHigh = 1 - exp(-2 * PI * 4000 / sr)
        lpLow = 0.0
        lpHigh = 0.0
        level = 0f; bass = 0f; mids = 0f; highs = 0f
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        val b = buffer.duplicate().order(ByteOrder.nativeOrder())
        val isFloat = encoding == C.ENCODING_PCM_FLOAT
        if (!isFloat && encoding != C.ENCODING_PCM_16BIT) return
        val bytesPer = if (isFloat) 4 else 2
        var sum = 0.0; var sb = 0.0; var sm = 0.0; var sh = 0.0
        var n = 0
        while (b.remaining() >= bytesPer * channels && n < 4096) {
            var x = 0.0
            for (k in 0 until channels) x += if (isFloat) b.float.toDouble() else b.short / 32768.0
            x /= channels
            lpLow += aLow * (x - lpLow)
            lpHigh += aHigh * (x - lpHigh)
            val m = lpHigh - lpLow
            val h = x - lpHigh
            sum += x * x; sb += lpLow * lpLow; sm += m * m; sh += h * h
            n++
        }
        if (n > 0) {
            level = sqrt(sum / n).toFloat()
            bass = sqrt(sb / n).toFloat()
            mids = sqrt(sm / n).toFloat()
            highs = sqrt(sh / n).toFloat()
        }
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

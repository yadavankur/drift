package app.drift

import java.io.ByteArrayOutputStream

/**
 * Cuts an MP3 between two times by copying whole frames (#17): no re-encoding, so the sound is
 * untouched. The ID3 tags at the start (and an ID3v1 tag at the end) are kept, and a Xing/Info
 * header is updated so players see the new length. Pure Kotlin, so it's unit-tested.
 */
object Mp3Trim {
    private val brV1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val brV2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
    private val srV1 = intArrayOf(44100, 48000, 32000)
    private val srV2 = intArrayOf(22050, 24000, 16000)
    private val srV25 = intArrayOf(11025, 12000, 8000)

    class Frame(val offset: Int, val length: Int, val durationUs: Long, val sideInfo: Int)

    private fun u(b: Byte) = b.toInt() and 0xFF

    /** The frame starting at [p], or null if there isn't a valid Layer III header there. */
    fun frameAt(src: ByteArray, p: Int, end: Int): Frame? {
        if (p + 4 > end) return null
        if (u(src[p]) != 0xFF || (u(src[p + 1]) and 0xE0) != 0xE0) return null
        val b1 = u(src[p + 1]); val b2 = u(src[p + 2]); val b3 = u(src[p + 3])
        val version = (b1 shr 3) and 3 // 0: MPEG 2.5, 2: MPEG 2, 3: MPEG 1
        val layer = (b1 shr 1) and 3   // 1: Layer III
        if (version == 1 || layer != 1) return null
        val bi = (b2 shr 4) and 15
        val si = (b2 shr 2) and 3
        if (bi == 0 || bi == 15 || si == 3) return null
        val pad = (b2 shr 1) and 1
        val v1 = version == 3
        val bitrate = (if (v1) brV1 else brV2)[bi] * 1000
        val sr = when (version) { 3 -> srV1[si]; 2 -> srV2[si]; else -> srV25[si] }
        val samples = if (v1) 1152 else 576
        val len = (if (v1) 144 else 72) * bitrate / sr + pad
        if (len < 5 || p + len > end) return null
        val mono = ((b3 shr 6) and 3) == 3
        val side = if (v1) (if (mono) 17 else 32) else (if (mono) 9 else 17)
        return Frame(p, len, samples * 1_000_000L / sr, side)
    }

    private fun isXing(src: ByteArray, f: Frame): Int? {
        val t = f.offset + 4 + f.sideInfo
        if (t + 8 > f.offset + f.length) return null
        val tag = String(src, t, 4, Charsets.ISO_8859_1)
        return if (tag == "Xing" || tag == "Info") t else null
    }

    private fun int(src: ByteArray, p: Int) =
        (u(src[p]) shl 24) or (u(src[p + 1]) shl 16) or (u(src[p + 2]) shl 8) or u(src[p + 3])

    private fun putInt(dst: ByteArray, p: Int, v: Int) {
        dst[p] = (v ushr 24).toByte(); dst[p + 1] = (v ushr 16).toByte(); dst[p + 2] = (v ushr 8).toByte(); dst[p + 3] = v.toByte()
    }

    data class Parsed(val head: Int, val tailStart: Int, val frames: List<Frame>, val xing: Frame?, val xingTag: Int?)

    fun parse(src: ByteArray): Parsed {
        var pos = 0
        // ID3v2 at the start: header + syncsafe size (+ footer).
        if (src.size > 10 && src[0] == 'I'.code.toByte() && src[1] == 'D'.code.toByte() && src[2] == '3'.code.toByte()) {
            val size = (u(src[6]) shl 21) or (u(src[7]) shl 14) or (u(src[8]) shl 7) or u(src[9])
            pos = (10 + size + if ((u(src[5]) and 0x10) != 0) 10 else 0).coerceAtMost(src.size)
        }
        val head = pos
        var end = src.size
        if (end - pos >= 128 && src[end - 128] == 'T'.code.toByte() && src[end - 127] == 'A'.code.toByte() && src[end - 126] == 'G'.code.toByte()) {
            end -= 128
        }
        val frames = ArrayList<Frame>()
        var xing: Frame? = null
        var xingTag: Int? = null
        var p = pos
        while (p + 4 <= end) {
            val f = frameAt(src, p, end)
            if (f == null) {
                // Not a frame: look for the next one (only before the first frame, or after junk).
                p++
                continue
            }
            if (frames.isEmpty() && xing == null) {
                val t = isXing(src, f)
                if (t != null) { xing = f; xingTag = t; p += f.length; continue }
            }
            frames.add(f)
            p += f.length
        }
        return Parsed(head, end, frames, xing, xingTag)
    }

    /** Length of the audio in ms. */
    fun durationMs(src: ByteArray): Long = parse(src).frames.sumOf { it.durationUs } / 1000

    /** The MP3 cut to [startMs, endMs). Throws if it isn't an MP3 this can read. */
    fun trim(src: ByteArray, startMs: Long, endMs: Long): ByteArray {
        val pr = parse(src)
        require(pr.frames.isNotEmpty()) { "No MP3 frames found" }
        val startUs = startMs * 1000
        val endUs = endMs * 1000
        var t = 0L
        val keep = ArrayList<Frame>()
        for (f in pr.frames) {
            if (t >= startUs && t < endUs) keep.add(f)
            t += f.durationUs
        }
        require(keep.isNotEmpty()) { "Nothing left after the cut" }
        val out = ByteArrayOutputStream(src.size)
        out.write(src, 0, pr.head)
        val audioBytes = keep.sumOf { it.length }
        val x = pr.xing
        val xt = pr.xingTag
        if (x != null && xt != null) {
            val xf = src.copyOfRange(x.offset, x.offset + x.length)
            val base = xt - x.offset
            val flags = int(xf, base + 4)
            var q = base + 8
            val total = x.length + audioBytes
            if (flags and 1 != 0 && q + 4 <= xf.size) { putInt(xf, q, keep.size); q += 4 }
            if (flags and 2 != 0 && q + 4 <= xf.size) { putInt(xf, q, total); q += 4 }
            if (flags and 4 != 0 && q + 100 <= xf.size) {
                // Seek table: where each 1% of the time starts, as a fraction of the file (0–255).
                val starts = IntArray(keep.size)
                var acc = x.length
                keep.forEachIndexed { i, f -> starts[i] = acc; acc += f.length }
                for (i in 0 until 100) {
                    val fi = (i.toLong() * keep.size / 100).toInt().coerceIn(0, keep.size - 1)
                    xf[q + i] = (starts[fi].toLong() * 256 / total).coerceIn(0, 255).toByte()
                }
            }
            out.write(xf)
        }
        for (f in keep) out.write(src, f.offset, f.length)
        out.write(src, pr.tailStart, src.size - pr.tailStart)
        return out.toByteArray()
    }
}

package app.drift

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Bass, mids and highs: the three colours used everywhere. */
/** The colours of the three bands (bass, mids, highs), from the skin. */
val BandColors: List<Color> @Composable @ReadOnlyComposable get() = listOf(Coral, Amber, Foam)

/**
 * A song's shape: [level] is loudness per column (0..1), [dom] says which band
 * stands out most there (0 bass, 1 mids, 2 highs) compared with the rest of the song.
 */
class Wave(
    val level: FloatArray,
    val dom: ByteArray,
    /** Where the music actually starts (ms), after any silence. */
    val introMs: Int = 0,
    /** The last moment within 20 dB of the song's usual loudness (ms), or -1. */
    val loudEndMs: Int = -1,
    /** How long the decoded audio is (ms). */
    val endMs: Int = 0,
    /** How loud the last 10 s are compared with the song's usual loudness, in tenths of a dB. */
    val tailDb10: Int = 0,
    /** Plain loudness (dBFS) every [TAIL_STEP] ms over the last [TAIL_MS] ms, ending at [endMs]. */
    val tail: ByteArray = ByteArray(0),
) {
    /** Where the ending turns quiet for good (ms), or -1 if it doesn't (needs at least 1 s of quiet). */
    val quietMs: Int get() = if (loudEndMs >= 0 && endMs - loudEndMs >= 1000) loudEndMs else -1

    /** The moment (ms) after which the song stays under [db] dBFS to its end. */
    fun fallMs(db: Int): Int {
        if (tail.isEmpty()) return endMs
        val last = tail.indexOfLast { it >= db }
        return (endMs - (tail.size - (last + 1)) * TAIL_STEP).coerceIn(0, endMs)
    }

    /** Plain loudness (dBFS) at [ms], if it's within the measured tail. */
    fun dbAt(ms: Int): Int? {
        val i = tail.size - 1 - (endMs - ms) / TAIL_STEP
        return tail.getOrNull(i)?.toInt()
    }

    fun bytes(): ByteArray {
        val n = level.size
        val buf = java.nio.ByteBuffer.allocate(8 + n * 2 + 16 + tail.size)
        buf.putInt(n).putInt(tail.size)
        level.forEach { buf.put((it * 255).roundToInt().coerceIn(0, 255).toByte()) }
        buf.put(dom)
        buf.putInt(introMs).putInt(loudEndMs).putInt(endMs).putInt(tailDb10)
        buf.put(tail)
        return buf.array()
    }

    companion object {
        const val TAIL_STEP = 250
        const val TAIL_MS = 20_000

        fun read(b: ByteArray): Wave {
            val t = java.nio.ByteBuffer.wrap(b)
            val n = t.int
            val tn = t.int
            val level = FloatArray(n) { (t.get().toInt() and 0xFF) / 255f }
            val dom = ByteArray(n).also { t.get(it) }
            val intro = t.int; val loudEnd = t.int; val end = t.int; val tailDb = t.int
            val tail = ByteArray(tn).also { t.get(it) }
            return Wave(level, dom, intro, loudEnd, end, tailDb, tail)
        }
    }
}

/**
 * Measures each song once (in the background, the first time it plays) and remembers it.
 * Decodes the file, splits it into bass (< 250 Hz), mids and highs (> 4 kHz) with simple filters,
 * and keeps 120 columns per song: about 240 bytes on disk.
 */
object WaveStore {
    private const val COLS = 120
    private val mem = object : LinkedHashMap<String, Wave>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Wave>?) = size > 64
    }
    private val lock = Mutex()
    /** Why a song couldn't be measured (by key), for the fade log. */
    val problems = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun file(context: Context, key: String): File {
        val dir = File(context.cacheDir, "waves").apply { mkdirs() }
        return File(dir, "w4_" + Integer.toHexString(key.hashCode()) + ".bin")
    }

    suspend fun get(context: Context, t: Track): Wave? = withContext(Dispatchers.Default) {
        synchronized(mem) { mem[t.key] }?.let { return@withContext it }
        lock.withLock {
            synchronized(mem) { mem[t.key] }?.let { return@withLock it }
            val f = file(context, t.key)
            val w = (if (f.exists()) runCatching { Wave.read(f.readBytes()) }.getOrNull() else null)
                ?: analyse(context, t)?.also { w -> runCatching { f.writeBytes(w.bytes()) } }
            if (w != null) {
                synchronized(mem) { mem[t.key] = w }
                problems.remove(t.key)
            }
            w
        }
    }

    private fun analyse(context: Context, t: Track): Wave? {
        // Server songs aren't downloaded whole just to measure them (#56): plain fades for those.
        val kept = if (t.isRemote) Offline.fileForUri(context, t.uri) else null
        if (t.isRemote && kept == null) return null.also { problems[t.key] = "streamed from a server (measured once it's kept offline)" }
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            if (kept != null) ex.setDataSource(kept.path) else ex.setDataSource(context, t.uri, null)
            val ti = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null.also { problems[t.key] = "no audio track found" }
            ex.selectTrack(ti)
            val fmt = ex.getTrackFormat(ti)
            val durUs = (if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L)
                .takeIf { it > 0 } ?: (t.durationMs * 1000)
            if (durUs <= 0) return null.also { problems[t.key] = "unknown length" }
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()

            var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var isFloat = false
            fun coef(fc: Double) = 1 - exp(-2 * PI * fc / sr)
            var aLow = coef(250.0)
            var aHigh = coef(4000.0)
            var lpLow = 0.0
            var lpHigh = 0.0
            val acc = Array(3) { DoubleArray(COLS) }
            // A finer loudness trace (every 50 ms) for finding silent starts and quiet endings.
            val fineN = (durUs / 50_000 + 1).toInt().coerceAtMost(40_000)
            val fine = DoubleArray(fineN)
            val fineCount = IntArray(fineN)
            val count = IntArray(COLS)

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val started = SystemClock.elapsedRealtime()
            while (!outputDone) {
                if (SystemClock.elapsedRealtime() - started > 90_000) return null.also {
                    problems[t.key] = "measuring took over 90 s (${fmt.getString(MediaFormat.KEY_MIME)}, ${sr} Hz)"
                }
                if (!inputDone) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = c.outputFormat
                    sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    isFloat = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    aLow = coef(250.0)
                    aHigh = coef(4000.0)
                } else if (o >= 0) {
                    val buf = c.getOutputBuffer(o)
                    if (buf != null && info.size > 0) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val b = buf.slice().order(ByteOrder.nativeOrder())
                        val bytesPer = if (isFloat) 4 else 2
                        val frames = info.size / (bytesPer * ch)
                        var tUs = info.presentationTimeUs.toDouble()
                        val frameUs = 1_000_000.0 / sr
                        for (f in 0 until frames) {
                            var x = 0.0
                            for (k in 0 until ch) x += if (isFloat) b.float.toDouble() else b.short / 32768.0
                            x /= ch
                            lpLow += aLow * (x - lpLow)
                            lpHigh += aHigh * (x - lpHigh)
                            val col = (tUs * COLS / durUs).toInt().coerceIn(0, COLS - 1)
                            val bass = lpLow
                            val mid = lpHigh - lpLow
                            val high = x - lpHigh
                            acc[0][col] += bass * bass
                            acc[1][col] += mid * mid
                            acc[2][col] += high * high
                            count[col]++
                            val fb = (tUs / 50_000).toInt().coerceIn(0, fineN - 1)
                            fine[fb] += x * x
                            fineCount[fb]++
                            tUs += frameUs
                        }
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }

            val rms = Array(3) { band -> DoubleArray(COLS) { i -> if (count[i] > 0) sqrt(acc[band][i] / count[i]) else 0.0 } }
            val loud = DoubleArray(COLS) { i -> sqrt(rms[0][i] * rms[0][i] + rms[1][i] * rms[1][i] + rms[2][i] * rms[2][i]) }
            val maxLoud = loud.maxOrNull()?.takeIf { it > 0 } ?: return null.also { problems[t.key] = "decoded only silence" }
            val mean = DoubleArray(3) { band -> rms[band].average().takeIf { it > 0 } ?: 1.0 }
            val trace = DoubleArray(fineN) { if (fineCount[it] > 0) sqrt(fine[it] / fineCount[it]) else 0.0 }
            val body = trace.filter { it > 0 }.sorted().let { if (it.isEmpty()) 0.0 else it[(it.size * 3) / 4] }
            // Music starts at the first moment above near-silence (only counted if it's a real gap, max 10 s).
            val startAt = maxOf(0.003, body * 0.03)
            val firstLoud = trace.indexOfFirst { it >= startAt }
            val introMs = if (firstLoud in 6..200) firstLoud * 50 else 0
            // The ending is "quiet" after the last moment within 20 dB of the song's usual loudness.
            val lastLoud = trace.indexOfLast { it >= body * 0.1 }
            val tailFrom = (fineN - 200).coerceAtLeast(0)
            val tailRms = sqrt((tailFrom until fineN).map { trace[it] * trace[it] }.average().takeIf { !it.isNaN() } ?: 0.0)
            val tailDb = if (body > 0 && tailRms > 0) 20 * kotlin.math.log10(tailRms / body) else -99.0
            // Plain loudness over the last 20 s, every 250 ms, for choosing when the next song comes in.
            val per = Wave.TAIL_STEP / 50
            val steps = (fineN / per).coerceAtMost(Wave.TAIL_MS / Wave.TAIL_STEP)
            val tail = ByteArray(steps) { k ->
                val from = fineN - (steps - k) * per
                var e = 0.0
                var cnt = 0
                for (j in from until from + per) if (j in 0 until fineN) { e += trace[j] * trace[j]; cnt++ }
                val r = if (cnt > 0) sqrt(e / cnt) else 0.0
                (if (r > 0) 20 * kotlin.math.log10(r) else -127.0).roundToInt().coerceIn(-127, 0).toByte()
            }
            return Wave(
                tail = tail,
                introMs = introMs,
                loudEndMs = if (lastLoud >= 0) (lastLoud + 1) * 50 else -1,
                endMs = fineN * 50,
                tailDb10 = (tailDb * 10).roundToInt().coerceIn(-990, 200),
                level = FloatArray(COLS) { (loud[it] / maxLoud).toFloat() },
                dom = ByteArray(COLS) { i ->
                    val r = DoubleArray(3) { band -> rms[band][i] / mean[band] }
                    r.indices.maxByOrNull { r[it] }!!.toByte()
                },
            )
        } catch (e: Exception) {
            problems[t.key] = "couldn't decode: ${e.javaClass.simpleName} ${e.message ?: ""}".trim()
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }
}

/**
 * Dotted, mirrored seek bar: height = loudness, colour = the band that stands out.
 * Tap or drag to seek. The column at the playhead bounces with [pulse].
 */
@Composable
fun WaveSeek(
    wave: Wave,
    progress: Float,
    pulse: Float,
    onScrub: (Float) -> Unit,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    /** A single colour for the whole bar, with a glowing beam over the played part (May the Fourth). */
    tint: Color? = null,
) {
    val scrub by rememberUpdatedState(onScrub)
    val seek by rememberUpdatedState(onSeek)
    val bands = BandColors
    val head = TextHi
    Canvas(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .pointerInput(Unit) {
                detectTapGestures { seek((it.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                var last = 0f
                detectHorizontalDragGestures(onDragEnd = { seek(last) }) { change, _ ->
                    change.consume()
                    last = (change.position.x / size.width).coerceIn(0f, 1f)
                    scrub(last)
                }
            }
    ) {
        val cols = (size.width / 5.5.dp.toPx()).toInt().coerceIn(20, wave.level.size)
        val per = wave.level.size.toFloat() / cols
        val r = 1.9.dp.toPx()
        val step = 5.dp.toPx()
        val gap0 = 3.dp.toPx()
        val mid = size.height / 2
        val colW = size.width / cols
        val playCol = (progress * cols).toInt()
        for (c in 0 until cols) {
            val a = (c * per).toInt()
            val b = ((c + 1) * per).toInt().coerceAtMost(wave.level.size).coerceAtLeast(a + 1)
            var best = a
            for (i in a until b) if (wave.level[i] > wave.level[best]) best = i
            var n = max(1, (wave.level[best] * 5).roundToInt())
            if (c == playCol) n = (n + (pulse * 2).roundToInt()).coerceAtMost(5)
            val color = tint ?: bands[wave.dom[best].toInt().coerceIn(0, 2)]
            val alpha = if ((c + 0.5f) / cols <= progress) 1f else 0.3f
            val x = colW * (c + 0.5f)
            for (k in 0 until n) {
                drawCircle(color.copy(alpha = alpha), r, Offset(x, mid - gap0 - k * step))
                drawCircle(color.copy(alpha = alpha), r, Offset(x, mid + gap0 + k * step))
            }
        }
        val px = progress * size.width
        if (tint != null && px > 0f) {
            // A glowing beam: wide soft light, then a bright white core.
            drawLine(tint.copy(alpha = 0.25f), Offset(0f, mid), Offset(px, mid), 10.dp.toPx(), StrokeCap.Round)
            drawLine(tint.copy(alpha = 0.6f), Offset(0f, mid), Offset(px, mid), 5.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White, Offset(0f, mid), Offset(px, mid), 2.dp.toPx(), StrokeCap.Round)
        }
        drawLine(head, Offset(px, 2.dp.toPx()), Offset(px, size.height - 2.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
    }
}

/** Three soft see-through waves (bass wide and slow, mids, highs thin and quick) that move with the music. */
@Composable
fun LiveWaves(time: Float, bass: Float, mids: Float, highs: Float, modifier: Modifier = Modifier) {
    val (bassColor, midsColor, highsColor) = BandColors
    Canvas(modifier) {
        val w = size.width
        val mid = size.height / 2
        val unit = w / 268f
        fun wave(amp: Float, freq: Float, speed: Float, phase: Float, color: Color, alpha: Float) {
            if (amp < 0.5f) return
            val p = Path()
            val stepX = 6 * unit
            var x = 0f
            val tops = ArrayList<Offset>()
            while (x <= w) {
                val env = sin(PI * x / w).toFloat()
                tops += Offset(x, amp * env * sin(x / unit * freq + time * speed + phase))
                x += stepX
            }
            p.moveTo(tops[0].x, mid - tops[0].y)
            tops.forEach { p.lineTo(it.x, mid - it.y) }
            tops.asReversed().forEach { p.lineTo(it.x, mid + it.y * 0.6f) }
            p.close()
            drawPath(p, color.copy(alpha = alpha))
        }
        val h = size.height / 96f
        wave(30 * h * bass, 0.018f, 1.2f, 0f, bassColor, 0.28f)
        wave(22 * h * mids, 0.035f, 2.1f, 1.5f, midsColor, 0.24f)
        wave(14 * h * highs, 0.07f, 3.4f, 3f, highsColor, 0.30f)
    }
}

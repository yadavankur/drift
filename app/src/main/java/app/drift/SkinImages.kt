package app.drift

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

/**
 * Pictures in a skin (#24): optional images for a few fixed places (background, top, bottom,
 * corners, around the cover, behind the play button). Only inside a .driftskin zip, only PNG or
 * JPEG, checked here by reading their headers before any decoder sees them. On import Drift
 * decodes each one once, at a capped size, and keeps its own re-saved PNG ([SkinArt]).
 *
 * "blend": "screen" makes black see-through, so light-on-black art (what AI image tools make
 * best) works without real transparency.
 */
enum class Blend(val id: String) { Normal("normal"), Screen("screen"), Add("add") }

enum class PictureSlot(val id: String, /** Longest side Drift keeps, in px. */ val maxSide: Int) {
    Background("background", 1600),
    Top("top", 1080),
    Bottom("bottom", 1080),
    Corner("corner", 640),
    Frame("frame", 1080),
    Centrepiece("centrepiece", 512),
}

@Immutable
data class Picture(
    /** The image's name inside the zip (Drift's own copy: "images/<slot>.png"). */
    val file: String,
    val blend: Blend = Blend.Normal,
    val opacity: Float = 1f,
    /**
     * Size: corner = share of the screen's width; frame = share of the cover; centrepiece = share
     * of the play button. Not used for background, top and bottom (they fill the width).
     */
    val scale: Float = 1f,
    /** Background only: darkening on top, so text stays readable (0 to 0.8). */
    val dim: Float = 0f,
    /** Corner only: which corners (mirrored to fit each). */
    val where: Set<Corner> = setOf(Corner.TopLeft, Corner.TopRight),
)

@Immutable
data class SkinPictures(val slots: Map<PictureSlot, Picture> = emptyMap()) {
    operator fun get(s: PictureSlot): Picture? = slots[s]
    val isEmpty: Boolean get() = slots.isEmpty()

    /** The same pictures under Drift's own file names. */
    fun canonical(): SkinPictures = SkinPictures(slots.mapValues { (s, p) -> p.copy(file = canonicalName(s)) })

    companion object {
        fun canonicalName(s: PictureSlot) = "images/${s.id}.png"
    }
}

internal object PictureCheck {
    const val MAX_SIDE = 4096
    const val MAX_PIXELS = 16L * 1024 * 1024
    /** All of a skin's images together, before shrinking. */
    const val MAX_TOTAL_PIXELS = 40L * 1024 * 1024
    private val NAME = Regex("[A-Za-z0-9_][A-Za-z0-9_./-]{0,80}\\.(png|jpg|jpeg)", RegexOption.IGNORE_CASE)

    fun nameOk(name: String) = NAME.matches(name) && SafeZip.safeName(name)

    enum class Kind { Png, Jpeg }

    /** The image's type and size from its header, or null if it isn't a PNG or JPEG we accept. */
    fun header(b: ByteArray): Triple<Kind, Int, Int>? {
        if (b.size >= 24 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() &&
            b[4] == 0x0D.toByte() && b[5] == 0x0A.toByte() && b[6] == 0x1A.toByte() && b[7] == 0x0A.toByte() &&
            b[12] == 'I'.code.toByte() && b[13] == 'H'.code.toByte() && b[14] == 'D'.code.toByte() && b[15] == 'R'.code.toByte()
        ) {
            return Triple(Kind.Png, int32(b, 16), int32(b, 20))
        }
        if (b.size >= 4 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()) {
            var i = 2
            var guard = 0
            while (i + 9 < b.size && guard++ < 10_000) {
                if (b[i] != 0xFF.toByte()) return null
                val m = b[i + 1].toInt() and 0xFF
                if (m == 0xFF) { i++; continue }
                if (m == 0xD8 || m == 0x01 || m in 0xD0..0xD7) { i += 2; continue }
                val len = int16(b, i + 2)
                if (len < 2) return null
                // Start-of-frame markers carry the size (not DHT C4, JPG C8 or DAC CC).
                if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) {
                    return Triple(Kind.Jpeg, int16(b, i + 7), int16(b, i + 5))
                }
                if (m == 0xDA || m == 0xD9) return null
                i += 2 + len
            }
        }
        return null
    }

    private fun int32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

    private fun int16(b: ByteArray, o: Int): Int = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    /** Null when fine, otherwise why not. */
    fun problem(b: ByteArray): String? {
        val h = header(b) ?: return "isn't a PNG or JPEG"
        val (_, w, hgt) = h
        if (w <= 0 || hgt <= 0) return "has no size"
        if (w > MAX_SIDE || hgt > MAX_SIDE || w.toLong() * hgt > MAX_PIXELS) return "is too big (at most $MAX_SIDE px a side)"
        return null
    }

    fun pixels(b: ByteArray): Long = header(b)?.let { it.second.toLong() * it.third } ?: 0L
}

internal object PicturesJson {
    /**
     * Reads "images", keeping only pictures whose files are in [parts] and pass the checks.
     * Returns the pictures and the bytes they use.
     */
    fun read(o: JSONObject, parts: Map<String, ByteArray>, isZip: Boolean, notes: MutableList<String>): Pair<SkinPictures, Map<String, ByteArray>> {
        val im = o.opt("images") ?: return SkinPictures() to emptyMap()
        if (im !is JSONObject) { notes += "images should be an object"; return SkinPictures() to emptyMap() }
        if (!isZip) { notes += "Images only work in a .driftskin zip, so they were left out"; return SkinPictures() to emptyMap() }
        val slots = LinkedHashMap<PictureSlot, Picture>()
        val used = LinkedHashMap<String, ByteArray>()
        var total = 0L
        fun num(key: String, v: Any?, def: Float, lo: Float, hi: Float): Float {
            if (v == null) return def
            val d = (v as? Number)?.toDouble()
            if (d == null || d.isNaN() || d.isInfinite()) { notes += "$key should be a number"; return def }
            return (Math.round(d.coerceIn(lo.toDouble(), hi.toDouble()) * 100.0) / 100.0).toFloat()
        }
        for (slot in PictureSlot.entries) {
            val v = im.opt(slot.id) ?: continue
            val p = v as? JSONObject ?: run { notes += "images.${slot.id} should be an object"; null } ?: continue
            val file = p.optString("file")
            if (!PictureCheck.nameOk(file)) { notes += "images.${slot.id}: “$file” isn't a .png or .jpg name"; continue }
            val bytes = parts[file] ?: run { notes += "images.${slot.id}: $file isn't in the zip"; null } ?: continue
            val why = PictureCheck.problem(bytes)
            if (why != null) { notes += "images.${slot.id}: $file $why"; continue }
            total += PictureCheck.pixels(bytes)
            if (total > PictureCheck.MAX_TOTAL_PIXELS) { notes += "images.${slot.id}: too many big images, so it was left out"; continue }
            val blendId = p.opt("blend")
            val blend = if (blendId == null) Blend.Normal else Blend.entries.firstOrNull { it.id == blendId }
                ?: run { notes += "images.${slot.id}.blend should be normal, screen or add"; Blend.Normal }
            val where = (p.opt("where") as? JSONArray)?.let { w ->
                (0 until min(w.length(), 4)).mapNotNull { i -> Corner.entries.firstOrNull { it.id == w.opt(i) } }.toSet()
            }?.ifEmpty { null } ?: setOf(Corner.TopLeft, Corner.TopRight)
            val defScale = when (slot) { PictureSlot.Corner -> 0.45f; PictureSlot.Frame -> 1.3f; PictureSlot.Centrepiece -> 1.6f; else -> 1f }
            val (lo, hi) = when (slot) { PictureSlot.Corner -> 0.1f to 0.8f; PictureSlot.Frame -> 0.8f to 1.6f; PictureSlot.Centrepiece -> 1f to 2.4f; else -> 1f to 1f }
            slots[slot] = Picture(
                file = file,
                blend = blend,
                opacity = num("images.${slot.id}.opacity", p.opt("opacity"), 1f, 0f, 1f),
                scale = num("images.${slot.id}.scale", p.opt("scale"), defScale, lo, hi),
                dim = if (slot == PictureSlot.Background) num("images.background.dim", p.opt("dim"), 0f, 0f, 0.8f) else 0f,
                where = if (slot == PictureSlot.Corner) where else setOf(Corner.TopLeft, Corner.TopRight),
            )
            used[file] = bytes
        }
        return SkinPictures(slots) to used
    }

    fun write(o: JSONObject, p: SkinPictures) {
        if (p.isEmpty) return
        val im = JSONObject()
        for ((slot, pic) in p.slots) {
            val j = JSONObject().put("file", pic.file).put("blend", pic.blend.id).put("opacity", pic.opacity.toString().toDouble())
            when (slot) {
                PictureSlot.Background -> j.put("dim", pic.dim.toString().toDouble())
                PictureSlot.Corner -> j.put("scale", pic.scale.toString().toDouble())
                    .put("where", JSONArray(Corner.entries.filter { it in pic.where }.map { it.id }))
                PictureSlot.Frame, PictureSlot.Centrepiece -> j.put("scale", pic.scale.toString().toDouble())
                else -> {}
            }
            im.put(slot.id, j)
        }
        o.put("images", im)
    }
}

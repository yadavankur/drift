package app.drift

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.json.JSONObject
import java.io.ByteArrayInputStream

/**
 * Skin files (#24): a `.driftskin` zip with `skin.json` inside, or a plain `skin.json`.
 *
 * A skin is data, never code. Everything in it is checked: unknown keys are ignored, a value
 * that's wrong or unsafe gets Drift's own value instead (with a note saying so), and a file that
 * isn't a skin at all is refused with a friendly message. Drift never keeps the file it was
 * given: it keeps its own clean copy ([canonical]).
 */
object SkinFile {
    const val FORMAT = "drift-skin"
    /** The newest skin format this Drift understands. */
    const val VERSION = 1
    const val JSON_NAME = "skin.json"

    /** Picked files: at most 5 MB as given, 20 MB unpacked, 64 parts. */
    val LIMITS = SafeZip.Limits(maxInput = 5L * 1024 * 1024, maxEntries = 64, maxEntry = 8L * 1024 * 1024, maxTotal = 20L * 1024 * 1024)
    private const val MAX_JSON = 64 * 1024
    private const val MAX_DEPTH = 16
    private const val MAX_TEXT = 40

    sealed class Result {
        /**
         * Usable. [notes] list anything that was replaced with Drift's own value or left out.
         * [files] are the image bytes the skin's pictures use (checked headers, not yet decoded).
         */
        data class Ok(val skin: Skin, val notes: List<String>, val files: Map<String, ByteArray> = emptyMap()) : Result()
        data class Bad(val message: String) : Result()
    }

    /** Reads a picked file's bytes: a zip (starts with "PK") or plain JSON. */
    fun read(bytes: ByteArray): Result = try {
        if (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            val parts = SafeZip.read(ByteArrayInputStream(bytes), LIMITS) { it == JSON_NAME || PictureCheck.nameOk(it) }
            val json = parts[JSON_NAME] ?: return Result.Bad("That zip has no skin.json inside")
            parse(json, parts, isZip = true)
        } else parse(bytes)
    } catch (e: SafeZip.Refused) {
        Result.Bad(e.message ?: "That file can't be used as a skin")
    } catch (e: Throwable) {
        Result.Bad("That file can't be used as a skin")
    }

    fun parse(bytes: ByteArray, parts: Map<String, ByteArray> = emptyMap(), isZip: Boolean = false): Result {
        if (bytes.size > MAX_JSON) return Result.Bad("That skin file is too big")
        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        if (!text.trimStart().startsWith("{")) return Result.Bad("That isn't a Drift skin")
        if (depth(text) > MAX_DEPTH) return Result.Bad("That skin file is nested too deeply")
        val o = try { JSONObject(text) } catch (e: Throwable) { return Result.Bad("That skin file is damaged (not valid JSON)") }
        if (o.optString("format") != FORMAT) return Result.Bad("That isn't a Drift skin")
        val version = o.opt("version")
        if (version !is Int || version < 1) return Result.Bad("That skin file has no valid version")
        if (version > VERSION) return Result.Bad("That skin was made for a newer Drift. Update Drift to use it.")

        val notes = ArrayList<String>()
        val base = Skin.Base
        val name = cleanText(o.optString("name")).ifEmpty { "Untitled skin" }
        val author = cleanText(o.optString("author"))
        val c = o.optJSONObject("colors")
        fun color(key: String, fallback: Color): Color {
            if (c == null || !c.has(key)) return fallback
            val v = c.opt(key)
            val parsed = (v as? String)?.let { parseColor(it) }
            if (parsed == null) { notes += "colors.$key isn't a colour like \"#FF7A45\""; return fallback }
            return parsed
        }
        val b = base.colors
        var colors = SkinColors(
            background = color("background", b.background),
            surface = color("surface", b.surface),
            accent = color("accent", b.accent),
            accent2 = color("accent2", b.accent2),
            accent3 = color("accent3", b.accent3),
            textLo = color("textLo", b.textLo),
            textHi = color("textHi", b.textHi),
        )
        colors = readable(colors, notes)
        val decor = DecorJson.read(o, notes) { parseColor(it) }
        val (pictures, files) = PicturesJson.read(o, parts, isZip, notes)
        val emblem = o.opt("emblem")?.let { e ->
            (e as? String)?.let { EmojiText.clean(it) } ?: run { notes += "emblem should be one emoji"; null }
        }.orEmpty()
        val layout = o.opt("layout")?.let { l ->
            PlayerLayout.entries.firstOrNull { it.id == l } ?: run {
                notes += "layout: \u201C$l\u201D isn't one of ${PlayerLayout.entries.joinToString { it.id }}"; null
            }
        } ?: PlayerLayout.Drift
        val fonts = o.optJSONObject("fonts")?.let { fo ->
            fun font(key: String): FontChoice {
                val v = fo.opt(key) ?: return FontChoice.Sans
                return FontChoice.entries.firstOrNull { it.id == v } ?: run {
                    notes += "fonts.$key: \u201C$v\u201D isn't one of ${FontChoice.entries.joinToString { it.id }}"; FontChoice.Sans
                }
            }
            SkinFonts(title = font("title"), text = font("text"))
        } ?: SkinFonts()
        return Result.Ok(
            Skin(name = name, colors = colors, author = author, decor = decor, pictures = pictures, emblem = emblem, layout = layout, fonts = fonts),
            notes, files,
        )
    }

    /**
     * Keeps everything readable and nothing invisible: backgrounds and text must be solid, text must
     * stand out from both backgrounds, and the accent must stand out from the background (it's the
     * play button). Anything that fails is swapped for the most readable of Drift's own colour,
     * white or black.
     */
    private fun readable(c: SkinColors, notes: MutableList<String>): SkinColors {
        val base = Skin.Base.colors
        fun solid(key: String, v: Color, fb: Color): Color =
            if (v.alpha >= 0.9f) v else { notes += "colors.$key must be solid"; fb }
        val background = solid("background", c.background, base.background)
        val surface = solid("surface", c.surface, base.surface)
        fun fix(key: String, v: Color, fb: Color, min: Double, against: List<Color>): Color {
            val ok = v.alpha >= 0.9f && against.all { contrast(v, it) >= min }
            if (ok) return v
            notes += "colors.$key was hard to read, so it was changed"
            return listOf(fb, Color.White, Color.Black).maxBy { cand -> against.minOf { contrast(cand, it) } }
        }
        return SkinColors(
            background = background,
            surface = surface,
            accent = fix("accent", c.accent, base.accent, 3.0, listOf(background)),
            accent2 = fix("accent2", c.accent2, base.accent2, 3.0, listOf(background)),
            accent3 = fix("accent3", c.accent3, base.accent3, 3.0, listOf(background)),
            textLo = fix("textLo", c.textLo, base.textLo, 4.5, listOf(background, surface)),
            textHi = fix("textHi", c.textHi, base.textHi, 4.5, listOf(background, surface)),
        )
    }

    /** WCAG contrast ratio (1 to 21). */
    fun contrast(a: Color, b: Color): Double {
        val la = a.luminance() + 0.05
        val lb = b.luminance() + 0.05
        return (maxOf(la, lb) / minOf(la, lb)).toDouble()
    }

    /** "#RRGGBB" or "#AARRGGBB". */
    fun parseColor(s: String): Color? {
        val h = s.trim()
        if (!h.startsWith("#") || (h.length != 7 && h.length != 9)) return null
        val v = h.substring(1).toLongOrNull(16) ?: return null
        return if (h.length == 7) Color(0xFF000000L or v) else Color(v)
    }

    fun formatColor(c: Color): String {
        val argb = c.toArgb()
        return if ((argb ushr 24) == 0xFF) "#%06X".format(argb and 0xFFFFFF) else "#%08X".format(argb)
    }

    /** Short plain text: no control characters or hidden direction marks, at most 40 characters. */
    fun cleanText(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            i += Character.charCount(cp)
            if (Character.isISOControl(cp) || cp in 0x202A..0x202E || cp in 0x2066..0x2069 ||
                cp == 0x200E || cp == 0x200F || cp == 0x061C || cp == 0xFEFF
            ) continue
            sb.appendCodePoint(cp)
        }
        val t = sb.toString().trim().replace(Regex("\\s+"), " ")
        return if (t.codePointCount(0, t.length) <= MAX_TEXT) t else t.substring(0, t.offsetByCodePoints(0, MAX_TEXT)).trimEnd()
    }

    /** Deepest nesting of { and [ outside strings. */
    private fun depth(text: String): Int {
        var d = 0; var max = 0; var inStr = false; var esc = false
        for (ch in text) {
            if (inStr) {
                if (esc) esc = false else if (ch == '\\') esc = true else if (ch == '"') inStr = false
                continue
            }
            when (ch) {
                '"' -> inStr = true
                '{', '[' -> { d++; if (d > max) max = d }
                '}', ']' -> d--
            }
        }
        return max
    }

    /** Drift's own clean copy of a skin, as skin.json. */
    fun toJson(skin: Skin): String {
        val c = skin.colors
        val o = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("name", skin.name)
        if (skin.author.isNotEmpty()) o.put("author", skin.author)
        if (skin.emblem.isNotEmpty()) o.put("emblem", skin.emblem)
        if (skin.layout != PlayerLayout.Drift) o.put("layout", skin.layout.id)
        if (!skin.fonts.isDefault) o.put("fonts", JSONObject().put("title", skin.fonts.title.id).put("text", skin.fonts.text.id))
        o.put(
            "colors", JSONObject()
                .put("background", formatColor(c.background))
                .put("surface", formatColor(c.surface))
                .put("accent", formatColor(c.accent))
                .put("accent2", formatColor(c.accent2))
                .put("accent3", formatColor(c.accent3))
                .put("textLo", formatColor(c.textLo))
                .put("textHi", formatColor(c.textHi)),
        )
        DecorJson.write(o, skin.decor) { formatColor(it) }
        PicturesJson.write(o, skin.pictures)
        return o.toString(2)
    }

    /**
     * The clean copy as a .driftskin zip, which is what Drift stores and shares. [pngs] are Drift's
     * own re-saved images, keyed by their canonical names ([SkinPictures.canonical]).
     */
    fun canonical(skin: Skin, pngs: Map<String, ByteArray> = emptyMap()): ByteArray {
        val clean = skin.copy(pictures = SkinPictures(skin.pictures.canonical().slots.filterValues { it.file in pngs }))
        val entries = LinkedHashMap<String, ByteArray>()
        entries[JSON_NAME] = toJson(clean).toByteArray()
        for (p in clean.pictures.slots.values) entries[p.file] = pngs.getValue(p.file)
        return SafeZip.write(entries)
    }
}

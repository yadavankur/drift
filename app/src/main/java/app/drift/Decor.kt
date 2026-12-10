package app.drift

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.sin

/**
 * Skin decorations made of shapes Drift draws itself (#24): no images, just numbers in skin.json.
 * A shape (circle, star, petal…) is placed by an arrangement: falling particles, a frame around the
 * cover, a halo behind the play button, hangings along the top or bottom, clusters in the corners.
 * Every number is clamped, so a skin can't ask for more than the phone can draw.
 * All of it sits behind the controls.
 */

enum class ShapeKind(val id: String) {
    Circle("circle"), Ring("ring"), Star("star"), Spark("spark"), Petal("petal"), Drop("drop"),
    Heart("heart"), Crescent("crescent"), Diamond("diamond"), Polygon("polygon"), Rect("rect"),
    Line("line"), Snowflake("snowflake"),
    /** Any emoji from the phone's own emoji font (#62): diyas, lanterns, pumpkins… */
    Emoji("emoji");

    companion object {
        fun of(id: String): ShapeKind? = entries.firstOrNull { it.id == id }
    }
}

@Immutable
data class ShapeStyle(
    val kind: ShapeKind = ShapeKind.Circle,
    /** Points of a star or sides of a polygon (3 to 12). */
    val points: Int = 5,
    /** Empty means the skin's three accent colours. */
    val colors: List<Color> = emptyList(),
    /** Size in dp: each shape picks one between min and max. */
    val sizeMin: Float = 4f,
    val sizeMax: Float = 4f,
    val opacityMin: Float = 1f,
    val opacityMax: Float = 1f,
    /** A soft halo around each shape. */
    val glow: Boolean = false,
    /** For [ShapeKind.Emoji]: 1 to 8 emoji, used in turn. */
    val emoji: List<String> = emptyList(),
)

enum class Direction(val id: String) { Fall("fall"), Rise("rise"), Drift("drift") }
enum class React(val id: String) { None("none"), Bass("bass"), Beat("beat") }
enum class Spin(val id: String) { None("none"), Slow("slow"), Beat("beat") }
enum class Around(val id: String) { Ring("ring"), Square("square") }
enum class Glow(val id: String) { Song("song"), Fixed("fixed"), Off("off") }
enum class MotionLevel(val id: String, val factor: Float) { Full("full", 1f), Calm("calm", 0.4f), Still("still", 0f) }
enum class Corner(val id: String) { TopLeft("topLeft"), TopRight("topRight"), BottomLeft("bottomLeft"), BottomRight("bottomRight") }

@Immutable
data class Backdrop(
    /** The breathing glow: from the song's colour (Drift's own), fixed colours, or none. */
    val glow: Glow = Glow.Song,
    /** For [Glow.Fixed]: two colours (empty means accent and accent3). */
    val glowColors: List<Color> = emptyList(),
    /** A top-to-bottom gradient instead of the plain background (empty means plain). */
    val gradient: List<Color> = emptyList(),
)

@Immutable
data class Particles(
    val style: ShapeStyle,
    val count: Int = 40,
    val speed: Float = 1f,
    val direction: Direction = Direction.Fall,
    val spin: Boolean = false,
    val react: React = React.None,
)

/** Shapes around the cover: in a ring, or along the cover's square edge. */
@Immutable
data class Frame(
    val style: ShapeStyle,
    val repeat: Int = 24,
    val rings: Int = 1,
    /** Distance from the cover's centre, as a share of half the cover's width (1 = its edge). */
    val radius: Float = 1.08f,
    val around: Around = Around.Ring,
    val spin: Spin = Spin.None,
)

/** Shapes around the play button. */
@Immutable
data class Halo(
    val style: ShapeStyle,
    val repeat: Int = 12,
    /** Distance from the button's centre, as a share of its radius. */
    val radius: Float = 1.35f,
    val spin: Spin = Spin.Slow,
)

/** A row of shapes along the top and/or bottom, optionally hanging on strings that sway. */
@Immutable
data class Hangings(
    val style: ShapeStyle,
    val count: Int = 7,
    val top: Boolean = true,
    val bottom: Boolean = false,
    val strings: Boolean = true,
    val sway: Boolean = true,
)

@Immutable
data class Corners(
    val style: ShapeStyle,
    val count: Int = 6,
    val where: Set<Corner> = Corner.entries.toSet(),
)

@Immutable
data class Decor(
    val backdrop: Backdrop = Backdrop(),
    val motion: MotionLevel = MotionLevel.Full,
    val particles: Particles? = null,
    val frame: Frame? = null,
    val halo: Halo? = null,
    val hangings: Hangings? = null,
    val corners: Corners? = null,
) {
    val hasBackLayer: Boolean get() = particles != null || hangings != null || corners != null
}

/** Reading and writing decorations in skin.json. Unknown or wrong values get defaults, with a note. */
internal object DecorJson {
    private const val MAX_COLORS = 8

    fun read(o: JSONObject, notes: MutableList<String>, color: (String) -> Color?): Decor {
        fun colors(key: String, a: Any?): List<Color> {
            if (a == null) return emptyList()
            val arr = a as? JSONArray ?: (a as? String)?.let { JSONArray().put(it) }
            if (arr == null) { notes += "$key should be a list of colours"; return emptyList() }
            val out = ArrayList<Color>()
            for (i in 0 until min(arr.length(), MAX_COLORS)) {
                val c = (arr.opt(i) as? String)?.let(color)
                if (c == null) notes += "$key[$i] isn't a colour" else out += c
            }
            return out
        }
        fun num(key: String, v: Any?, def: Float, lo: Float, hi: Float): Float {
            if (v == null) return def
            val d = (v as? Number)?.toDouble()
            if (d == null || d.isNaN() || d.isInfinite()) { notes += "$key should be a number"; return def }
            return q(d.toFloat().coerceIn(lo, hi))
        }
        fun int(key: String, v: Any?, def: Int, lo: Int, hi: Int): Int = num(key, v, def.toFloat(), lo.toFloat(), hi.toFloat()).toInt()
        /** A number, or [min, max]. */
        fun range(key: String, v: Any?, def: Float, lo: Float, hi: Float): Pair<Float, Float> {
            if (v is JSONArray && v.length() == 2) {
                val a = num(key, v.opt(0), def, lo, hi)
                val b = num(key, v.opt(1), def, lo, hi)
                return min(a, b) to max(a, b)
            }
            val x = num(key, v, def, lo, hi)
            return x to x
        }
        fun bool(key: String, v: Any?, def: Boolean): Boolean = when (v) {
            null -> def
            is Boolean -> v
            else -> { notes += "$key should be true or false"; def }
        }
        fun <E : Enum<E>> pick(key: String, v: Any?, def: E, all: List<E>, id: (E) -> String): E {
            if (v == null) return def
            return all.firstOrNull { id(it) == v } ?: run {
                notes += "$key: “$v” isn't one of ${all.joinToString { id(it) }}"
                def
            }
        }
        fun style(key: String, s: JSONObject, defKind: ShapeKind, defSize: Float): ShapeStyle {
            var kind = pick("$key.shape", s.opt("shape"), defKind, ShapeKind.entries) { it.id }
            val emoji = if (kind != ShapeKind.Emoji) emptyList() else {
                val v = s.opt("emoji")
                val raw = when (v) {
                    is String -> listOf(v)
                    is JSONArray -> (0 until min(v.length(), 8)).mapNotNull { v.opt(it) as? String }
                    else -> emptyList()
                }
                raw.mapNotNull { e -> EmojiText.clean(e) ?: run { notes += "$key.emoji: \u201C$e\u201D isn't an emoji"; null } }
            }
            if (kind == ShapeKind.Emoji && emoji.isEmpty()) {
                notes += "$key: emoji shapes need \"emoji\": [\"🎃\"]"
                kind = defKind.takeIf { it != ShapeKind.Emoji } ?: ShapeKind.Circle
            }
            val (smin, smax) = range("$key.size", s.opt("size"), defSize, 1f, 64f)
            val (omin, omax) = range("$key.opacity", s.opt("opacity"), 1f, 0f, 1f)
            return ShapeStyle(
                kind = kind,
                points = int("$key.points", s.opt("points"), 5, 3, 12),
                colors = colors("$key.colors", s.opt("colors")),
                sizeMin = smin, sizeMax = smax, opacityMin = omin, opacityMax = omax,
                glow = bool("$key.glow", s.opt("glow"), false),
                emoji = emoji,
            )
        }
        fun obj(key: String): JSONObject? {
            val v = o.opt(key) ?: return null
            return v as? JSONObject ?: run { notes += "$key should be an object"; null }
        }

        val backdrop = obj("backdrop")?.let { b ->
            Backdrop(
                glow = pick("backdrop.glow", b.opt("glow"), Glow.Song, Glow.entries) { it.id },
                glowColors = colors("backdrop.glowColors", b.opt("glowColors")).take(2),
                gradient = colors("backdrop.gradient", b.opt("gradient")).take(4),
            )
        } ?: Backdrop()
        val motion = pick("motion", o.opt("motion"), MotionLevel.Full, MotionLevel.entries) { it.id }
        val particles = obj("particles")?.let { p ->
            Particles(
                style = style("particles", p, ShapeKind.Circle, 4f),
                count = int("particles.count", p.opt("count"), 40, 1, 150),
                speed = num("particles.speed", p.opt("speed"), 1f, 0f, 3f),
                direction = pick("particles.direction", p.opt("direction"), Direction.Fall, Direction.entries) { it.id },
                spin = bool("particles.spin", p.opt("spin"), false),
                react = pick("particles.react", p.opt("react"), React.None, React.entries) { it.id },
            )
        }
        val frame = obj("frame")?.let { f ->
            val rings = int("frame.rings", f.opt("rings"), 1, 1, 3)
            Frame(
                style = style("frame", f, ShapeKind.Petal, 14f),
                repeat = int("frame.repeat", f.opt("repeat"), 24, 3, 120 / rings),
                rings = rings,
                radius = num("frame.radius", f.opt("radius"), 1.08f, 0.8f, 1.4f),
                around = pick("frame.around", f.opt("around"), Around.Ring, Around.entries) { it.id },
                spin = pick("frame.spin", f.opt("spin"), Spin.None, Spin.entries) { it.id },
            )
        }
        val halo = obj("halo")?.let { h ->
            Halo(
                style = style("halo", h, ShapeKind.Spark, 6f),
                repeat = int("halo.repeat", h.opt("repeat"), 12, 3, 48),
                radius = num("halo.radius", h.opt("radius"), 1.35f, 1f, 2.2f),
                spin = pick("halo.spin", h.opt("spin"), Spin.Slow, Spin.entries) { it.id },
            )
        }
        val hangings = obj("hangings")?.let { g ->
            val where = g.optString("where", "top")
            if (where !in listOf("top", "bottom", "both")) notes += "hangings.where should be top, bottom or both"
            Hangings(
                style = style("hangings", g, ShapeKind.Circle, 10f),
                count = int("hangings.count", g.opt("count"), 7, 1, 24),
                top = where != "bottom",
                bottom = where == "bottom" || where == "both",
                strings = bool("hangings.strings", g.opt("strings"), true),
                sway = bool("hangings.sway", g.opt("sway"), true),
            )
        }
        val corners = obj("corners")?.let { c ->
            val w = c.opt("where")
            val set = if (w is JSONArray) {
                (0 until min(w.length(), 4)).mapNotNull { i ->
                    Corner.entries.firstOrNull { it.id == w.opt(i) } ?: run { notes += "corners.where[$i] isn't a corner"; null }
                }.toSet()
            } else Corner.entries.toSet()
            Corners(
                style = style("corners", c, ShapeKind.Star, 12f),
                count = int("corners.count", c.opt("count"), 6, 1, 12),
                where = set.ifEmpty { Corner.entries.toSet() },
            )
        }
        return Decor(backdrop, motion, particles, frame, halo, hangings, corners)
    }

    /** Rounds to 2 decimals, so Drift's clean copy reads nicely and reads back the same. */
    private fun q(x: Float): Float = (Math.round(x * 100.0) / 100.0).toFloat()
    private fun n(x: Float): Double = x.toString().toDouble()

    fun write(o: JSONObject, d: Decor, color: (Color) -> String) {
        fun colors(l: List<Color>) = JSONArray(l.map(color))
        fun style(s: ShapeStyle) = JSONObject()
            .put("shape", s.kind.id)
            .put("points", s.points)
            .apply { if (s.colors.isNotEmpty()) put("colors", colors(s.colors)) }
            .put("size", JSONArray().put(n(s.sizeMin)).put(n(s.sizeMax)))
            .put("opacity", JSONArray().put(n(s.opacityMin)).put(n(s.opacityMax)))
            .put("glow", s.glow)
            .apply { if (s.emoji.isNotEmpty()) put("emoji", JSONArray(s.emoji)) }
        val b = d.backdrop
        if (b != Backdrop()) {
            o.put("backdrop", JSONObject().put("glow", b.glow.id).apply {
                if (b.glowColors.isNotEmpty()) put("glowColors", colors(b.glowColors))
                if (b.gradient.isNotEmpty()) put("gradient", colors(b.gradient))
            })
        }
        if (d.motion != MotionLevel.Full) o.put("motion", d.motion.id)
        d.particles?.let { p ->
            o.put("particles", style(p.style).put("count", p.count).put("speed", n(p.speed))
                .put("direction", p.direction.id).put("spin", p.spin).put("react", p.react.id))
        }
        d.frame?.let { f ->
            o.put("frame", style(f.style).put("repeat", f.repeat).put("rings", f.rings).put("radius", n(f.radius))
                .put("around", f.around.id).put("spin", f.spin.id))
        }
        d.halo?.let { h ->
            o.put("halo", style(h.style).put("repeat", h.repeat).put("radius", n(h.radius)).put("spin", h.spin.id))
        }
        d.hangings?.let { g ->
            val where = if (g.top && g.bottom) "both" else if (g.bottom) "bottom" else "top"
            o.put("hangings", style(g.style).put("count", g.count).put("where", where)
                .put("strings", g.strings).put("sway", g.sway))
        }
        d.corners?.let { c ->
            o.put("corners", style(c.style).put("count", c.count).put("where", JSONArray(Corner.entries.filter { it in c.where }.map { it.id })))
        }
    }
}

// ---------- drawing ----------

/** The same "random" number every frame for a given shape, so nothing needs remembering. */
private fun rnd(i: Int, salt: Int): Float {
    val x = sin(i * 12.9898 + salt * 78.233) * 43758.5453
    return (x - floor(x)).toFloat()
}

private fun frac(x: Float): Float = x - floor(x)

private fun ShapeStyle.colorFor(i: Int, accents: List<Color>): Color {
    val l = colors.ifEmpty { accents }
    return l[i % l.size]
}

private fun ShapeStyle.emojiFor(i: Int): String? = if (emoji.isEmpty()) null else emoji[i % emoji.size]

private fun ShapeStyle.sizeFor(i: Int): Float = sizeMin + (sizeMax - sizeMin) * rnd(i, 3)
private fun ShapeStyle.alphaFor(i: Int): Float = opacityMin + (opacityMax - opacityMin) * rnd(i, 5)

/** Unit outlines (fitting a circle of radius 1, pointing up), made once per kind. */
private object Outlines {
    private val cache = HashMap<Pair<ShapeKind, Int>, Path>()

    fun of(kind: ShapeKind, points: Int): Path = cache.getOrPut(kind to points) { build(kind, points) }

    private fun star(n: Int, inner: Float) = Path().apply {
        for (k in 0 until n * 2) {
            val r = if (k % 2 == 0) 1f else inner
            val a = (PI * k / n - PI / 2).toFloat()
            if (k == 0) moveTo(r * cos(a), r * sin(a)) else lineTo(r * cos(a), r * sin(a))
        }
        close()
    }

    private fun build(kind: ShapeKind, points: Int): Path = when (kind) {
        ShapeKind.Star -> star(points, 0.45f)
        ShapeKind.Spark -> star(4, 0.22f)
        ShapeKind.Petal -> Path().apply {
            moveTo(0f, 1f)
            quadraticBezierTo(0.8f, 0.1f, 0f, -1f)
            quadraticBezierTo(-0.8f, 0.1f, 0f, 1f)
            close()
        }
        ShapeKind.Drop -> Path().apply {
            moveTo(0f, -1f)
            cubicTo(0.75f, 0.05f, 0.65f, 1f, 0f, 1f)
            cubicTo(-0.65f, 1f, -0.75f, 0.05f, 0f, -1f)
            close()
        }
        ShapeKind.Heart -> Path().apply {
            moveTo(0f, 0.9f)
            cubicTo(-1.1f, 0.1f, -0.9f, -0.9f, 0f, -0.45f)
            cubicTo(0.9f, -0.9f, 1.1f, 0.1f, 0f, 0.9f)
            close()
        }
        ShapeKind.Crescent -> Path().apply {
            val outer = Path().apply { addOval(androidx.compose.ui.geometry.Rect(-1f, -1f, 1f, 1f)) }
            val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(-0.55f, -1.05f, 1.15f, 0.65f)) }
            op(outer, bite, PathOperation.Difference)
        }
        ShapeKind.Diamond -> Path().apply {
            moveTo(0f, -1f); lineTo(0.6f, 0f); lineTo(0f, 1f); lineTo(-0.6f, 0f); close()
        }
        ShapeKind.Polygon -> Path().apply {
            for (k in 0 until points) {
                val a = (2 * PI * k / points - PI / 2).toFloat()
                if (k == 0) moveTo(cos(a), sin(a)) else lineTo(cos(a), sin(a))
            }
            close()
        }
        ShapeKind.Rect -> Path().apply { addRect(androidx.compose.ui.geometry.Rect(-1f, -0.55f, 1f, 0.55f)) }
        ShapeKind.Line -> Path().apply { moveTo(0f, -1f); lineTo(0f, 1f) }
        ShapeKind.Snowflake -> Path().apply {
            for (k in 0 until 6) {
                val a = (PI * k / 3 - PI / 2).toFloat()
                val dx = cos(a); val dy = sin(a)
                moveTo(0f, 0f); lineTo(dx, dy)
                // Two little branches on each arm.
                for (side in listOf(-1f, 1f)) {
                    val b = a + side * (PI / 4).toFloat()
                    moveTo(dx * 0.55f, dy * 0.55f)
                    lineTo(dx * 0.55f + cos(b) * 0.3f, dy * 0.55f + sin(b) * 0.3f)
                }
            }
        }
        ShapeKind.Circle, ShapeKind.Ring, ShapeKind.Emoji -> Path() // drawn another way
    }
}

/** Draws one shape centred at [c], [r] px across its radius, turned [deg] degrees. */
internal fun DrawScope.shape(kind: ShapeKind, points: Int, c: Offset, r: Float, deg: Float, color: Color, glow: Boolean, emoji: String? = null) {
    if (r <= 0.1f || color.alpha <= 0.01f) return
    if (glow) {
        // A soft light that fades out, so it never reads as a button.
        val g = r * 2.4f
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = color.alpha * 0.35f), Color.Transparent), c, g), g, c)
    }
    when (kind) {
        ShapeKind.Emoji -> {
            val img = emoji?.let { EmojiSprites.get(it) } ?: return
            val s = (r * 2).roundToInt().coerceAtLeast(1)
            // Emoji stay upright: a tilted pumpkin just looks wrong.
            drawImage(img, dstOffset = IntOffset((c.x - s / 2f).roundToInt(), (c.y - s / 2f).roundToInt()), dstSize = IntSize(s, s), alpha = color.alpha)
        }
        ShapeKind.Circle -> drawCircle(color, r, c)
        ShapeKind.Ring -> drawCircle(color, r * 0.85f, c, style = Stroke(width = r * 0.3f))
        else -> {
            val path = Outlines.of(kind, points)
            val stroke = kind == ShapeKind.Line || kind == ShapeKind.Snowflake
            translate(c.x, c.y) {
                rotate(deg, pivot = Offset.Zero) {
                    scale(r, r, pivot = Offset.Zero) {
                        if (stroke) drawPath(path, color, style = Stroke(width = 0.16f))
                        else drawPath(path, color)
                    }
                }
            }
        }
    }
}

/** What the decorations move with. Times are already scaled by the skin's motion level. */
internal class DecorClock(val time: Float, val pulse: Float, val bass: Float)

/** Particles, hangings and corner clusters, across the whole screen behind everything else. */
internal fun DrawScope.drawBackLayer(d: Decor, accents: List<Color>, clock: DecorClock) {
    val t = clock.time
    d.corners?.let { c ->
        val s = c.style
        val reach = px(90f)
        for (corner in c.where) {
            val ox = if (corner == Corner.TopLeft || corner == Corner.BottomLeft) 0f else size.width
            val oy = if (corner == Corner.TopLeft || corner == Corner.TopRight) 0f else size.height
            val sx = if (ox == 0f) 1f else -1f
            val sy = if (oy == 0f) 1f else -1f
            for (i in 0 until c.count) {
                val k = i + corner.ordinal * 31
                // Bunched towards the corner: distance grows with the square root.
                val dist = reach * kotlin.math.sqrt(rnd(k, 7))
                val a = (PI / 2 * rnd(k, 8)).toFloat()
                val pos = Offset(ox + sx * dist * cos(a), oy + sy * dist * sin(a))
                val col = s.colorFor(i, accents).let { it.copy(alpha = it.alpha * s.alphaFor(k)) }
                shape(s.kind, s.points, pos, px(s.sizeFor(k)), rnd(k, 9) * 360f + t * 4f, col, s.glow, s.emojiFor(k))
            }
        }
    }
    d.hangings?.let { g ->
        val s = g.style
        val rows = buildList { if (g.top) add(true); if (g.bottom) add(false) }
        for (top in rows) {
            for (i in 0 until g.count) {
                val k = i + if (top) 0 else 100
                val x = size.width * (i + 0.5f) / g.count
                val len = if (top) px(18f + 46f * rnd(k, 11)) else 0f
                val swing = if (g.sway) sin(t * 0.9f + i * 1.3f) * 6f else 0f
                val r = px(s.sizeFor(k))
                val col = s.colorFor(i, accents).let { it.copy(alpha = it.alpha * s.alphaFor(k)) }
                if (top) {
                    rotate(swing, pivot = Offset(x, 0f)) {
                        if (g.strings) drawLine(col.copy(alpha = col.alpha * 0.5f), Offset(x, 0f), Offset(x, len), px(1f))
                        shape(s.kind, s.points, Offset(x, len + r), r, 0f, col, s.glow, s.emojiFor(i))
                    }
                } else {
                    shape(s.kind, s.points, Offset(x, size.height - r - px(4f)), r, swing, col, s.glow, s.emojiFor(i))
                }
            }
        }
    }
    d.particles?.let { p ->
        val s = p.style
        val boost = when (p.react) { React.Bass -> 1f + 0.6f * clock.bass; React.Beat -> 1f + 0.5f * clock.pulse; React.None -> 1f }
        for (i in 0 until p.count) {
            val sp = p.speed * (0.5f + rnd(i, 4)) * 0.05f
            val x0 = rnd(i, 1); val y0 = rnd(i, 2)
            val (fx, fy) = when (p.direction) {
                Direction.Fall -> frac(x0 + sin(t * 0.5f + i) * 0.01f) to frac(y0 + t * sp)
                Direction.Rise -> frac(x0 + sin(t * 0.5f + i) * 0.01f) to 1f - frac(y0 + t * sp)
                Direction.Drift -> {
                    val a = rnd(i, 6) * 2 * PI.toFloat()
                    frac(x0 + t * sp * 0.4f * cos(a)) to frac(y0 + t * sp * 0.4f * sin(a))
                }
            }
            val r = px(s.sizeFor(i)) * boost
            val col = s.colorFor(i, accents).let { it.copy(alpha = (it.alpha * s.alphaFor(i)).coerceIn(0f, 1f)) }
            val deg = if (p.spin) t * 60f * (rnd(i, 10) - 0.5f) + rnd(i, 9) * 360f else 0f
            shape(s.kind, s.points, Offset(fx * size.width, fy * size.height), r, deg, col, s.glow, s.emojiFor(i))
        }
    }
}

private fun spinDeg(spin: Spin, clock: DecorClock): Float = when (spin) {
    Spin.None -> 0f
    Spin.Slow -> clock.time * 6f
    Spin.Beat -> clock.time * 6f + clock.pulse * 8f
}

/** Shapes around the cover. [half] is half the cover's width in px. */
internal fun DrawScope.drawFrame(f: Frame, accents: List<Color>, clock: DecorClock, half: Float) {
    val s = f.style
    val c = center
    val turn = spinDeg(f.spin, clock)
    val swell = if (f.spin == Spin.Beat) 1f + 0.06f * clock.pulse else 1f
    for (ring in 0 until f.rings) {
        val dist = half * (f.radius + 0.14f * ring)
        val shrink = 1f - 0.22f * ring
        for (i in 0 until f.repeat) {
            val k = i + ring * 200
            val at = (i + if (ring % 2 == 1) 0.5f else 0f) / f.repeat
            val (pos, outward) = when (f.around) {
                Around.Ring -> {
                    val a = at * 360f + turn * (if (ring % 2 == 1) -1f else 1f)
                    val rad = Math.toRadians(a.toDouble()).toFloat()
                    Offset(c.x + dist * cos(rad), c.y + dist * sin(rad)) to a + 90f
                }
                Around.Square -> squareSpot(at, dist).let { (p, deg) -> (c + p) to deg }
            }
            val col = s.colorFor(i, accents).let { it.copy(alpha = it.alpha * s.alphaFor(k)) }
            shape(s.kind, s.points, pos, px(s.sizeFor(k)) * shrink * swell, outward, col, s.glow, s.emojiFor(k))
        }
    }
}

/** A spot [t] (0 to 1) of the way round a square of half-size [h], and the outward angle there. */
private fun squareSpot(t: Float, h: Float): Pair<Offset, Float> {
    val side = (t * 4).toInt().coerceIn(0, 3)
    val u = t * 4 - side
    val p = -h + 2 * h * u
    return when (side) {
        0 -> Offset(p, -h) to 0f          // top, pointing up
        1 -> Offset(h, p) to 90f          // right
        2 -> Offset(-p, h) to 180f        // bottom
        else -> Offset(-h, -p) to 270f    // left
    }
}

/** Shapes around the play button. [radius] is the button's radius in px. */
internal fun DrawScope.drawHalo(h: Halo, accents: List<Color>, clock: DecorClock, radius: Float) {
    val s = h.style
    val turn = spinDeg(h.spin, clock)
    val dist = radius * h.radius * (if (h.spin == Spin.Beat) 1f + 0.05f * clock.pulse else 1f)
    for (i in 0 until h.repeat) {
        val a = i * 360f / h.repeat + turn
        val rad = Math.toRadians(a.toDouble()).toFloat()
        val pos = Offset(center.x + dist * cos(rad), center.y + dist * sin(rad))
        val col = s.colorFor(i, accents).let { it.copy(alpha = it.alpha * s.alphaFor(i)) }
        shape(s.kind, s.points, pos, px(s.sizeFor(i)), a + 90f, col, s.glow, s.emojiFor(i))
    }
}

/** dp to px. */
private fun DrawScope.px(dp: Float): Float = dp * density

/**
 * Emoji in skin files (#62): only real emoji get through (pictographs and the joiners, variation
 * selectors, skin tones, flags and keycaps that build them), at most 16 characters. No letters,
 * digits or other text, so a skin can't write words on screen.
 */
object EmojiText {
    fun clean(s: String): String? {
        val t = s.trim()
        if (t.isEmpty() || t.length > 16) return null
        var i = 0
        var picture = false
        while (i < t.length) {
            val cp = t.codePointAt(i)
            i += Character.charCount(cp)
            val ok = when {
                cp == 0x200D || cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3 -> true
                cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F -> true
                cp in 0x1F1E6..0x1F1FF -> { picture = true; true }
                Character.getType(cp) == Character.OTHER_SYMBOL.toInt() -> { picture = true; true }
                else -> false
            }
            if (!ok) return null
        }
        return if (picture) t else null
    }
}

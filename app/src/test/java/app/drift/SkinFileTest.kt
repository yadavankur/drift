package app.drift

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Skin files (#24): untrusted data in, Drift's own clean skin out, never a crash. */
class SkinFileTest {
    private fun ok(r: SkinFile.Result): SkinFile.Result.Ok {
        assertTrue("expected Ok, got $r", r is SkinFile.Result.Ok)
        return r as SkinFile.Result.Ok
    }

    private fun bad(r: SkinFile.Result): String {
        assertTrue("expected Bad, got $r", r is SkinFile.Result.Bad)
        return (r as SkinFile.Result.Bad).message
    }

    private fun json(s: String) = SkinFile.read(s.toByteArray())

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val b = ByteArrayOutputStream()
        ZipOutputStream(b).use { z ->
            for ((n, d) in entries) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() }
        }
        return b.toByteArray()
    }

    private val minimal = """{"format":"drift-skin","version":1,"name":"Test"}"""

    /** The purist check: Drift's own look is a real skin file, and reads back as exactly Skin.Base. */
    @Test
    fun driftItselfIsASkin() {
        val r = ok(SkinFile.read(File("src/main/assets/skins/drift.json").readBytes()))
        assertEquals(Skin.Base, r.skin)
        assertTrue(r.notes.isEmpty())
    }

    @Test
    fun cleanCopyRoundTrips() {
        val skin = Skin("Night", Skin.Base.colors.copy(accent = Color(0xFF44AAFF)), author = "Me")
        val back = ok(SkinFile.read(SkinFile.canonical(skin)))
        assertEquals(skin, back.skin)
        assertEquals(skin, ok(json(SkinFile.toJson(skin))).skin)
    }

    @Test
    fun missingColoursUseDrifts() {
        val r = ok(json(minimal))
        assertEquals(Skin.Base.colors, r.skin.colors)
        assertEquals("Test", r.skin.name)
    }

    @Test
    fun unknownKeysAreIgnored() {
        ok(json("""{"format":"drift-skin","version":1,"name":"X","particles":{"kind":"snow"},"future":[1,2,3]}"""))
    }

    @Test
    fun notASkin() {
        bad(json("""{"format":"something-else","version":1}"""))
        bad(json("hello"))
        bad(json("{not json"))
        bad(SkinFile.read(ByteArray(0)))
        bad(json("""{"format":"drift-skin"}"""))
        bad(json("""{"format":"drift-skin","version":"1"}"""))
    }

    @Test
    fun newerVersionIsRefusedPolitely() {
        assertTrue(bad(json("""{"format":"drift-skin","version":2}""")).contains("newer Drift"))
    }

    @Test
    fun badColoursFallBackWithANote() {
        val r = ok(json("""{"format":"drift-skin","version":1,"colors":{"accent":"red","accent2":12,"accent3":"#12345"}}"""))
        assertEquals(Skin.Base.colors.accent, r.skin.colors.accent)
        assertEquals(Skin.Base.colors.accent2, r.skin.colors.accent2)
        assertEquals(Skin.Base.colors.accent3, r.skin.colors.accent3)
        assertEquals(3, r.notes.size)
    }

    @Test
    fun unreadableTextIsFixed() {
        // Black text on a black background, and see-through text: both replaced with something readable.
        val r = ok(json("""{"format":"drift-skin","version":1,"colors":{"background":"#000000","surface":"#000000","textHi":"#050505","textLo":"#00FFFFFF"}}"""))
        val c = r.skin.colors
        assertTrue(SkinFile.contrast(c.textHi, c.background) >= 4.5)
        assertTrue(SkinFile.contrast(c.textLo, c.background) >= 4.5)
        assertEquals(1f, c.textLo.alpha)
        assertFalse(r.notes.isEmpty())
    }

    @Test
    fun seeThroughBackgroundIsRefused() {
        val r = ok(json("""{"format":"drift-skin","version":1,"colors":{"background":"#00000000"}}"""))
        assertEquals(Skin.Base.colors.background, r.skin.colors.background)
    }

    @Test
    fun namesAreCleanedAndShort() {
        val r = ok(json("""{"format":"drift-skin","version":1,"name":"Evil‮txt.exe\n\u0000 name that goes on and on and on and on and on"}"""))
        val n = r.skin.name
        assertFalse(n.contains('‮'))
        assertFalse(n.any { it.isISOControl() })
        assertTrue(n.length <= 40)
        assertEquals("Untitled skin", ok(json("""{"format":"drift-skin","version":1,"name":"‮‏"}""")).skin.name)
    }

    @Test
    fun deepNestingIsRefused() {
        val deep = "[".repeat(5000) + "]".repeat(5000)
        bad(json("""{"format":"drift-skin","version":1,"x":$deep}"""))
    }

    @Test
    fun hugeJsonIsRefused() {
        bad(json("""{"format":"drift-skin","version":1,"name":"${"a".repeat(70_000)}"}"""))
    }

    @Test
    fun zipWithSkinJson() {
        assertEquals("Test", ok(SkinFile.read(zip("skin.json" to minimal.toByteArray()))).skin.name)
        bad(SkinFile.read(zip("other.json" to minimal.toByteArray())))
    }

    @Test
    fun zipTricksAreRefused() {
        bad(SkinFile.read(zip("../skin.json" to minimal.toByteArray())))
        bad(SkinFile.read(zip("/etc/skin.json" to minimal.toByteArray())))
        bad(SkinFile.read(zip("a\\..\\skin.json" to minimal.toByteArray())))
        // Two parts with the same name (Java won't write one, so rename the second afterwards).
        val twin = zip("skin.json" to minimal.toByteArray(), "skin.jsoX" to minimal.toByteArray())
        val x = "skin.jsoX".toByteArray()
        for (i in 0..twin.size - x.size) {
            if ((x.indices).all { twin[i + it] == x[it] }) twin[i + x.size - 1] = 'n'.code.toByte()
        }
        assertTrue(bad(SkinFile.read(twin)).contains("same name"))
        bad(SkinFile.read(zip(*Array(65) { "f$it.png" to ByteArray(1) })))
    }

    @Test
    fun zipBombIsRefused() {
        // 30 MB of zeros squeezes into a few KB; unpacking stops at the limit instead of filling memory.
        val bomb = zip("skin.json" to ByteArray(30 * 1024 * 1024))
        assertTrue(bomb.size < 200_000)
        assertTrue(bad(SkinFile.read(bomb)).contains("too big"))
    }

    @Test
    fun safeZipCountsWhatItReads() {
        val limits = SafeZip.Limits(maxInput = 1_000_000, maxEntries = 10, maxEntry = 1000, maxTotal = 1500)
        val two = zip("a" to ByteArray(800), "b" to ByteArray(800))
        try {
            SafeZip.read(ByteArrayInputStream(two), limits)
            throw AssertionError("should refuse")
        } catch (e: SafeZip.Refused) { }
        assertEquals(1, SafeZip.read(ByteArrayInputStream(zip("a" to ByteArray(800))), limits).size)
    }

    @Test
    fun colourFormat() {
        assertEquals(Color(0xFFFF7A45), SkinFile.parseColor("#FF7A45"))
        assertEquals(Color(0x80FF7A45), SkinFile.parseColor("#80FF7A45"))
        assertEquals("#FF7A45", SkinFile.formatColor(Color(0xFFFF7A45)))
        assertEquals("#80FF7A45", SkinFile.formatColor(Color(0x80FF7A45)))
        assertEquals(null, SkinFile.parseColor("FF7A45"))
        assertEquals(null, SkinFile.parseColor("#GG7A45"))
    }

    /** Every sample skin on the website reads cleanly, with nothing to fix. */
    @Test
    fun sampleSkinsAreClean() {
        val files = File("../docs/skins").listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        assertTrue(files.isNotEmpty())
        for (f in files) {
            val r = ok(SkinFile.read(f.readBytes()))
            assertTrue("${f.name}: ${r.notes}", r.notes.isEmpty())
            assertEquals(f.name, r.skin, ok(SkinFile.read(SkinFile.canonical(r.skin))).skin)
        }
    }

    @Test
    fun shapesRoundTrip() {
        val r = ok(json("""{"format":"drift-skin","version":1,"name":"S","motion":"calm",
            "backdrop":{"glow":"off","gradient":["#101010","#000000"]},
            "particles":{"shape":"star","points":7,"count":12,"size":[2,5],"opacity":0.5,"speed":1.25,"direction":"drift","spin":true,"react":"bass"},
            "frame":{"shape":"diamond","repeat":20,"rings":3,"around":"square","spin":"beat"},
            "halo":{"shape":"ring","repeat":6},
            "hangings":{"shape":"heart","where":"both","strings":false},
            "corners":{"shape":"crescent","where":["topLeft","bottomRight"]}}"""))
        assertTrue(r.notes.toString(), r.notes.isEmpty())
        val d = r.skin.decor
        assertEquals(MotionLevel.Calm, d.motion)
        assertEquals(ShapeKind.Star, d.particles!!.style.kind)
        assertEquals(7, d.particles!!.style.points)
        assertEquals(Around.Square, d.frame!!.around)
        assertEquals(setOf(Corner.TopLeft, Corner.BottomRight), d.corners!!.where)
        assertTrue(d.hangings!!.top && d.hangings!!.bottom)
        assertEquals(r.skin, ok(SkinFile.read(SkinFile.canonical(r.skin))).skin)
    }

    @Test
    fun shapesAreClamped() {
        val r = ok(json("""{"format":"drift-skin","version":1,
            "particles":{"count":100000,"size":999,"speed":-5,"opacity":[3,-1]},
            "frame":{"repeat":100000,"rings":50,"radius":9},
            "halo":{"repeat":-3},
            "corners":{"count":1000}}"""))
        val d = r.skin.decor
        assertEquals(150, d.particles!!.count)
        assertEquals(64f, d.particles!!.style.sizeMax)
        assertEquals(0f, d.particles!!.speed)
        assertEquals(0f, d.particles!!.style.opacityMin)
        assertEquals(1f, d.particles!!.style.opacityMax)
        assertEquals(3, d.frame!!.rings)
        assertTrue(d.frame!!.rings * d.frame!!.repeat <= 120)
        assertEquals(1.4f, d.frame!!.radius)
        assertEquals(3, d.halo!!.repeat)
        assertEquals(12, d.corners!!.count)
    }

    @Test
    fun wrongShapeValuesGetDefaultsWithNotes() {
        val r = ok(json("""{"format":"drift-skin","version":1,
            "particles":{"shape":"dragon","direction":"sideways","count":"lots","colors":["#zzz", 5]},
            "frame":"petals", "motion":"wild"}"""))
        assertEquals(ShapeKind.Circle, r.skin.decor.particles!!.style.kind)
        assertEquals(Direction.Fall, r.skin.decor.particles!!.direction)
        assertEquals(40, r.skin.decor.particles!!.count)
        assertTrue(r.skin.decor.particles!!.style.colors.isEmpty())
        assertEquals(null, r.skin.decor.frame)
        assertEquals(MotionLevel.Full, r.skin.decor.motion)
        assertTrue(r.notes.size >= 6)
    }
}

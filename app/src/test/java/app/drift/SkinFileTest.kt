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

    // ---------- pictures ----------

    private fun png(w: Int, h: Int): ByteArray {
        val b = ByteArray(33)
        val sig = intArrayOf(0x89, 'P'.code, 'N'.code, 'G'.code, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I'.code, 'H'.code, 'D'.code, 'R'.code)
        sig.forEachIndexed { i, v -> b[i] = v.toByte() }
        fun put32(o: Int, v: Int) { b[o] = (v ushr 24).toByte(); b[o + 1] = (v ushr 16).toByte(); b[o + 2] = (v ushr 8).toByte(); b[o + 3] = v.toByte() }
        put32(16, w); put32(20, h)
        return b
    }

    private fun jpeg(w: Int, h: Int): ByteArray {
        val l = listOf(
            0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 'J'.code, 'F'.code, 'I'.code, 'F'.code, 0, 1, 1, 0, 0, 1, 0, 1, 0, 0,
            0xFF, 0xC0, 0x00, 0x11, 0x08, h shr 8, h and 0xFF, w shr 8, w and 0xFF, 3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1,
        )
        return ByteArray(l.size) { l[it].toByte() }
    }

    @Test
    fun pictureHeaders() {
        assertEquals(Triple(PictureCheck.Kind.Png, 100, 50), PictureCheck.header(png(100, 50)))
        assertEquals(Triple(PictureCheck.Kind.Jpeg, 640, 480), PictureCheck.header(jpeg(640, 480)))
        assertEquals(null, PictureCheck.header("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray()))
        assertEquals(null, PictureCheck.header("GIF89a..........".toByteArray()))
        assertEquals(null, PictureCheck.header("<svg xmlns=...>".toByteArray()))
        assertEquals(null, PictureCheck.problem(png(1024, 1024)))
        assertTrue(PictureCheck.problem(png(100_000, 10))!!.contains("too big"))
        assertEquals(null, PictureCheck.problem(png(4096, 4096)))
        assertTrue(PictureCheck.problem(png(4000, 4500)) != null)
        assertTrue(PictureCheck.problem(png(0, 10)) != null)
    }

    private val withFrame = """{"format":"drift-skin","version":1,"name":"P","images":{"frame":{"file":"f.png","blend":"screen","scale":9}}}"""

    @Test
    fun picturesComeFromTheZip() {
        val r = ok(SkinFile.read(zip("skin.json" to withFrame.toByteArray(), "f.png" to png(800, 800))))
        assertTrue(r.notes.toString(), r.notes.isEmpty())
        val pic = r.skin.pictures[PictureSlot.Frame]!!
        assertEquals(Blend.Screen, pic.blend)
        assertEquals(1.6f, pic.scale)
        assertTrue(r.files.containsKey("f.png"))
        // The clean copy uses Drift's own names.
        assertEquals("images/frame.png", r.skin.pictures.canonical()[PictureSlot.Frame]!!.file)
    }

    @Test
    fun picturesNeedAZip() {
        val r = ok(json(withFrame))
        assertTrue(r.skin.pictures.isEmpty)
        assertTrue(r.notes.any { it.contains("zip") })
    }

    @Test
    fun badPicturesAreLeftOut() {
        // Missing, a GIF pretending to be a PNG, too big, and an odd name: the skin still loads.
        val j = """{"format":"drift-skin","version":1,"images":{
            "frame":{"file":"missing.png"},
            "top":{"file":"fake.png"},
            "background":{"file":"huge.png"},
            "corner":{"file":"../x.png"}}}"""
        val r = ok(SkinFile.read(zip("skin.json" to j.toByteArray(), "fake.png" to "GIF89a..........".toByteArray(), "huge.png" to png(9000, 9000))))
        assertTrue(r.skin.pictures.isEmpty)
        assertEquals(4, r.notes.size)
        assertTrue(r.files.isEmpty())
    }

    @Test
    fun tooManyBigPicturesAreLeftOut() {
        val j = """{"format":"drift-skin","version":1,"images":{
            "background":{"file":"a.png"},"top":{"file":"b.png"},"bottom":{"file":"c.png"},"frame":{"file":"d.png"}}}"""
        val big = png(4096, 4096) // 16 MP each; 40 MP in all
        val r = ok(SkinFile.read(zip("skin.json" to j.toByteArray(), "a.png" to big, "b.png" to big, "c.png" to big, "d.png" to big)))
        assertEquals(2, r.skin.pictures.slots.size)
    }

    @Test
    fun sampleZipSkinIsClean() {
        val files = File("../docs/skins").listFiles { f -> f.name.endsWith(".driftskin") }.orEmpty()
        assertTrue(files.isNotEmpty())
        for (f in files) {
            val r = ok(SkinFile.read(f.readBytes()))
            assertTrue("${f.name}: ${r.notes}", r.notes.isEmpty())
            assertFalse(r.skin.pictures.isEmpty)
        }
    }

    // ---------- emoji (#62) ----------

    @Test
    fun emojiOnlyLetsEmojiThrough() {
        for (ok in listOf("🎃", "🪔", "🏮", "⭐", "✨", "🇮🇳", "👍🏽", "👨‍👩‍👧", "❤️")) assertEquals(ok, EmojiText.clean(ok))
        for (bad in listOf("", "A", "hi", "🎃 boo", "123", "http://x", "\u202E🎃", "🎃🎃🎃🎃🎃🎃🎃🎃🎃")) assertEquals(bad, null, EmojiText.clean(bad))
    }

    @Test
    fun emojiShapesAndEmblem() {
        val r = ok(json("""{"format":"drift-skin","version":1,"emblem":"🎄",
            "halo":{"shape":"emoji","emoji":["🎄","⭐","nope"]},
            "particles":{"shape":"emoji"}}"""))
        assertEquals("🎄", r.skin.emblem)
        assertEquals(listOf("🎄", "⭐"), r.skin.decor.halo!!.style.emoji)
        assertEquals(ShapeKind.Circle, r.skin.decor.particles!!.style.kind)
        assertEquals(2, r.notes.size)
        assertEquals(r.skin, ok(SkinFile.read(SkinFile.canonical(r.skin))).skin)
        assertEquals("", ok(json("""{"format":"drift-skin","version":1,"emblem":"Hello"}""")).skin.emblem)
    }

    // ---------- layouts and fonts ----------

    @Test
    fun layoutsAndFonts() {
        val r = ok(json("""{"format":"drift-skin","version":1,"layout":"tape","fonts":{"title":"orbitron","text":"mono"}}"""))
        assertEquals(PlayerLayout.Tape, r.skin.layout)
        assertEquals(SkinFonts(FontChoice.Orbitron, FontChoice.Mono), r.skin.fonts)
        assertEquals(r.skin, ok(SkinFile.read(SkinFile.canonical(r.skin))).skin)
        val bad = ok(json("""{"format":"drift-skin","version":1,"layout":"spaceship","fonts":{"title":"Comic Sans","text":"/system/fonts/x.ttf"}}"""))
        assertEquals(PlayerLayout.Drift, bad.skin.layout)
        assertEquals(SkinFonts(), bad.skin.fonts)
        assertEquals(3, bad.notes.size)
    }

    @Test
    fun lightSkins() {
        val r = ok(json("""{"format":"drift-skin","version":1,"colors":{"background":"#FFFFFF","surface":"#F2F2F2","textHi":"#FFFFFF","textLo":"#EEEEEE"}}"""))
        assertTrue(r.skin.isLight)
        // White text on white gets replaced with something readable (black).
        assertTrue(SkinFile.contrast(r.skin.colors.textHi, r.skin.colors.background) >= 4.5)
        assertTrue(SkinFile.contrast(r.skin.colors.textLo, r.skin.colors.surface) >= 4.5)
        assertFalse(Skin.Base.isLight)
    }

    @Test
    fun emojiAvatars() {
        assertEquals("🐼", leadingEmoji("🐼 Trisha"))
        assertEquals("🐼", leadingEmoji("🐼Trisha"))
        assertEquals("👩‍🎤", leadingEmoji("👩‍🎤 Gunz"))
        assertEquals(null, leadingEmoji("Ankur"))
        assertEquals(null, leadingEmoji(""))
        assertEquals(null, leadingEmoji("1 Direction"))
    }
}

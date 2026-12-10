package app.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "Make a skin with AI" (#24) and the built-in gallery. */
class SkinAiTest {
    @Test
    fun promptKnowsEverything() {
        val p = SkinAi.prompt()
        for (k in ShapeKind.entries) assertTrue(k.id, p.contains(k.id))
        for (l in PlayerLayout.entries) assertTrue(l.id, p.contains(l.id))
        for (f in FontChoice.entries) assertTrue(f.id, p.contains(f.id))
        assertTrue(p.trimEnd().endsWith(SkinAi.QUESTION.last()))
    }

    @Test
    fun readsTheAisAnswer() {
        val answer = """Here's a cosy autumn skin with falling leaves!

```json
{"format": "drift-skin", "version": 1, "name": "Autumn", "emblem": "🍂",
 "colors": {"accent": "#FF8A3D"},
 "particles": {"shape": "emoji", "emoji": ["🍂", "🍁"], "count": 18}}
```
Enjoy {and tell me} if you want changes."""
        val r = SkinAi.read(answer)
        assertTrue(r.toString(), r is SkinFile.Result.Ok)
        r as SkinFile.Result.Ok
        assertEquals("Autumn", r.skin.name)
        assertEquals(listOf("🍂", "🍁"), r.skin.decor.particles!!.style.emoji)
        assertTrue(r.notes.isEmpty())
    }

    @Test
    fun nothingUsefulIsRefused() {
        assertTrue(SkinAi.read("") is SkinFile.Result.Bad)
        assertTrue(SkinAi.read("Sure! Tell me more about the look you want.") is SkinFile.Result.Bad)
        assertTrue(SkinAi.read("""{"drift-list": 1, "rules": "title contains x"}""") is SkinFile.Result.Bad)
    }

    /** The gallery inside the app is exactly the sample skins on the website, all clean. */
    @Test
    fun galleryMatchesTheWebsite() {
        for (name in SkinStore.GALLERY) {
            val inApp = File("src/main/assets/gallery/$name").readBytes()
            val site = File("../docs/skins/$name").readBytes()
            assertTrue(name, inApp.contentEquals(site))
            val r = SkinFile.read(inApp)
            assertTrue("$name: $r", r is SkinFile.Result.Ok && r.notes.isEmpty())
        }
        val files = File("src/main/assets/gallery").list().orEmpty().toSet()
        assertEquals(SkinStore.GALLERY.toSet(), files)
    }
}

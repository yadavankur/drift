package app.drift

import app.drift.Smart.Field.*
import app.drift.Smart.Op.*
import org.junit.Test
import org.junit.Assert.*

class SmartTest {
    data class S(val title: String, val artist: String = "", val album: String = "", val folder: String = "Music/", val file: String = "")
    val lib = listOf(
        S("Zelda - Main Theme"), S("Kirby Dream Land OST"), S("Ghost of Yotei - Calm"), S("Mario OST"),
        S("Ghost OST Remix"), S("Haley Reinhart - Can't Help Falling In Love"), S("Final Fantasy VII OST"),
    )
    fun text(s: S, f: Smart.Field) = when (f) {
        ANY -> "${s.title} ${s.artist} ${s.album} ${s.file}"; TITLE -> s.title; ARTIST -> s.artist
        ALBUM -> s.album; FOLDER -> s.folder; FILE -> s.file
    }.lowercase()
    fun run(g: Smart.Group) = lib.filter { s -> Smart.matches(g, { f -> text(s, f) }) }.map { it.title }

    @Test fun zeldaOrKirby() {
        val g = Smart.parse("title contains (Zelda, Kirby)")
        assertEquals(listOf("Zelda - Main Theme", "Kirby Dream Land OST"), run(g))
        val g2 = Smart.parse("title = \"*zelda*\" or title = \"*Kirby*\"")
        assertEquals(run(g), run(g2))
        assertEquals(run(g), run(Smart.parse("title in (zelda, kirby)")))
    }
    @Test fun ostNotGhost() {
        val g = Smart.parse("title has word OST and title doesn't contain ghost")
        assertEquals(listOf("Kirby Dream Land OST", "Mario OST", "Final Fantasy VII OST"), run(g))
        assertEquals(run(g), run(Smart.parse("title has word ost and title not contains GHOST")))
    }
    @Test fun wholeWord() {
        val all = run(Smart.parse("title contains ost"))
        assertTrue(all.contains("Ghost of Yotei - Calm"))
        assertFalse(run(Smart.parse("title has word ost")).contains("Ghost of Yotei - Calm"))
    }
    @Test fun precedenceAndGroups() {
        val g = Smart.parse("title contains mario or title contains kirby and title contains ost")
        assertFalse(g.matchAll); assertEquals(2, g.items.size.toLong())
        val g2 = Smart.parse("(title contains mario or title contains kirby) and title contains ost")
        assertTrue(g2.matchAll)
        assertEquals(listOf("Kirby Dream Land OST", "Mario OST"), run(g2))
    }
    @Test fun multiWordAndQuotes() {
        assertEquals(listOf("Final Fantasy VII OST"), run(Smart.parse("title contains final fantasy")))
        assertEquals(listOf("Haley Reinhart - Can't Help Falling In Love"), run(Smart.parse("title starts with \"haley reinhart\"")))
        assertEquals(listOf("Ghost of Yotei - Calm"), run(Smart.parse("title ends with calm")))
        assertEquals(listOf("Ghost of Yotei - Calm"), run(Smart.parse("title is *calm")))
    }
    @Test fun roundTrip() {
        for (s in listOf(
            "title contains (Zelda, Kirby)",
            "title has word OST and title doesn't contain ghost",
            "(title contains mario or title contains kirby) and title contains ost",
            "anything contains \"final fantasy\" or file name ends with .mp3",
            "title is \"and\"",
        )) {
            val g = Smart.parse(s)
            val txt = Smart.format(g)
            assertEquals("round trip of: $s -> $txt", g, Smart.parse(txt))
            assertEquals(g, Smart.groupFromJson(Smart.toJson(g)))
        }
    }
    @Test fun errors() {
        for (bad in listOf("titel contains x", "title likes x", "title contains", "(title contains x", "title contains \"x", "title contains x title contains y")) {
            try { Smart.parse(bad); fail("should not parse: $bad") } catch (e: Smart.ParseError) { println("$bad  ->  ${e.message}") }
        }
    }
    @Test fun migration() {
        val g = Smart.fromQuery("OST", true)
        assertEquals(listOf("Kirby Dream Land OST", "Mario OST", "Ghost OST Remix", "Final Fantasy VII OST"), run(g))
    }
}

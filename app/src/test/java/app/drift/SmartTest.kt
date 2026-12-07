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
        else -> ""
    }.lowercase()
    fun song(s: S) = object : Smart.Song {
        override val now = 0L
        override fun text(f: Smart.Field) = text(s, f)
        override fun number(f: Smart.Field) = 0.0
        override fun date(f: Smart.Field): Long? = null
        override fun flag(f: Smart.Field) = false
    }
    fun run(g: Smart.Group) = lib.filter { s -> Smart.matches(g, song(s)) }.map { it.title }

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

class SmartV2Test {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    data class X(
        val title: String, val plays30: Int = 0, val plays: Int = 0, val skips: Int = 0, val finishes: Int = 0,
        val lengthMin: Double = 3.0, val addedDaysAgo: Int = 400, val playedDaysAgo: Int? = null,
        val hearted: Boolean = false, val rare: Boolean = false, val lists: String = "", val score: Double = 1.0,
    )

    private fun song(x: X) = object : Smart.Song {
        override val now = this@SmartV2Test.now
        override fun text(f: Smart.Field) = when (f) {
            Smart.Field.PLAYLIST -> x.lists.lowercase()
            else -> x.title.lowercase()
        }
        override fun number(f: Smart.Field) = when (f) {
            Smart.Field.PLAYS30 -> x.plays30.toDouble(); Smart.Field.PLAYS -> x.plays.toDouble()
            Smart.Field.SKIPS -> x.skips.toDouble(); Smart.Field.FINISHES -> x.finishes.toDouble()
            Smart.Field.LENGTH -> x.lengthMin; Smart.Field.SCORE -> x.score
            else -> 0.0
        }
        override fun date(f: Smart.Field) = when (f) {
            Smart.Field.ADDED -> now - x.addedDaysAgo * day
            Smart.Field.PLAYED -> x.playedDaysAgo?.let { now - it * day }
            else -> null
        }
        override fun flag(f: Smart.Field) = if (f == Smart.Field.HEARTED) x.hearted else x.rare
    }

    private val lib = listOf(
        X("Zelda Theme", plays30 = 5, plays = 20, playedDaysAgo = 1, hearted = true, score = 3.0),
        X("Kirby OST", plays30 = 3, plays = 4, playedDaysAgo = 2, addedDaysAgo = 10),
        X("Old Song", plays = 9, playedDaysAgo = 300, lengthMin = 7.5),
        X("Fresh", addedDaysAgo = 3),
        X("Skippy", skips = 8, rare = true, playedDaysAgo = 5, plays = 1, lists = "Road trip"),
        X("Loved Lost", hearted = true, plays = 2, playedDaysAgo = 40, lists = "Road trip\nChill"),
    )

    private fun run(s: String) = Smart.apply(Smart.parse(s), lib) { song(it) }.map { it.title }

    @Test fun numbersDatesFlags() {
        assertEquals(listOf("Zelda Theme", "Kirby OST"), run("plays30 >= 3 sort by plays30 desc"))
        assertEquals(listOf("Fresh", "Kirby OST"), run("added in last 30 days sort by added desc"))
        assertEquals(listOf("Old Song"), run("played more than 180 days ago"))
        assertEquals(listOf("Old Song"), run("played more than 6 months ago"))
        assertEquals(listOf("Fresh"), run("played never"))
        assertEquals(listOf("Loved Lost"), run("hearted is yes and plays30 = 0"))
        assertEquals(listOf("Zelda Theme", "Loved Lost"), run("hearted"))
        assertEquals(4, run("not hearted").size)
        assertEquals(listOf("Skippy"), run("rare is yes"))
        assertEquals(listOf("Old Song"), run("length > 6"))
        assertEquals(listOf("Skippy", "Loved Lost"), run("playlist contains road trip"))
    }

    @Test fun sortAndLimitAlone() {
        assertEquals(listOf("Zelda Theme", "Kirby OST", "Skippy"), run("played ever sort by played desc limit 3"))
        assertEquals(listOf("Fresh", "Kirby OST"), run("sort by added desc limit 2"))
        assertEquals(listOf("Fresh", "Kirby OST"), run("limit 2 sort by added newest"))
    }

    @Test fun valuesStayWhole() {
        // A field word inside a text value isn't mistaken for a new rule.
        val g = Smart.parse("title contains final score and plays > 1")
        assertEquals(listOf("final score"), (g.items[0] as Smart.Rule).values)
    }

    @Test fun v2RoundTrip() {
        for (s in listOf(
            "plays30 >= 3 sort by plays30 desc",
            "played more than 180 days ago or played never",
            "hearted is yes and plays30 = 0",
            "sort by added desc limit 15",
            "(title contains (Zelda, Kirby) or hearted is yes) and length < 4.5 sort by title asc limit 20",
        )) {
            val g = Smart.parse(s)
            assertEquals("round trip of: $s -> ${Smart.format(g)}", g, Smart.parse(Smart.format(g)))
            assertEquals(g, Smart.groupFromJson(Smart.toJson(g)))
        }
    }

    @Test fun templatesAllParse() {
        for (t in Templates.all) {
            val g = t.group
            assertTrue(t.name, Smart.usable(g))
            assertEquals(t.name, g, Smart.parse(Smart.format(g)))
        }
    }

    @Test fun friendlyErrors() {
        for (bad in listOf("plays >= lots", "added in last days", "sort by", "limit zero", "score", "not title contains x")) {
            try { Smart.parse(bad); fail("should not parse: $bad") } catch (e: Smart.ParseError) { println("$bad  ->  ${e.message}") }
        }
    }
}

class SmartAiTest {
    @Test fun readsAnswersWithProseAndFences() {
        val answer = """
            Here's a list of your Nintendo music that you haven't played lately:
            ```json
            {"drift-list": 1, "name": "Nintendo, not lately", "rules": "title contains (Zelda, Kirby, Pikmin) and plays30 = 0 sort by added desc"}
            ```
            Want me to change anything?
        """.trimIndent()
        val r = AiBuild.read(answer)
        assertEquals("Nintendo, not lately", r.name)
        assertEquals(Smart.Field.ADDED, r.group.sort)
        assertEquals(2, r.group.items.size.toLong())
    }

    @Test fun readsBareJsonAndBareRules() {
        assertEquals("OST", AiBuild.read("{\"name\":\"OST\",\"rules\":\"title has word ost\"}").name)
        assertTrue(Smart.usable(AiBuild.read("title contains zelda").group))
        // A brace inside a value doesn't confuse the reader.
        assertEquals("a {b}", AiBuild.read("ok {\"rules\":\"title contains x\",\"name\":\"a {b}\"} done").name)
    }

    @Test fun friendlyImportErrors() {
        for (bad in listOf("", "I can't help with that", "{\"drift-list\":1,\"name\":\"x\",\"rules\":\"genre is rock\"}")) {
            try { AiBuild.read(bad); fail("should not import: $bad") } catch (e: AiBuild.ImportError) { println("[$bad] -> ${e.message}") }
        }
    }

    @Test fun promptExamplesAndFieldsAreReal() {
        val p = AiBuild.prompt()
        for (f in Smart.Field.entries) assertTrue(f.word, p.contains(f.word))
        assertTrue(p.trimEnd().endsWith("Short songs under 3 minutes"))
        assertTrue(p.contains("Try this search:"))
        // Every example line in the prompt parses.
        p.lines().filter { it.startsWith("- ") && Templates.all.any { t -> it.startsWith("- ${t.name}:") } }
            .forEach { Smart.parse(it.substringAfter(": ")) }
        println("prompt length: ${p.length} chars")
    }
}

class SongLineTest {
    private fun line(title: String, artist: String?, album: String?, folder: String, base: String? = "Music/") =
        SongLine.of(title, artist, album, folder, base).line

    @Test fun examples() {
        assertEquals("Patrick Doyle (Thor)", line("Can You See Jane?", "Patrick Doyle", "Thor", "Music/"))
        assertEquals("Hans Zimmer, A. R. Rahman /OST/", line("Rama Theme", "Hans Zimmer, A. R. Rahman", "OST", "Music/OST/"))
        assertEquals("Ramin Djawadi", line("Paint It Black", "Ramin Djawadi", "Music", "Music/"))
        assertEquals("/Download/", line("Caravan Village Dusk", null, "Download", "Download/"))
        assertEquals("", line("Song", "<unknown>", "Music", "Music/"))
    }

    @Test fun twoArtistsAtMost() {
        assertEquals("A, B", line("x", "A, B & C", null, "Music/"))
        assertEquals("Atif Aslam, Shreya Ghoshal", line("x", "Atif Aslam feat. Shreya Ghoshal", null, "Music/"))
    }

    @Test fun albumSkippedWhenRedundant() {
        assertEquals("Hans Zimmer", line("Ramayana (The Introduction)", "Hans Zimmer", "Ramayana", "Music/"))
        assertEquals("Adele", line("Hello", "Adele", "Adele", "Music/"))
        val p = SongLine.of("Can You See Jane?", "Patrick Doyle", "Thor", "Music/", "Music/")
        assertEquals("Patrick Doyle", p.underTitle)
        assertEquals("Hans Zimmer /OST/", SongLine.of("Rama Theme", "Hans Zimmer", null, "Music/OST/", "Music/").underTitle)
    }
}

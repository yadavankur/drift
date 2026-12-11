package app.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Seasonal looks (#59): festival dates worked out on the phone, close enough for a window. */
class SeasonalTest {
    private fun d(s: String) = LocalDate.parse(s)

    private fun near(f: Festival, real: List<String>, days: Int) {
        for (s in real) {
            val r = d(s)
            val got = if (f == Festival.Eid) Seasonal.eidAlFitr(r.year).minByOrNull { abs(ChronoUnit.DAYS.between(it, r)) }!! else Seasonal.day(f, r.year)
            assertTrue("$f $r: got $got", abs(ChronoUnit.DAYS.between(got, r)) <= days)
        }
    }

    @Test
    fun easterIsExact() {
        assertEquals(d("2024-03-31"), Seasonal.easter(2024))
        assertEquals(d("2025-04-20"), Seasonal.easter(2025))
        assertEquals(d("2026-04-05"), Seasonal.easter(2026))
        assertEquals(d("2027-03-28"), Seasonal.easter(2027))
        assertEquals(d("2030-04-21"), Seasonal.easter(2030))
    }

    @Test
    fun moonFestivals() {
        near(Festival.Diwali, listOf("2020-11-14", "2022-10-24", "2023-11-12", "2024-11-01", "2025-10-20", "2026-11-08", "2027-10-29", "2028-10-17"), 2)
        near(Festival.Holi, listOf("2021-03-29", "2023-03-08", "2024-03-25", "2025-03-14", "2026-03-04", "2027-03-22", "2028-03-11"), 1)
        near(Festival.LunarNewYear, listOf("2020-01-25", "2023-01-22", "2024-02-10", "2025-01-29", "2026-02-17", "2027-02-06", "2028-01-26"), 1)
        near(Festival.MidAutumn, listOf("2020-10-01", "2023-09-29", "2024-09-17", "2025-10-06", "2026-09-25", "2027-09-15", "2028-10-03"), 1)
        near(Festival.Eid, listOf("2023-04-21", "2024-04-10", "2025-03-30", "2026-03-20", "2027-03-09", "2028-02-26", "2030-02-04"), 1)
    }

    @Test
    fun windows() {
        assertEquals(listOf(Festival.Christmas), Seasonal.active(d("2026-12-22")))
        assertEquals(listOf(Festival.Christmas), Seasonal.active(d("2026-12-28")))
        assertTrue(Seasonal.active(d("2026-12-21")).isEmpty())
        assertTrue(Seasonal.active(d("2026-12-30")).isEmpty())
        assertEquals(listOf(Festival.NewYear), Seasonal.active(d("2026-12-31")))
        assertEquals(listOf(Festival.NewYear), Seasonal.active(d("2027-01-01")))
        assertTrue(Seasonal.active(d("2027-01-02")).isEmpty())
        assertEquals(listOf(Festival.Halloween), Seasonal.active(d("2026-10-25")))
        assertTrue(Seasonal.active(d("2026-11-01")).isEmpty() || Seasonal.active(d("2026-11-01")) == listOf(Festival.Diwali))
        // 2027: Easter is 28 Mar, so Sat 27 to Mon 29.
        assertTrue(Festival.Easter in Seasonal.active(d("2027-03-27")))
        assertTrue(Festival.Easter in Seasonal.active(d("2027-03-29")))
        assertTrue(Festival.Easter !in Seasonal.active(d("2027-03-30")))
        // 2027: Diwali (~29 Oct) lands in Halloween week: together they're Lights & Spirits.
        assertEquals(listOf(Festival.LightsSpirits), Seasonal.active(d("2027-10-29")))
        assertEquals(Festival.LightsSpirits, Seasonal.pick(d("2027-10-29")))
        assertEquals(Festival.Halloween, Seasonal.pick(d("2027-10-25")))
        assertEquals(null, Seasonal.pick(d("2027-07-01")))
    }

    @Test
    fun aboutSevenWeeksAYear() {
        var on = 0
        var day = d("2027-01-01")
        while (day.year == 2027) { if (Seasonal.active(day).isNotEmpty()) on++; day = day.plusDays(1) }
        assertTrue("$on days", on in 40..62)
    }

    /** Every seasonal look is a clean skin file with shapes only. */
    @Test
    fun looksAreClean() {
        for (f in Festival.entries) {
            val r = SkinFile.read(File("src/main/assets/seasonal/${f.id}.json").readBytes())
            assertTrue("${f.id}: $r", r is SkinFile.Result.Ok && r.notes.isEmpty())
            val decor = (r as SkinFile.Result.Ok).skin.decor
            assertEquals(MotionLevel.Calm, decor.motion)
            assertTrue(r.skin.pictures.isEmpty)
            // Every look carries at least one emoji (#62).
            val styles = listOfNotNull(decor.particles?.style, decor.halo?.style, decor.hangings?.style, decor.corners?.style, decor.frame?.style)
            assertTrue(f.id, styles.any { it.kind == ShapeKind.Emoji && it.emoji.isNotEmpty() })
            assertTrue(EmojiText.clean(f.emoji) != null)
        }
    }

    @Test
    fun clashRules() {
        // MAR10 beats Eid week (own day, and secular).
        assertEquals(Festival.Mar10, Seasonal.pick(d("2027-03-10")))
        // Pi Day beats Holi week; Holi on its own day.
        assertEquals(Festival.PiDay, Seasonal.pick(d("2028-03-14")))
        assertEquals(Festival.Holi, Seasonal.pick(d("2028-03-11")))
        // Fun days on their own.
        assertEquals(Festival.MayFourth, Seasonal.pick(d("2027-05-04")))
        assertEquals(Festival.TowelDay, Seasonal.pick(d("2027-05-25")))
        assertEquals(Festival.MoleDay, Seasonal.pick(d("2027-10-23")))
        assertEquals(Festival.Fibonacci, Seasonal.pick(d("2027-11-23")))
        assertEquals(Festival.EDay, Seasonal.pick(d("2027-02-07")))
        assertEquals(Festival.TauDay, Seasonal.pick(d("2027-06-28")))
        // Random only between two non-secular festivals, neither on its own day.
        for (seed in 0..20) assertEquals(Festival.NewYear, Seasonal.pick(d("2027-01-01"), kotlin.random.Random(seed)))
    }

    @Test
    fun moments() {
        assertEquals(Moment.Burst("π"), Moments.at(Festival.PiDay, 194_000)?.second)
        assertEquals(Moment.Burst("π"), Moments.at(Festival.PiDay, 196_400)?.second)
        assertEquals(null, Moments.at(Festival.PiDay, 196_600))
        assertEquals(null, Moments.at(Festival.PiDay, 193_900))
        assertEquals(Moment.Banner("Don't Panic"), Moments.at(Festival.TowelDay, 42_500)?.second)
        assertEquals(Moment.Walk("🍄"), Moments.at(Festival.Mar10, 190_000)?.second)
        assertEquals(163, Moments.at(Festival.EDay, 163_100)?.first)
        assertEquals(7, Moments.of(Festival.Fibonacci).size)
        assertEquals(null, Moments.at(Festival.Christmas, 194_000))
        assertEquals(null, Moments.at(null, 194_000))
    }

    @Test
    fun pirate() {
        assertEquals("Saltwaterrr Postcarrrds", Seasonal.pirate("Saltwater Postcards"))
        assertEquals("Rrriver", Seasonal.pirate("River").let { it.substring(0, 7) })
        assertEquals("Hey Jude", Seasonal.pirate("Hey Jude"))
        assertTrue(Seasonal.isPirateDay(d("2027-09-19")))
        assertTrue(!Seasonal.isPirateDay(d("2027-09-20")))
    }
}

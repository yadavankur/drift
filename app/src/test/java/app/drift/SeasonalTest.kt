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
        // 2027: Diwali (~29 Oct) lands in Halloween week, so both are on and one is picked.
        val both = Seasonal.active(d("2027-10-29"))
        assertTrue(both.toString(), Festival.Diwali in both && Festival.Halloween in both)
        assertTrue(Seasonal.pick(d("2027-10-29"), kotlin.random.Random(1)) in both)
        assertEquals(null, Seasonal.pick(d("2027-07-01")))
    }

    @Test
    fun aboutSevenWeeksAYear() {
        var on = 0
        var day = d("2027-01-01")
        while (day.year == 2027) { if (Seasonal.active(day).isNotEmpty()) on++; day = day.plusDays(1) }
        assertTrue("$on days", on in 38..50)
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
}

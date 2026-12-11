package app.drift

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Seasonal looks (#59): small built-in decorations that switch on around a few festivals.
 * Dates are worked out on the phone, with no network and no date tables. The moon-based
 * festivals use the average moon cycle, which lands within a day or two; fine for a window.
 *
 * Windows (decided with Ankur, 10–11 Dec 2026): Christmas, Halloween, Diwali, Holi and Eid a week;
 * Lunar New Year, Mid-Autumn and Easter three days; New Year two days; the fun days one day.
 *
 * Clashes: a festival's own day wins; then secular looks; otherwise one at random each time Drift
 * starts. Diwali and Halloween together become "Lights & Spirits".
 */
enum class Festival(val id: String, val title: String, val emoji: String, val secular: Boolean = false, val oneDay: Boolean = false) {
    Christmas("christmas", "Christmas", "🎄"),
    NewYear("newyear", "New Year", "🎆", secular = true),
    Halloween("halloween", "Halloween", "🎃"),
    Easter("easter", "Easter", "🐣"),
    Diwali("diwali", "Diwali", "🪔"),
    Holi("holi", "Holi", "🎨"),
    Eid("eid", "Eid", "🌙"),
    LunarNewYear("lunarnewyear", "Lunar New Year", "🏮"),
    MidAutumn("midautumn", "Mid-Autumn", "🥮"),
    /** Diwali and Halloween on the same days: diyas, marigolds and glowing pumpkins, no ghosts. */
    LightsSpirits("lightsspirits", "Lights & Spirits", "🪔"),
    // Fun days (11 Dec): one day each, secular.
    EDay("eday", "e Day", "🧮", secular = true, oneDay = true),
    Mar10("mar10", "MAR10 Day", "🍄", secular = true, oneDay = true),
    PiDay("piday", "Pi Day", "🥧", secular = true, oneDay = true),
    MayFourth("mayfourth", "May the Fourth", "✨", secular = true, oneDay = true),
    TowelDay("towelday", "Towel Day", "🐋", secular = true, oneDay = true),
    TauDay("tauday", "Tau Day", "⭕", secular = true, oneDay = true),
    MoleDay("moleday", "Mole Day", "⚗️", secular = true, oneDay = true),
    Fibonacci("fibonacci", "Fibonacci Day", "🌀", secular = true, oneDay = true),
}

/** A 2–3 second surprise when a song reaches a set time, on a fun day. */
sealed class Moment {
    /** A glowing symbol bursts out of the play button. */
    data class Burst(val symbol: String) : Moment()
    /** An emoji pops out and walks along the seek bar. */
    data class Walk(val emoji: String) : Moment()
    /** A few words fade in at the top. */
    data class Banner(val text: String) : Moment()
}

object Moments {
    const val LENGTH_MS = 2_500L

    /** Song times (in seconds) and what happens then, for each fun day. */
    fun of(f: Festival?): List<Pair<Int, Moment>> = when (f) {
        Festival.PiDay -> listOf(194 to Moment.Burst("π"))               // 3:14
        Festival.EDay -> listOf(163 to Moment.Burst("e"))                // 2:43, e = 2.718…
        Festival.TauDay -> listOf(388 to Moment.Burst("τ"))              // 6:28
        Festival.MoleDay -> listOf(362 to Moment.Burst("6.02"))          // 6:02
        Festival.Fibonacci -> listOf(13, 21, 34, 55, 89, 144, 233).map { it to Moment.Burst("φ") }
        Festival.TowelDay -> listOf(42 to Moment.Banner("Don't Panic"))  // the Answer
        Festival.Mar10 -> listOf(190 to Moment.Walk("🍄"))               // 3:10
        else -> emptyList()
    }

    /** The moment happening at [positionMs] (its start in seconds, and what it is), if any. */
    fun at(f: Festival?, positionMs: Long): Pair<Int, Moment>? =
        of(f).firstOrNull { (s, _) -> positionMs >= s * 1000L && positionMs < s * 1000L + LENGTH_MS }
}

object Seasonal {
    private const val SYNODIC = 29.530588853
    /** A known new moon: 6 Jan 2000, 18:14 UTC. */
    private val REF: LocalDateTime = LocalDateTime.of(2000, 1, 6, 18, 14)

    /** The festival's main day in [year] (the first, for Eid in the rare year with two). */
    fun day(f: Festival, year: Int): LocalDate = when (f) {
        Festival.LightsSpirits -> day(Festival.Diwali, year)
        Festival.EDay -> LocalDate.of(year, 2, 7)
        Festival.Mar10 -> LocalDate.of(year, 3, 10)
        Festival.PiDay -> LocalDate.of(year, 3, 14)
        Festival.MayFourth -> LocalDate.of(year, 5, 4)
        Festival.TowelDay -> LocalDate.of(year, 5, 25)
        Festival.TauDay -> LocalDate.of(year, 6, 28)
        Festival.MoleDay -> LocalDate.of(year, 10, 23)
        Festival.Fibonacci -> LocalDate.of(year, 11, 23)
        Festival.Christmas -> LocalDate.of(year, 12, 25)
        Festival.NewYear -> LocalDate.of(year, 1, 1)
        Festival.Halloween -> LocalDate.of(year, 10, 31)
        Festival.Easter -> easter(year)
        // The first new moon after the sun enters sidereal Libra (~17 Oct), as dated in India.
        Festival.Diwali -> local(moonAfter(LocalDateTime.of(year, 10, 17, 6, 30), full = false), 330)
        // The first full moon from 28 Feb (India).
        Festival.Holi -> local(moonAfter(LocalDateTime.of(year, 2, 27, 18, 30), full = true), 330)
        // The second new moon after the winter solstice: the first from 21 Jan (China).
        Festival.LunarNewYear -> local(moonAfter(LocalDateTime.of(year, 1, 20, 16, 0), full = false), 480)
        // 15th day of the lunar month holding the autumn equinox (China).
        Festival.MidAutumn -> local(moonBefore(LocalDateTime.of(year, 9, 22, 20, 0)), 480).plusDays(14)
        Festival.Eid -> eidAlFitr(year).first()
    }

    /** The days a festival's look is on around [day]. */
    private fun window(f: Festival, day: LocalDate): ClosedRange<LocalDate> = when (f) {
        Festival.Christmas -> LocalDate.of(day.year, 12, 22)..LocalDate.of(day.year, 12, 28)
        Festival.Halloween -> day.minusDays(6)..day
        Festival.NewYear -> day.minusDays(1)..day
        Festival.Easter, Festival.LunarNewYear, Festival.MidAutumn -> day.minusDays(1)..day.plusDays(1)
        Festival.Diwali, Festival.Holi, Festival.Eid -> day.minusDays(3)..day.plusDays(3)
        Festival.LightsSpirits -> day..day.minusDays(1) // never on its own: see [active]
        else -> day..day // fun days
    }

    /** Talk Like a Pirate Day (19 Sep): not a look; song titles roll their r's. */
    fun isPirateDay(date: LocalDate): Boolean = date.monthValue == 9 && date.dayOfMonth == 19

    /** "Saltwater Postcards" → "Saltwaterrr Postcarrrds". For showing only, never for data. */
    fun pirate(title: String): String = buildString(title.length + 8) {
        for (c in title) when (c) {
            'r' -> append("rrr")
            'R' -> append("Rrr")
            else -> append(c)
        }
    }

    /** Every festival whose window includes [date]. Diwali with Halloween becomes Lights & Spirits. */
    fun active(date: LocalDate): List<Festival> {
        val on = Festival.entries.filter { f ->
            f != Festival.LightsSpirits && listOf(date.year, date.year + 1).any { y ->
                // Windows can cross a year end (New Year starts on 31 Dec), so look at this year and next.
                val days = if (f == Festival.Eid) eidAlFitr(y) else listOf(day(f, y))
                days.any { date in window(f, it) }
            }
        }
        return if (Festival.Diwali in on && Festival.Halloween in on) {
            on - Festival.Diwali - Festival.Halloween + Festival.LightsSpirits
        } else on
    }

    /** Whether [date] is [f]'s own day (Lights & Spirits: Diwali's or Halloween's). */
    fun isOwnDay(f: Festival, date: LocalDate): Boolean = when (f) {
        Festival.LightsSpirits -> isOwnDay(Festival.Diwali, date) || isOwnDay(Festival.Halloween, date)
        Festival.Eid -> eidAlFitr(date.year).contains(date)
        else -> day(f, date.year) == date
    }

    /**
     * Today's look: a festival on its own day wins; then secular looks; otherwise one at random
     * (each time Drift starts).
     */
    fun pick(date: LocalDate, random: kotlin.random.Random = kotlin.random.Random): Festival? {
        val on = active(date)
        if (on.isEmpty()) return null
        val own = on.filter { isOwnDay(it, date) }
        val pool = own.ifEmpty { on }
        val secular = pool.filter { it.secular }
        return secular.ifEmpty { pool }.random(random)
    }

    // ---------- the maths ----------

    /** Easter Sunday (Gregorian), by the anonymous Gregorian algorithm. */
    fun easter(y: Int): LocalDate {
        val a = y % 19; val b = y / 100; val c = y % 100
        val d = b / 4; val e = b % 4; val f = (b + 8) / 25; val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4; val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(y, month, day)
    }

    private fun seconds(t: LocalDateTime) = t.toEpochSecond(ZoneOffset.UTC).toDouble()
    private fun at(k: Double): LocalDateTime =
        LocalDateTime.ofEpochSecond((seconds(REF) + k * SYNODIC * 86400).toLong(), 0, ZoneOffset.UTC)

    /** The first new (or full) moon after [t] (UTC). */
    private fun moonAfter(t: LocalDateTime, full: Boolean): LocalDateTime {
        val shift = if (full) 0.5 else 0.0
        var k = floor((seconds(t) - seconds(REF)) / 86400 / SYNODIC) - 1
        while (at(k + shift) <= t) k++
        return at(k + shift)
    }

    /** The last new moon at or before [t] (UTC). */
    private fun moonBefore(t: LocalDateTime): LocalDateTime =
        at(floor((seconds(t) - seconds(REF)) / 86400 / SYNODIC))

    /** The local date of a UTC moment, [offsetMin] minutes ahead of UTC. */
    private fun local(t: LocalDateTime, offsetMin: Long): LocalDate = t.plusMinutes(offsetMin).toLocalDate()

    /** 1 Shawwal in [year] by the tabular Islamic calendar (moon sighting can differ by a day). */
    fun eidAlFitr(year: Int): List<LocalDate> {
        // The Hijri year moves about 11 days a Gregorian year; try the few that could fit.
        val guess = ((year - 622) * 33.0 / 32.0).toInt()
        return (guess - 2..guess + 3).map { h -> fromJulianDay(islamicJd(h, 10, 1)) }.filter { it.year == year }.sorted()
            .ifEmpty { listOf(LocalDate.of(year, 1, 1)) }
    }

    private fun islamicJd(y: Int, m: Int, d: Int): Double =
        d + ceil(29.5 * (m - 1)) + (y - 1) * 354 + floor((3 + 11.0 * y) / 30) + 1948439.5 - 1

    private fun fromJulianDay(jd: Double): LocalDate {
        // Julian day 2440587.5 is 1 Jan 1970.
        return LocalDate.ofEpochDay(floor(jd - 2440587.5 + 0.5).toLong())
    }
}

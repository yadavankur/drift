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
 * Windows (decided with Ankur, 10 Dec 2026): Christmas, Halloween, Diwali, Holi and Eid a week;
 * Lunar New Year, Mid-Autumn and Easter three days; New Year two days. When two overlap, one is
 * picked at random each time Drift starts.
 */
enum class Festival(val id: String, val title: String, val emoji: String) {
    Christmas("christmas", "Christmas", "🎄"),
    NewYear("newyear", "New Year", "🎆"),
    Halloween("halloween", "Halloween", "🎃"),
    Easter("easter", "Easter", "🐣"),
    Diwali("diwali", "Diwali", "🪔"),
    Holi("holi", "Holi", "🎨"),
    Eid("eid", "Eid", "🌙"),
    LunarNewYear("lunarnewyear", "Lunar New Year", "🏮"),
    MidAutumn("midautumn", "Mid-Autumn", "🥮"),
}

object Seasonal {
    private const val SYNODIC = 29.530588853
    /** A known new moon: 6 Jan 2000, 18:14 UTC. */
    private val REF: LocalDateTime = LocalDateTime.of(2000, 1, 6, 18, 14)

    /** The festival's main day in [year] (the first, for Eid in the rare year with two). */
    fun day(f: Festival, year: Int): LocalDate = when (f) {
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
    }

    /** Every festival whose window includes [date]. */
    fun active(date: LocalDate): List<Festival> = Festival.entries.filter { f ->
        // Windows can cross a year end (New Year starts on 31 Dec), so look at this year and next.
        listOf(date.year, date.year + 1).any { y ->
            val days = if (f == Festival.Eid) eidAlFitr(y) else listOf(day(f, y))
            days.any { date in window(f, it) }
        }
    }

    /** One of today's festivals, picked at random when there's more than one. */
    fun pick(date: LocalDate, random: kotlin.random.Random = kotlin.random.Random): Festival? =
        active(date).takeIf { it.isNotEmpty() }?.random(random)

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

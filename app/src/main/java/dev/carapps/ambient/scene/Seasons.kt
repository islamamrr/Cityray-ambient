package dev.carapps.ambient.scene

import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField

/** A day or season the worlds dress up for, and what the road signs say. */
enum class Festival(val label: String, val sign: String) {
    NEW_YEAR("New Year", "HAPPY NEW YEAR"),
    CHRISTMAS("Christmas (7 January)", "MERRY CHRISTMAS"),
    RAMADAN("Ramadan", "RAMADAN KAREEM"),
    EID_FITR("Eid al-Fitr", "EID MUBARAK"),
    EID_ADHA("Eid al-Adha", "EID MUBARAK"),
    MOULID("Moulid el-Nabi", "MOULID MUBARAK"),
    SHAM("Sham El-Nessim", "SHAM EL NESSIM"),
    MOTHERS_DAY("Mother's Day", "LOVE YOU MUM"),
    OCTOBER("6 October", "6 OCTOBER"),
    PERSONAL("Your special day", "HAPPY DAY"),
}

/**
 * Works out which festival a date is. Islamic dates use the Umm al-Qura calendar that ships
 * with Java and Android; Egypt sometimes starts a month a day either side of it, so
 * [hijriShift] (-1, 0 or 1 days) can correct it.
 */
object Seasons {
    var hijriShift = 0

    fun on(year: Int, month: Int, day: Int): Festival? {
        val date = LocalDate.of(year, month, day)
        hijri(date)?.let { (hm, hd) ->
            when {
                hm == 9 -> return Festival.RAMADAN
                hm == 10 && hd <= 3 -> return Festival.EID_FITR
                hm == 12 && hd in 9..13 -> return Festival.EID_ADHA
                hm == 3 && hd in 10..12 -> return Festival.MOULID
            }
        }
        val sham = orthodoxEaster(year).plusDays(1)
        return when {
            date == sham -> Festival.SHAM
            month == 12 && day == 31 || month == 1 && day == 1 -> Festival.NEW_YEAR
            month == 1 && day in 2..7 -> Festival.CHRISTMAS
            month == 3 && day == 21 -> Festival.MOTHERS_DAY
            month == 10 && day == 6 -> Festival.OCTOBER
            else -> null
        }
    }

    /** Hijri month and day, or null if the calendar has no data for the date. */
    fun hijri(date: LocalDate): Pair<Int, Int>? = runCatching {
        val h = HijrahDate.from(date.minusDays(hijriShift.toLong()))
        h.get(ChronoField.MONTH_OF_YEAR) to h.get(ChronoField.DAY_OF_MONTH)
    }.getOrNull()

    /** Easter in the Coptic and Orthodox calendar (Meeus' Julian method, moved to our calendar). */
    fun orthodoxEaster(year: Int): LocalDate {
        val a = year % 4
        val b = year % 7
        val c = year % 19
        val d = (19 * c + 15) % 30
        val e = (2 * a + 4 * b - d + 34) % 7
        val m = (d + e + 114) / 31
        val day = (d + e + 114) % 31 + 1
        return LocalDate.of(year, m, day).plusDays(13)
    }

    /** The next days worth looking forward to: name and days from [from], nearest first. */
    fun upcoming(from: LocalDate, days: Int = 370): List<Pair<Festival, Long>> {
        val out = ArrayList<Pair<Festival, Long>>()
        var last: Festival? = null
        for (i in 0L..days) {
            val d = from.plusDays(i)
            val f = on(d.year, d.monthValue, d.dayOfMonth)
            if (f != null && f != last) out += f to i
            last = f
        }
        return out
    }
}

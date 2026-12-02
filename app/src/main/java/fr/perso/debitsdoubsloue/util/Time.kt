package fr.perso.debitsdoubsloue.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object Time {
    val PARIS: ZoneId = ZoneId.of("Europe/Paris")
    private val fr = Locale.FRANCE
    val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", fr)
    val dayShortFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM", fr)
    val hourFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", fr)
    val dateTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", fr)
    val monthFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", fr)
    val longDayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM", fr)

    fun paris(epochSec: Long): ZonedDateTime = Instant.ofEpochSecond(epochSec).atZone(PARIS)

    fun dateTime(epochSec: Long): String = paris(epochSec).format(dateTimeFmt)

    private val shortDateTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm", fr)

    /** « 02/12 10:00 » si l'année est l'année en cours, sinon date complète. */
    fun shortDateTime(epochSec: Long): String {
        val z = paris(epochSec)
        return if (z.year == LocalDate.now(PARIS).year) z.format(shortDateTimeFmt) else z.format(dateTimeFmt)
    }

    /** « il y a 12 min », « il y a 2 h 05 », « hier à 14:30 », « le 28/11 à 14:30 ». */
    fun relative(epochSec: Long, nowSec: Long = Instant.now().epochSecond): String {
        val d = nowSec - epochSec
        val z = paris(epochSec)
        val today = LocalDate.now(PARIS)
        return when {
            d < 60 -> "à l'instant"
            d < 3600 -> "il y a ${d / 60} min"
            d < 6 * 3600 -> "il y a ${d / 3600} h ${"%02d".format((d % 3600) / 60)}"
            z.toLocalDate() == today -> "aujourd'hui à ${z.format(hourFmt)}"
            z.toLocalDate() == today.minusDays(1) -> "hier à ${z.format(hourFmt)}"
            else -> "le ${z.format(dayShortFmt)} à ${z.format(hourFmt)}"
        }
    }

    fun day(d: LocalDate): String = d.format(dayFmt)
}

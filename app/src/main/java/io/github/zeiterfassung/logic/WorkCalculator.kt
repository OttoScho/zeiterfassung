package io.github.zeiterfassung.logic

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.WeekFields

/** Die Regeln für Pause und Soll-Arbeitszeit – hier zentral anpassbar. */
object WorkRules {
    /** Ab mehr als 6 Stunden Arbeit wird eine Pause abgezogen. */
    const val PAUSE_AB_MINUTEN = 6 * 60L

    /** Länge der Pause in Minuten. */
    const val PAUSE_MINUTEN = 30L

    /** Soll-Arbeitszeit pro Arbeitstag: 7 Stunden 42 Minuten. Mehr = Überstunden, weniger = Minusstunden. */
    const val SOLL_MINUTEN = 7 * 60L + 42
}

/** Ein Check-in/Check-out-Paar. end == null bedeutet: noch eingecheckt. */
data class Session(val id: Long, val start: Long, val end: Long?)

/** Zusammenfassung eines Arbeitstages. Alle Werte in Minuten. */
data class DaySummary(
    val date: LocalDate,
    val sessions: List<Session>,
    val bruttoMinuten: Long,
    val pauseMinuten: Long,
    val nettoMinuten: Long,
    /** Arbeitszeit minus Soll: positiv = Überstunden, negativ = Minusstunden. */
    val saldoMinuten: Long,
)

/** Summe über mehrere Tage (Woche, Monat, Jahr). */
data class PeriodSummary(
    val tage: Int,
    val pauseMinuten: Long,
    val nettoMinuten: Long,
    val saldoMinuten: Long,
)

object WorkCalculator {

    /** Minuten zwischen zwei Zeitpunkten (auf ganze Minuten, wie auf der Uhr angezeigt). */
    fun minutesBetween(start: Long, end: Long): Long = end / 60_000 - start / 60_000

    /**
     * Fasst alle abgeschlossenen Einträge pro Tag zusammen (Tag = Datum des Check-ins).
     * Ergebnis: neuester Tag zuerst. Nur Tage mit Einträgen zählen als Arbeitstage.
     */
    fun summarizeDays(sessions: List<Session>, zone: ZoneId = ZoneId.systemDefault()): List<DaySummary> =
        sessions
            .filter { it.end != null && it.end > it.start }
            .groupBy { Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate() }
            .map { (date, list) -> summarizeDay(date, list.sortedBy { it.start }) }
            .sortedByDescending { it.date }

    fun summarizeDay(date: LocalDate, sessions: List<Session>): DaySummary {
        val brutto = sessions.sumOf { minutesBetween(it.start, it.end ?: it.start) }
        val pause = if (brutto > WorkRules.PAUSE_AB_MINUTEN) WorkRules.PAUSE_MINUTEN else 0L
        val netto = brutto - pause
        return DaySummary(date, sessions, brutto, pause, netto, netto - WorkRules.SOLL_MINUTEN)
    }

    fun summarize(days: List<DaySummary>) = PeriodSummary(
        tage = days.size,
        pauseMinuten = days.sumOf { it.pauseMinuten },
        nettoMinuten = days.sumOf { it.nettoMinuten },
        saldoMinuten = days.sumOf { it.saldoMinuten },
    )

    /** Kalenderwoche nach ISO (wie in Österreich/Deutschland üblich, Woche beginnt Montag). */
    fun kalenderwoche(date: LocalDate): Int = date.get(WeekFields.ISO.weekOfWeekBasedYear())

    /** Das Jahr, zu dem die Kalenderwoche gehört (z. B. 31.12.2026 → KW 53 von 2026). */
    fun kalenderwocheJahr(date: LocalDate): Int = date.get(WeekFields.ISO.weekBasedYear())

    fun sameWeek(a: LocalDate, b: LocalDate) =
        kalenderwoche(a) == kalenderwoche(b) && kalenderwocheJahr(a) == kalenderwocheJahr(b)

    /** Alle Monate, in denen gearbeitet wurde – neuester zuerst. */
    fun months(days: List<DaySummary>): List<YearMonth> =
        days.map { YearMonth.from(it.date) }.distinct().sortedDescending()

    /** 462 -> "7:42", -42 -> "-0:42" */
    fun formatMinutes(minutes: Long): String {
        val sign = if (minutes < 0) "-" else ""
        val m = kotlin.math.abs(minutes)
        return "%s%d:%02d".format(sign, m / 60, m % 60)
    }

    /** Saldo mit Vorzeichen: "+1:18", "-0:42", "0:00" */
    fun formatSaldo(minutes: Long): String =
        if (minutes > 0) "+" + formatMinutes(minutes) else formatMinutes(minutes)

    fun toLocalTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalTime =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()

    fun toLocalDate(millis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}

package io.github.zeiterfassung.pdf

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import io.github.zeiterfassung.logic.DaySummary
import io.github.zeiterfassung.logic.Session
import io.github.zeiterfassung.logic.WorkCalculator
import io.github.zeiterfassung.logic.WorkCalculator.formatMinutes
import io.github.zeiterfassung.logic.WorkCalculator.formatSaldo
import io.github.zeiterfassung.logic.WorkRules
import java.io.OutputStream
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Erstellt einen Arbeitszeitnachweis als PDF (A4):
 * Jahr -> Monat -> je Tag: Datum | Arbeitsanfang–Arbeitsende | Pause | Arbeitszeit | Über-/Minusstunden
 * mit Summen je Kalenderwoche, Monat und Jahr.
 *
 * @param month null = alle Daten, sonst nur dieser Monat
 */
object PdfExporter {

    private const val PAGE_W = 595 // A4 in Punkt
    private const val PAGE_H = 842
    private const val MARGIN = 40f
    private const val LINE = 16f

    // Spalten (x-Positionen). Zahlen-Spalten sind rechtsbündig.
    private const val COL_DATUM = MARGIN
    private const val COL_ZEIT = 150f
    private const val COL_PAUSE_R = 360f
    private const val COL_NETTO_R = 450f
    private const val COL_SALDO_R = PAGE_W - MARGIN

    private val GERMAN = Locale.GERMAN
    private val dayFmt = DateTimeFormatter.ofPattern("EE dd.MM.yyyy", GERMAN)
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", GERMAN)

    fun monthLabel(m: YearMonth): String =
        "${m.month.getDisplayName(TextStyle.FULL_STANDALONE, GERMAN)} ${m.year}"

    fun write(sessions: List<Session>, out: OutputStream, month: YearMonth? = null) {
        val days = WorkCalculator.summarizeDays(sessions)
            .filter { month == null || YearMonth.from(it.date) == month }
            .sortedBy { it.date }
        val doc = PdfDocument()
        val w = Writer(doc)

        // Titel
        w.text("Arbeitszeitnachweis", MARGIN, w.title)
        w.y += 22f
        w.text("Zeitraum: " + (month?.let { monthLabel(it) } ?: "alle gespeicherten Daten"), MARGIN, w.normal)
        w.y += 14f
        w.text("Erstellt am ${LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))}", MARGIN, w.small)
        w.y += 13f
        w.text(
            "Regeln: ${WorkRules.PAUSE_MINUTEN} Min. Pause bei mehr als ${formatMinutes(WorkRules.PAUSE_AB_MINUTEN)} h · " +
                "Soll ${formatMinutes(WorkRules.SOLL_MINUTEN)} h pro Arbeitstag · Saldo: + Überstunden / − Minusstunden",
            MARGIN, w.small,
        )
        w.y += 24f

        if (days.isEmpty()) {
            w.text("Keine abgeschlossenen Einträge vorhanden.", MARGIN, w.normal)
        }

        for ((year, yearDays) in days.groupBy { it.date.year }) {
            if (month == null) {
                w.ensureSpace(LINE * 5)
                w.text("Jahr $year", MARGIN, w.heading)
                w.y += 22f
            }

            for ((_, monthDays) in yearDays.groupBy { it.date.monthValue }) {
                w.ensureSpace(LINE * 4)
                val ym = YearMonth.from(monthDays.first().date)
                w.text(monthLabel(ym), MARGIN, w.subheading)
                w.y += 16f
                w.tableHeader()

                // Tage ausgeben, nach jeder Kalenderwoche eine Wochensumme
                var weekDays = mutableListOf<DaySummary>()
                monthDays.forEachIndexed { i, day ->
                    w.dayRow(day)
                    weekDays += day
                    val next = monthDays.getOrNull(i + 1)
                    if (next == null || !WorkCalculator.sameWeek(day.date, next.date)) {
                        w.weekRow("KW ${WorkCalculator.kalenderwoche(day.date)}", weekDays)
                        weekDays = mutableListOf()
                    }
                }
                w.sumRow("Summe ${monthLabel(ym)}", monthDays)
                w.y += 12f
            }
            if (month == null) {
                w.sumRow("Summe Jahr $year", yearDays, big = true)
                w.y += 24f
            }
        }

        w.finish()
        doc.writeTo(out)
        doc.close()
    }

    /** Kümmert sich um Seiten, Seitenumbruch und Zeichnen. */
    private class Writer(val doc: PdfDocument) {
        val title = paint(18f, bold = true)
        val heading = paint(14f, bold = true)
        val subheading = paint(11.5f, bold = true, color = Color.rgb(27, 94, 32))
        val normal = paint(10f)
        val bold = paint(10f, bold = true)
        val small = paint(8.5f, color = Color.DKGRAY)
        val week = paint(9f, bold = true, color = Color.rgb(70, 70, 70))
        val minus = Color.rgb(198, 40, 40)
        val line = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.7f }
        val weekBg = Paint().apply { color = Color.rgb(240, 244, 240) }

        private var pageNumber = 0
        private var page: PdfDocument.Page = newPage()
        var y = MARGIN + 10f
        private var inTable = false

        private fun paint(size: Float, bold: Boolean = false, color: Int = Color.BLACK) = Paint().apply {
            isAntiAlias = true
            textSize = size
            this.color = color
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

        private fun newPage(): PdfDocument.Page {
            pageNumber++
            val info = PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create()
            return doc.startPage(info)
        }

        private fun footerAndClose() {
            val p = Paint(small).apply { textAlign = Paint.Align.RIGHT }
            page.canvas.drawText("Seite $pageNumber", PAGE_W - MARGIN, PAGE_H - 20f, p)
            doc.finishPage(page)
        }

        fun ensureSpace(height: Float) {
            if (y + height > PAGE_H - MARGIN - 10f) {
                footerAndClose()
                page = newPage()
                y = MARGIN + 10f
                if (inTable) tableHeader()
            }
        }

        fun text(s: String, x: Float, p: Paint) {
            page.canvas.drawText(s, x, y, p)
        }

        private fun right(s: String, x: Float, p: Paint) {
            val rp = Paint(p).apply { textAlign = Paint.Align.RIGHT }
            page.canvas.drawText(s, x, y, rp)
        }

        /** Saldo rechtsbündig, Minusstunden in Rot. */
        private fun saldo(minutes: Long, p: Paint) {
            val sp = Paint(p).apply { if (minutes < 0) color = minus }
            right(formatSaldo(minutes), COL_SALDO_R, sp)
        }

        fun tableHeader() {
            inTable = true
            ensureSpace(LINE * 2)
            text("Datum", COL_DATUM, bold)
            text("Arbeitsanfang – Arbeitsende", COL_ZEIT, bold)
            right("Pause", COL_PAUSE_R, bold)
            right("Arbeitszeit", COL_NETTO_R, bold)
            right("Über-/Minusstd.", COL_SALDO_R, bold)
            y += 5f
            page.canvas.drawLine(MARGIN, y, PAGE_W - MARGIN, y, line)
            y += LINE - 3f
        }

        fun dayRow(day: DaySummary) {
            val ranges = day.sessions.map { s ->
                val von = WorkCalculator.toLocalTime(s.start).format(timeFmt)
                val bis = WorkCalculator.toLocalTime(s.end ?: s.start).format(timeFmt)
                "$von – $bis"
            }
            ensureSpace(LINE * ranges.size)
            text(day.date.format(dayFmt), COL_DATUM, normal)
            right(if (day.pauseMinuten > 0) formatMinutes(day.pauseMinuten) else "–", COL_PAUSE_R, normal)
            right(formatMinutes(day.nettoMinuten), COL_NETTO_R, normal)
            saldo(day.saldoMinuten, normal)
            ranges.forEachIndexed { i, r ->
                if (i > 0) y += LINE
                text(r, COL_ZEIT, normal)
            }
            y += LINE
        }

        fun weekRow(label: String, days: List<DaySummary>) {
            ensureSpace(LINE + 4f)
            val s = WorkCalculator.summarize(days)
            page.canvas.drawRect(MARGIN, y - 11f, PAGE_W - MARGIN, y + 4f, weekBg)
            text("$label  (${s.tage} ${if (s.tage == 1) "Tag" else "Tage"})", COL_ZEIT, week)
            right(formatMinutes(s.pauseMinuten), COL_PAUSE_R, week)
            right(formatMinutes(s.nettoMinuten), COL_NETTO_R, week)
            saldo(s.saldoMinuten, week)
            y += LINE + 4f
        }

        fun sumRow(label: String, days: List<DaySummary>, big: Boolean = false) {
            inTable = false
            ensureSpace(LINE * 2)
            page.canvas.drawLine(MARGIN, y - LINE + 4f, PAGE_W - MARGIN, y - LINE + 4f, line)
            val p = if (big) Paint(bold).apply { textSize = 11f } else bold
            val s = WorkCalculator.summarize(days)
            text("$label (${s.tage} Tage)", COL_DATUM, p)
            right(formatMinutes(s.pauseMinuten), COL_PAUSE_R, p)
            right(formatMinutes(s.nettoMinuten), COL_NETTO_R, p)
            saldo(s.saldoMinuten, p)
            y += LINE
        }

        fun finish() = footerAndClose()
    }
}

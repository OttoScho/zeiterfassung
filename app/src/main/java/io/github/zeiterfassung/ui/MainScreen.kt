package io.github.zeiterfassung.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.zeiterfassung.data.WorkEntry
import io.github.zeiterfassung.logic.DaySummary
import io.github.zeiterfassung.logic.PeriodSummary
import io.github.zeiterfassung.logic.Session
import io.github.zeiterfassung.logic.WorkCalculator
import io.github.zeiterfassung.logic.WorkCalculator.formatMinutes
import io.github.zeiterfassung.logic.WorkCalculator.formatSaldo
import io.github.zeiterfassung.pdf.PdfExporter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val GREEN = Color(0xFF2E7D32)
private val RED = Color(0xFFC62828)
private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
private val dayFmt = DateTimeFormatter.ofPattern("EEEE, dd.MM.yyyy", Locale.GERMAN)

private fun hhmm(millis: Long) = WorkCalculator.toLocalTime(millis).format(timeFmt)

private fun pdfName(month: YearMonth?) =
    if (month == null) "Arbeitszeiten_alle_${LocalDate.now()}.pdf" else "Arbeitszeiten_$month.pdf"

private enum class ExportAction { SAVE, SHARE }

/** Einträge der Verlaufsliste: Monats-Überschrift, KW-Überschrift oder Tag. */
private sealed interface HistoryItem {
    val key: String

    data class MonthHeader(val month: YearMonth, val sum: PeriodSummary) : HistoryItem {
        override val key get() = "m-$month"
    }

    data class WeekHeader(val month: YearMonth, val kw: Int, val sum: PeriodSummary) : HistoryItem {
        override val key get() = "w-$month-$kw"
    }

    data class Day(val day: DaySummary) : HistoryItem {
        override val key get() = "d-${day.date}"
    }
}

/** Baut die Verlaufsliste: Monat → Kalenderwoche → Tage (neueste zuerst). */
private fun buildHistory(days: List<DaySummary>): List<HistoryItem> = buildList {
    for ((month, monthDays) in days.groupBy { YearMonth.from(it.date) }) {
        add(HistoryItem.MonthHeader(month, WorkCalculator.summarize(monthDays)))
        val weeks = monthDays.groupBy {
            WorkCalculator.kalenderwocheJahr(it.date) * 100 + WorkCalculator.kalenderwoche(it.date)
        }
        for ((_, weekDays) in weeks) {
            val kw = WorkCalculator.kalenderwoche(weekDays.first().date)
            add(HistoryItem.WeekHeader(month, kw, WorkCalculator.summarize(weekDays)))
            weekDays.forEach { add(HistoryItem.Day(it)) }
        }
    }
}

@Composable
fun ZeiterfassungTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun MainScreen(vm: WorkViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val open = entries.firstOrNull { it.endMillis == null }
    val days = remember(entries) { WorkCalculator.summarizeDays(entries.map { it.toSession() }) }
    val history = remember(days) { buildHistory(days) }
    val byId = remember(entries) { entries.associateBy { it.id } }
    var dialogEntry by remember { mutableStateOf<WorkEntry?>(null) }
    var exportAction by remember { mutableStateOf<ExportAction?>(null) }
    var exportMonth by rememberSaveable { mutableStateOf<YearMonth?>(null) }

    // Laufende Uhr, solange man eingecheckt ist
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(open?.id) {
        while (open != null) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }

    // "PDF speichern": Android fragt, wo die Datei gespeichert werden soll
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri: Uri? ->
        if (uri != null) {
            val month = exportMonth
            scope.launch {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { vm.exportPdf(it, month) }
                        ?: error("Datei konnte nicht geöffnet werden")
                }.isSuccess
                Toast.makeText(
                    context,
                    if (ok) "PDF gespeichert" else "Fehler beim Speichern",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    // "PDF teilen": z. B. per E-Mail, WhatsApp, Google Drive …
    fun sharePdf(month: YearMonth?) {
        scope.launch {
            runCatching {
                val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                val file = File(dir, pdfName(month))
                file.outputStream().use { vm.exportPdf(it, month) }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "PDF teilen"))
            }.onFailure {
                Toast.makeText(context, "Fehler beim Erstellen der PDF", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "Zeiterfassung",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            item { StatusCard(open, now) }
            item {
                Button(
                    onClick = { if (open == null) vm.checkIn() else vm.checkOut() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (open == null) GREEN else RED,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        if (open == null) "Einchecken" else "Auschecken",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            item { OverviewCard(days) }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { exportAction = ExportAction.SAVE },
                        modifier = Modifier.weight(1f),
                    ) { Text("PDF speichern") }
                    OutlinedButton(
                        onClick = { exportAction = ExportAction.SHARE },
                        modifier = Modifier.weight(1f),
                    ) { Text("PDF teilen") }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Verlauf",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        val today = LocalDate.now()
                        val zone = ZoneId.systemDefault()
                        dialogEntry = WorkEntry(
                            startMillis = today.atTime(8, 0).atZone(zone).toInstant().toEpochMilli(),
                            endMillis = today.atTime(16, 0).atZone(zone).toInstant().toEpochMilli(),
                        )
                    }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Nachtragen")
                    }
                }
            }
            if (days.isEmpty()) {
                item {
                    Text(
                        "Noch keine abgeschlossenen Einträge. Tippe auf „Einchecken“.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(history, key = { it.key }) { item ->
                when (item) {
                    is HistoryItem.MonthHeader -> MonthHeaderRow(item)
                    is HistoryItem.WeekHeader -> WeekHeaderRow(item)
                    is HistoryItem.Day -> DayCard(item.day, onSessionClick = { s ->
                        byId[s.id]?.let { dialogEntry = it }
                    })
                }
            }
        }
    }

    exportAction?.let { action ->
        ExportDialog(
            months = WorkCalculator.months(days),
            onDismiss = { exportAction = null },
            onPick = { month ->
                exportAction = null
                exportMonth = month
                when (action) {
                    ExportAction.SAVE -> saveLauncher.launch(pdfName(month))
                    ExportAction.SHARE -> sharePdf(month)
                }
            },
        )
    }

    dialogEntry?.let { entry ->
        EntryDialog(
            entry = entry,
            onDismiss = { dialogEntry = null },
            onSave = { vm.save(it); dialogEntry = null },
            onDelete = { vm.delete(it); dialogEntry = null },
        )
    }
}

/** Saldo farbig: Überstunden grün, Minusstunden rot. */
@Composable
private fun SaldoText(minutes: Long, bold: Boolean = false) {
    Text(
        formatSaldo(minutes) + " h",
        color = when {
            minutes < 0 -> RED
            minutes > 0 -> GREEN
            else -> MaterialTheme.colorScheme.onSurface
        },
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    )
}

@Composable
private fun StatusCard(open: WorkEntry?, now: Long) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            if (open == null) {
                Text("Nicht eingecheckt", style = MaterialTheme.typography.titleMedium)
                Text(
                    LocalDate.now().format(dayFmt),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "Eingecheckt seit ${hhmm(open.startMillis)} Uhr",
                    style = MaterialTheme.typography.titleMedium,
                )
                val secs = ((now - open.startMillis) / 1000).coerceAtLeast(0)
                Text(
                    "%d:%02d:%02d".format(secs / 3600, secs % 3600 / 60, secs % 60),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    color = GREEN,
                )
            }
        }
    }
}

/** Übersicht: Heute, aktuelle Kalenderwoche, aktueller Monat. */
@Composable
private fun OverviewCard(days: List<DaySummary>) {
    val today = LocalDate.now()
    val heute = WorkCalculator.summarize(days.filter { it.date == today })
    val woche = WorkCalculator.summarize(days.filter { WorkCalculator.sameWeek(it.date, today) })
    val monat = WorkCalculator.summarize(days.filter { YearMonth.from(it.date) == YearMonth.from(today) })

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text("", modifier = Modifier.weight(1.4f))
                Text("Arbeitszeit", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text("Saldo", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            }
            OverviewRow("Heute", heute)
            OverviewRow("KW ${WorkCalculator.kalenderwoche(today)}", woche)
            OverviewRow(PdfExporter.monthLabel(YearMonth.from(today)), monat)
        }
    }
}

@Composable
private fun OverviewRow(label: String, sum: PeriodSummary) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1.4f))
        Text("${formatMinutes(sum.nettoMinuten)} h", modifier = Modifier.weight(1f))
        Row(Modifier.weight(1f)) {
            if (sum.tage == 0) Text("–") else SaldoText(sum.saldoMinuten)
        }
    }
}

@Composable
private fun MonthHeaderRow(item: HistoryItem.MonthHeader) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(
            PdfExporter.monthLabel(item.month),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${item.sum.tage} Tage · Arbeitszeit ${formatMinutes(item.sum.nettoMinuten)} h · Saldo")
            SaldoText(item.sum.saldoMinuten, bold = true)
        }
    }
}

@Composable
private fun WeekHeaderRow(item: HistoryItem.WeekHeader) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("KW ${item.kw}", fontWeight = FontWeight.Bold)
            Text("· ${formatMinutes(item.sum.nettoMinuten)} h · Saldo", modifier = Modifier.weight(1f, fill = false))
            SaldoText(item.sum.saldoMinuten)
        }
    }
}

@Composable
private fun DayCard(day: DaySummary, onSessionClick: (Session) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(day.date.format(dayFmt), fontWeight = FontWeight.Bold)
            day.sessions.forEach { s ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSessionClick(s) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${hhmm(s.start)} – ${hhmm(s.end ?: s.start)}", modifier = Modifier.weight(1f))
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "Bearbeiten",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Pause ${formatMinutes(day.pauseMinuten)} · Arbeitszeit ${formatMinutes(day.nettoMinuten)} ·",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    formatSaldo(day.saldoMinuten),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = if (day.saldoMinuten < 0) RED else GREEN,
                )
            }
        }
    }
}

/** Auswahl: alle Daten oder ein bestimmter Monat. */
@Composable
private fun ExportDialog(
    months: List<YearMonth>,
    onPick: (YearMonth?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Was soll exportiert werden?") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item { ExportOption("Alle Daten") { onPick(null) } }
                items(months, key = { it.toString() }) { m ->
                    ExportOption(PdfExporter.monthLabel(m)) { onPick(m) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Abbrechen") }
        },
    )
}

@Composable
private fun ExportOption(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
    )
}

/** Dialog zum Bearbeiten, Löschen oder Nachtragen eines Eintrags (id == 0 → neu). */
@Composable
private fun EntryDialog(
    entry: WorkEntry,
    onDismiss: () -> Unit,
    onSave: (WorkEntry) -> Unit,
    onDelete: (WorkEntry) -> Unit,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    var date by remember(entry) { mutableStateOf(WorkCalculator.toLocalDate(entry.startMillis)) }
    var start by remember(entry) {
        mutableStateOf(WorkCalculator.toLocalTime(entry.startMillis).withSecond(0).withNano(0))
    }
    var end by remember(entry) {
        mutableStateOf(WorkCalculator.toLocalTime(entry.endMillis ?: entry.startMillis).withSecond(0).withNano(0))
    }
    var confirmDelete by remember(entry) { mutableStateOf(false) }
    val overnight = !end.isAfter(start)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entry.id == 0L) "Arbeitszeit nachtragen" else "Eintrag bearbeiten") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { pickDate(context, date) { date = it } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(date.format(dayFmt)) }
                OutlinedButton(
                    onClick = { pickTime(context, start) { start = it } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Arbeitsanfang: ${start.format(timeFmt)}") }
                OutlinedButton(
                    onClick = { pickTime(context, end) { end = it } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Arbeitsende: ${end.format(timeFmt)}") }
                if (overnight) {
                    Text(
                        "Hinweis: Das Ende liegt am nächsten Tag.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (entry.id != 0L) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Eintrag löschen", color = RED)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val startMillis = date.atTime(start).atZone(zone).toInstant().toEpochMilli()
                val endDate = if (overnight) date.plusDays(1) else date
                val endMillis = endDate.atTime(end).atZone(zone).toInstant().toEpochMilli()
                onSave(entry.copy(startMillis = startMillis, endMillis = endMillis))
            }) { Text("Speichern") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Abbrechen") }
        },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Eintrag löschen?") },
            text = { Text("Dieser Eintrag wird endgültig gelöscht.") },
            confirmButton = {
                TextButton(onClick = { onDelete(entry) }) { Text("Löschen", color = RED) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") }
            },
        )
    }
}

private fun pickTime(context: Context, initial: LocalTime, onPicked: (LocalTime) -> Unit) {
    TimePickerDialog(
        context,
        { _, hour, minute -> onPicked(LocalTime.of(hour, minute)) },
        initial.hour,
        initial.minute,
        true,
    ).show()
}

private fun pickDate(context: Context, initial: LocalDate, onPicked: (LocalDate) -> Unit) {
    DatePickerDialog(
        context,
        { _, year, month, day -> onPicked(LocalDate.of(year, month + 1, day)) },
        initial.year,
        initial.monthValue - 1,
        initial.dayOfMonth,
    ).show()
}

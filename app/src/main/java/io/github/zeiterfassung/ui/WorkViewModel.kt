package io.github.zeiterfassung.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.zeiterfassung.data.AppDatabase
import io.github.zeiterfassung.data.WorkEntry
import io.github.zeiterfassung.pdf.PdfExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.time.YearMonth

class WorkViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = AppDatabase.get(app).workEntryDao()

    /** Alle Einträge, neueste zuerst. Die Oberfläche aktualisiert sich automatisch. */
    val entries: StateFlow<List<WorkEntry>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun checkIn() = viewModelScope.launch {
        if (dao.getOpen() == null) {
            dao.insert(WorkEntry(startMillis = System.currentTimeMillis()))
        }
    }

    fun checkOut() = viewModelScope.launch {
        dao.getOpen()?.let { dao.update(it.copy(endMillis = System.currentTimeMillis())) }
    }

    /** Neuer Eintrag (id == 0) wird angelegt, sonst wird der bestehende geändert. */
    fun save(entry: WorkEntry) = viewModelScope.launch {
        if (entry.id == 0L) dao.insert(entry) else dao.update(entry)
    }

    fun delete(entry: WorkEntry) = viewModelScope.launch { dao.delete(entry) }

    /** month == null → alle Daten exportieren */
    suspend fun exportPdf(out: OutputStream, month: YearMonth?) = withContext(Dispatchers.IO) {
        val sessions = dao.getAll().map { it.toSession() }
        PdfExporter.write(sessions, out, month)
    }
}

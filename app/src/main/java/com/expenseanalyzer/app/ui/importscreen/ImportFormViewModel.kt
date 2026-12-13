package com.expenseanalyzer.app.ui.importscreen

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expenseanalyzer.app.data.importer.CsvFileError
import com.expenseanalyzer.app.data.importer.CsvFileReader
import com.expenseanalyzer.app.data.importer.ImportPreviewBuilder
import com.expenseanalyzer.app.data.importer.ImportSource
import com.expenseanalyzer.app.domain.importer.CommitResult
import com.expenseanalyzer.app.domain.importer.FileConflict
import com.expenseanalyzer.app.domain.importer.ImportPreview
import com.expenseanalyzer.app.domain.importer.ImportRowStatus
import com.expenseanalyzer.app.domain.importer.ImportContext
import com.expenseanalyzer.app.domain.importer.StatementFormat
import com.expenseanalyzer.app.domain.importer.TransferCandidate
import com.expenseanalyzer.app.domain.importer.TransferDecision
import com.expenseanalyzer.app.domain.importer.TransferDecisionStatus
import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.Bank
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class CsvDraft(
    val id: String,
    val uri: Uri,
    val displayName: String?,
    val selectionError: CsvFileError? = null,
    val bank: Bank? = null,
    val accountId: String? = null,
    val newAccountName: String = "",
    val start: LocalDate? = null,
    val endInclusive: LocalDate? = null,
) {
    fun hasAccount(accounts: List<Account>): Boolean = if (accountId == null) {
        newAccountName.isNotBlank()
    } else {
        accounts.any { it.id == accountId && it.bank == bank }
    }
}

internal data class ImportFormState(
    val files: List<CsvDraft> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val accountListUnavailable: Boolean = false,
    val working: Boolean = false,
    val showValidation: Boolean = false,
    val preview: ImportPreview? = null,
    val saved: CommitResult.Saved? = null,
    val pendingTransfers: List<TransferCandidate>? = null,
    val includeRejected: Boolean = false,
    val message: String? = null,
)

internal class ImportFormViewModel(
    private val repository: ExpenseRepository,
    private val reader: CsvFileReader,
) : ViewModel() {
    private val previewBuilder = ImportPreviewBuilder(repository)
    private val mutableState = MutableStateFlow(ImportFormState())
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeCoverage()
                .catch { mutableState.update { it.copy(accountListUnavailable = true) } }
                .collect { coverage -> mutableState.update { it.copy(accounts = coverage.map { it.account }) } }
        }
    }

    fun addFiles(uris: List<Uri>) {
        val current = state.value
        if (current.working) return
        val chosen = uris.distinct().filter { uri -> current.files.none { it.uri == uri } }
        if (chosen.isEmpty()) return

        runWork("Не удалось получить сведения о файлах.") {
            val newFiles = withContext(Dispatchers.IO) {
                chosen.map { uri ->
                    val info = reader.describe(uri)
                    CsvDraft(UUID.randomUUID().toString(), uri, info.displayName, info.error)
                }
            }
            mutableState.update { it.copy(files = it.files + newFiles, saved = null) }
        }
    }

    fun removeFile(id: String) {
        if (state.value.working) return
        mutableState.update { it.copy(files = it.files.filterNot { file -> file.id == id }, preview = null) }
    }

    fun selectBank(id: String, bank: Bank) = editFile(id) {
        if (bank == it.bank) it else it.copy(bank = bank, accountId = null, newAccountName = "")
    }

    fun selectAccount(id: String, accountId: String?) = editFile(id) { it.copy(accountId = accountId) }

    fun setNewAccountName(id: String, name: String) = editFile(id) { it.copy(newAccountName = name) }

    fun setDate(id: String, start: Boolean, date: LocalDate) = editFile(id) {
        if (start) it.copy(start = date) else it.copy(endInclusive = date)
    }

    fun checkFiles() {
        val current = state.value
        if (current.working || current.files.isEmpty()) return

        mutableState.update { it.copy(showValidation = true, preview = null, message = null) }
        if (current.files.any { it.selectionError != null }) return
        val selections = buildSelections(current)
        if (selections.size != current.files.size) return

        runWork("Не удалось подготовить предпросмотр. Повторите проверку файлов.") {
            val preview = withContext(Dispatchers.IO) { previewBuilder.prepare(selections) }
            mutableState.update { it.copy(preview = preview, saved = null) }
        }
    }

    fun closePreview() {
        if (state.value.working) return
        mutableState.update { it.copy(preview = null, pendingTransfers = null, message = null) }
    }

    fun useMatchedFile(conflict: FileConflict) {
        val matched = conflict.matchedFile
        editFile(conflict.fileId) { draft ->
            draft.copy(
                bank = matched.account.bank,
                accountId = matched.account.id.takeIf { id -> state.value.accounts.any { it.id == id } },
                newAccountName = matched.account.label,
                start = matched.period.start,
                endInclusive = matched.period.endInclusive,
            )
        }
    }

    fun confirmEmptyFile(fileId: String) = editPreview { preview ->
        preview.copy(
            fileConflicts = preview.fileConflicts.filterNot { it.fileId == fileId },
            confirmedEmptyFileIds = preview.confirmedEmptyFileIds + fileId,
        )
    }

    fun keepExisting(fileId: String, lineNumber: Int) = editPreview { preview ->
        preview.copy(rows = preview.rows.map { row ->
            if (row.fileId == fileId && row.lineNumber == lineNumber && row.status == ImportRowStatus.CONFLICT) {
                row.copy(status = ImportRowStatus.SKIPPED_CONFLICT)
            } else {
                row
            }
        })
    }

    fun decideTransfer(candidate: TransferCandidate, status: TransferDecisionStatus?) = editPreview { preview ->
        val others = preview.transferDecisions.filterNot { it.isFor(candidate) }
        if (status == TransferDecisionStatus.CONFIRMED && others.any { it.blocks(candidate) }) {
            preview
        } else {
            preview.copy(transferDecisions = if (status == null) others else others + candidate.decision(status))
        }
    }

    fun save() {
        val preview = state.value.preview ?: return
        if (!preview.canSave()) return
        runWork("Не удалось сохранить партию. Повторите попытку.") {
            when (val result = repository.commitImport(preview)) {
                is CommitResult.Saved -> mutableState.update {
                    it.copy(files = emptyList(), preview = null, saved = result, showValidation = false)
                }
                is CommitResult.NeedsReview -> {
                    val updated = previewBuilder.refresh(result.preview)
                    mutableState.update {
                        it.copy(preview = updated, message = "Данные изменились. Проверьте обновлённый предпросмотр.")
                    }
                }
                is CommitResult.Failed -> mutableState.update { it.copy(message = result.message) }
            }
        }
    }

    fun reviewTransfers(includeRejected: Boolean = false) {
        runWork("Не удалось загрузить возможные переводы.") {
            val candidates = previewBuilder.pendingTransfers(includeRejected)
            mutableState.update { it.copy(pendingTransfers = candidates, includeRejected = includeRejected) }
        }
    }

    fun savePendingDecision(candidate: TransferCandidate, status: TransferDecisionStatus) {
        val includeRejected = state.value.includeRejected
        runWork("Не удалось сохранить решение по переводу.") {
            repository.saveTransferDecision(candidate.decision(status))
            val candidates = previewBuilder.pendingTransfers(includeRejected)
            mutableState.update { it.copy(pendingTransfers = candidates) }
        }
    }

    private fun editPreview(edit: (ImportPreview) -> ImportPreview) {
        if (state.value.working) return
        mutableState.update { state -> state.copy(preview = state.preview?.let(edit)) }
    }

    private fun runWork(errorMessage: String, block: suspend () -> Unit) {
        if (state.value.working) return
        mutableState.update { it.copy(working = true, message = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(message = errorMessage) }
            } finally {
                mutableState.update { it.copy(working = false) }
            }
        }
    }

    private fun editFile(id: String, edit: (CsvDraft) -> CsvDraft) {
        if (state.value.working) return
        mutableState.update { state ->
            state.copy(
                files = state.files.map { if (it.id == id) edit(it) else it },
                preview = null,
                message = null,
            )
        }
    }

    private fun buildSelections(state: ImportFormState): List<ImportSource> {
        val newAccounts = mutableMapOf<Pair<Bank, String>, Account>()
        return state.files.mapNotNull { file ->
            val bank = file.bank ?: return@mapNotNull null
            val start = file.start ?: return@mapNotNull null
            val end = file.endInclusive ?: return@mapNotNull null
            if (start > end || !file.hasAccount(state.accounts)) return@mapNotNull null
            val account = if (file.accountId != null) {
                state.accounts.first { it.id == file.accountId && it.bank == bank }
            } else {
                val name = file.newAccountName.trim()
                state.accounts.firstOrNull { it.bank == bank && it.label == name }
                    ?: newAccounts.getOrPut(bank to name) { Account(UUID.randomUUID().toString(), bank, name) }
            }
            val format = when (bank) {
                Bank.ALFA -> StatementFormat.ALFA_DEMO_CSV
                Bank.TBANK -> StatementFormat.TBANK_DEMO_CSV
            }
            ImportSource(file.displayName ?: "Выписка.csv", ImportContext(file.id, account, format, DateRange(start, end))) {
                reader.open(file.uri)
            }
        }
    }
}

internal fun ImportPreview.canSave() =
    files.isNotEmpty() && issues.isEmpty() && fileConflicts.isEmpty() && rows.none { it.status == ImportRowStatus.CONFLICT }

internal fun TransferDecision.isFor(candidate: TransferCandidate) =
    outgoingId == candidate.outgoing.id && incomingId == candidate.incoming.id

internal fun TransferDecision.blocks(candidate: TransferCandidate) =
    status == TransferDecisionStatus.CONFIRMED && !isFor(candidate) &&
        (outgoingId == candidate.outgoing.id || incomingId == candidate.incoming.id)

private fun TransferCandidate.decision(status: TransferDecisionStatus) =
    TransferDecision(outgoing.id, incoming.id, status)

package com.expenseanalyzer.app.ui.importscreen

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expenseanalyzer.app.data.importer.CsvFileError
import com.expenseanalyzer.app.data.importer.CsvFileReader
import com.expenseanalyzer.app.domain.importer.ImportContext
import com.expenseanalyzer.app.domain.importer.StatementFormat
import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.Bank
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import java.time.LocalDate
import java.util.UUID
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
    val readError: CsvFileError? = null,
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

internal data class ImportFileSelection(
    val uri: Uri,
    val displayName: String?,
    val context: ImportContext,
)

internal data class ImportFormState(
    val files: List<CsvDraft> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val accountListUnavailable: Boolean = false,
    val working: Boolean = false,
    val showValidation: Boolean = false,
    val readyFiles: List<ImportFileSelection> = emptyList(),
)

internal class ImportFormViewModel(
    repository: ExpenseRepository,
    private val reader: CsvFileReader,
) : ViewModel() {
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

        mutableState.update { it.copy(working = true, readyFiles = emptyList()) }
        viewModelScope.launch {
            val newFiles = withContext(Dispatchers.IO) {
                chosen.map { uri ->
                    val info = reader.describe(uri)
                    CsvDraft(UUID.randomUUID().toString(), uri, info.displayName, info.error)
                }
            }
            mutableState.update { it.copy(files = it.files + newFiles, working = false) }
        }
    }

    fun removeFile(id: String) {
        if (state.value.working) return
        mutableState.update { it.copy(files = it.files.filterNot { file -> file.id == id }, readyFiles = emptyList()) }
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

        mutableState.update { it.copy(showValidation = true, readyFiles = emptyList()) }
        if (current.files.any { it.selectionError != null }) return
        val selections = buildSelections(current)
        if (selections.size != current.files.size) return

        mutableState.update { it.copy(working = true) }
        viewModelScope.launch {
            val checked = withContext(Dispatchers.IO) {
                current.files.map { it.copy(readError = reader.checkReadable(it.uri)) }
            }
            mutableState.update {
                it.copy(
                    files = checked,
                    working = false,
                    readyFiles = if (checked.none { file -> file.readError != null }) selections else emptyList(),
                )
            }
        }
    }

    private fun editFile(id: String, edit: (CsvDraft) -> CsvDraft) {
        if (state.value.working) return
        mutableState.update { state ->
            state.copy(
                files = state.files.map { if (it.id == id) edit(it) else it },
                readyFiles = emptyList(),
            )
        }
    }

    private fun buildSelections(state: ImportFormState): List<ImportFileSelection> {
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
            ImportFileSelection(file.uri, file.displayName, ImportContext(file.id, account, format, DateRange(start, end)))
        }
    }
}

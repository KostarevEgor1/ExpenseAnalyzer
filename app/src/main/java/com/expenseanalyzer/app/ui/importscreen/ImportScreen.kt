package com.expenseanalyzer.app.ui.importscreen

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expenseanalyzer.app.R
import com.expenseanalyzer.app.data.importer.CsvFileError
import com.expenseanalyzer.app.data.importer.CsvFileReader
import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.Bank
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import com.expenseanalyzer.app.ui.ScreenContent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun ImportScreen(repository: ExpenseRepository, openSummary: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val form = viewModel<ImportFormViewModel> {
        ImportFormViewModel(repository, CsvFileReader(context.contentResolver))
    }
    val state by form.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), form::addFiles)
    val preview = state.preview
    BackHandler(enabled = preview != null || state.pendingTransfers != null) { form.closePreview() }
    if (preview != null) {
        ImportPreviewPanel(preview, state, form)
        return
    }
    if (state.pendingTransfers != null) {
        PendingTransferPanel(state, form)
        return
    }

    Box(Modifier.imePadding()) {
        ScreenContent {
            OutlinedButton(
                onClick = { picker.launch(arrayOf("*/*")) },
                enabled = !state.working,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.import_choose_files))
            }
            if (state.working) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.import_reading))
            }
            if (state.files.isEmpty() && state.saved == null && !state.working) {
                Text(stringResource(R.string.import_empty))
            }
            state.saved?.let { saved ->
                Text(stringResource(R.string.import_saved_counts, saved.insertedCount, saved.duplicateCount, saved.skippedConflictCount))
                TextButton(onClick = openSummary, enabled = !state.working) {
                    Text(stringResource(R.string.import_open_summary))
                }
            }
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.accountListUnavailable) {
                ImportError(R.string.import_accounts_unavailable)
            }
            state.files.forEach { file ->
                key(file.id) {
                    CsvFileCard(
                        file = file,
                        accounts = state.accounts,
                        enabled = !state.working,
                        showValidation = state.showValidation,
                        form = form,
                    )
                }
            }
            if (state.files.isNotEmpty()) {
                Button(
                    onClick = form::checkFiles,
                    enabled = !state.working,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.import_check_files))
                }
            }
            if (state.accounts.isNotEmpty()) {
                TextButton(onClick = { form.reviewTransfers() }, enabled = !state.working) {
                    Text(stringResource(R.string.import_review_transfers))
                }
            }
        }
    }
}

@Composable
private fun CsvFileCard(
    file: CsvDraft,
    accounts: List<Account>,
    enabled: Boolean,
    showValidation: Boolean,
    form: ImportFormViewModel,
) {
    var editingStart by remember { mutableStateOf<Boolean?>(null) }
    val bank = file.bank
    val availableAccounts = accounts.filter { it.bank == bank }
    val accountError = showValidation && !file.hasAccount(accounts)

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = file.displayName ?: stringResource(R.string.import_unknown_file),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { form.removeFile(file.id) }, enabled = enabled) {
                    Text(stringResource(R.string.import_remove_file))
                }
            }
            val error = file.selectionError
            if (error != null) {
                ImportError(
                    when (error) {
                        CsvFileError.UNSUPPORTED -> R.string.import_error_file_type
                        CsvFileError.UNREADABLE -> R.string.import_error_file_read
                    },
                )
            }

            if (file.selectionError == null) {
                Text(stringResource(R.string.import_bank), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Bank.entries.forEach { option ->
                        FilterChip(
                            selected = bank == option,
                            enabled = enabled,
                            onClick = { form.selectBank(file.id, option) },
                            label = {
                                Text(stringResource(if (option == Bank.ALFA) R.string.bank_alfa else R.string.bank_tbank))
                            },
                        )
                    }
                }
                if (showValidation && bank == null) ImportError(R.string.import_error_bank)

                if (bank != null) {
                    Text(stringResource(R.string.import_account), style = MaterialTheme.typography.labelLarge)
                    if (availableAccounts.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            availableAccounts.forEach { account ->
                                FilterChip(
                                    selected = file.accountId == account.id,
                                    enabled = enabled,
                                    onClick = { form.selectAccount(file.id, account.id) },
                                    label = { Text(account.label) },
                                )
                            }
                            FilterChip(
                                selected = file.accountId == null,
                                enabled = enabled,
                                onClick = { form.selectAccount(file.id, null) },
                                label = { Text(stringResource(R.string.import_new_account)) },
                            )
                        }
                    }
                    if (file.accountId == null) {
                        OutlinedTextField(
                            value = file.newAccountName,
                            onValueChange = { form.setNewAccountName(file.id, it) },
                            enabled = enabled,
                            label = { Text(stringResource(R.string.import_account_name)) },
                            isError = accountError,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (accountError) ImportError(R.string.import_error_account)
                }

                Text(stringResource(R.string.import_period), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateButton(file.start, R.string.import_date_start, enabled, Modifier.weight(1f)) {
                        editingStart = true
                    }
                    DateButton(file.endInclusive, R.string.import_date_end, enabled, Modifier.weight(1f)) {
                        editingStart = false
                    }
                }
                if (showValidation) {
                    val start = file.start
                    val end = file.endInclusive
                    when {
                        start == null || end == null -> ImportError(R.string.import_error_period_required)
                        start > end -> ImportError(R.string.import_error_period_order)
                    }
                }
            }
        }
    }

    editingStart?.let { start ->
        ImportDateDialog(
            label = if (start) R.string.import_date_start else R.string.import_date_end,
            selected = if (start) file.start else file.endInclusive,
            otherBound = if (start) file.endInclusive else file.start,
            dismiss = { editingStart = null },
            confirm = { form.setDate(file.id, start, it) },
        )
    }
}

@Composable
private fun DateButton(
    date: LocalDate?,
    @StringRes label: Int,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(label))
            if (date != null) Text(date.format(DisplayDate))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportDateDialog(
    @StringRes label: Int,
    selected: LocalDate?,
    otherBound: LocalDate?,
    dismiss: () -> Unit,
    confirm: (LocalDate) -> Unit,
) {
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = selected?.atStartOfDay()?.toInstant(ZoneOffset.UTC)?.toEpochMilli(),
        initialDisplayedMonthMillis = (selected ?: otherBound)
            ?.atStartOfDay()?.toInstant(ZoneOffset.UTC)?.toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = dismiss,
        confirmButton = {
            TextButton(
                enabled = picker.selectedDateMillis != null,
                onClick = {
                    picker.selectedDateMillis?.let { millis ->
                        confirm(Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate())
                        dismiss()
                    }
                },
            ) {
                Text(stringResource(R.string.import_confirm_date))
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.import_cancel)) } },
    ) {
        DatePicker(
            state = picker,
            title = { Text(stringResource(label), Modifier.padding(start = 24.dp, top = 16.dp)) },
        )
    }
}

@Composable
private fun ImportError(@StringRes message: Int) {
    Text(stringResource(message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

private val DisplayDate = DateTimeFormatter.ofPattern("dd.MM.yyyy")

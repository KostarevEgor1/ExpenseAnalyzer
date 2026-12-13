package com.expenseanalyzer.app.ui.importscreen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.expenseanalyzer.app.R
import com.expenseanalyzer.app.domain.importer.FileConflictKind
import com.expenseanalyzer.app.domain.importer.ImportPreview
import com.expenseanalyzer.app.domain.importer.ImportRowStatus
import com.expenseanalyzer.app.domain.importer.TransferCandidate
import com.expenseanalyzer.app.domain.importer.TransferDecisionStatus
import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.Operation
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun ImportPreviewPanel(preview: ImportPreview, state: ImportFormState, form: ImportFormViewModel) {
    val draftNames = state.files.associate { it.id to it.displayName }
    val accounts = (state.accounts + preview.files.map { it.account }).associateBy { it.id }
    val counts = preview.rows.groupingBy { it.status }.eachCount()
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(stringResource(R.string.import_preview_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(
                R.string.import_preview_counts,
                counts[ImportRowStatus.NEW] ?: 0,
                counts[ImportRowStatus.KNOWN] ?: 0,
                counts[ImportRowStatus.CONFLICT] ?: 0,
                preview.issues.size,
            ))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = form::save, enabled = !state.working && preview.canSave()) {
                    Text(stringResource(R.string.import_save_batch))
                }
                TextButton(onClick = form::closePreview, enabled = !state.working) {
                    Text(stringResource(R.string.import_back_to_form))
                }
            }
            if (state.working) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        items(preview.issues) { issue ->
            val name = draftNames[issue.fileId] ?: stringResource(R.string.import_unknown_file)
            val location = issue.error.lineNumber?.let { stringResource(R.string.import_file_line, name, it) } ?: name
            Text("$location — ${issue.error.message}", color = MaterialTheme.colorScheme.error)
        }
        items(preview.fileConflicts) { conflict ->
            val matched = conflict.matchedFile
            val name = draftNames[conflict.fileId] ?: stringResource(R.string.import_unknown_file)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    val reason = when (conflict.kind) {
                        FileConflictKind.ACCOUNT_MISMATCH -> R.string.import_conflict_account
                        FileConflictKind.PERIOD_MISMATCH -> R.string.import_conflict_period
                        FileConflictKind.EMPTY_FILE_REQUIRES_CONFIRMATION -> R.string.import_conflict_empty
                    }
                    Text("$name — ${stringResource(reason)}", color = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.import_matched_file, matched.account.label, matched.period.start, matched.period.endInclusive))
                    if (conflict.kind == FileConflictKind.EMPTY_FILE_REQUIRES_CONFIRMATION) {
                        TextButton(onClick = { form.confirmEmptyFile(conflict.fileId) }, enabled = !state.working) {
                            Text(stringResource(R.string.import_confirm_empty))
                        }
                    } else {
                        TextButton(onClick = { form.useMatchedFile(conflict) }, enabled = !state.working) {
                            Text(stringResource(R.string.import_use_matched_file))
                        }
                    }
                }
            }
        }
        if (preview.transferCandidates.isNotEmpty()) item {
            Text(stringResource(R.string.import_transfer_candidates), style = MaterialTheme.typography.titleLarge)
        }
        items(preview.transferCandidates) { candidate ->
            TransferCard(
                candidate,
                accounts,
                status = preview.transferDecisions.firstOrNull { it.isFor(candidate) }?.status,
                canConfirm = !state.working && preview.transferDecisions.none { it.blocks(candidate) },
                enabled = !state.working,
                onDecision = { form.decideTransfer(candidate, it) },
            )
        }
        if (preview.rows.isNotEmpty()) item {
            Text(stringResource(R.string.import_preview_operations), style = MaterialTheme.typography.titleLarge)
        }
        items(preview.rows, key = { "${it.fileId}:${it.lineNumber}" }) { row ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    val name = draftNames[row.fileId] ?: stringResource(R.string.import_unknown_file)
                    val title = when (row.status) {
                        ImportRowStatus.NEW -> R.string.import_row_new
                        ImportRowStatus.KNOWN -> R.string.import_row_known
                        ImportRowStatus.CONFLICT -> R.string.import_row_conflict
                        ImportRowStatus.SKIPPED_CONFLICT -> R.string.import_row_skipped
                    }
                    Text("${stringResource(title)} · ${stringResource(R.string.import_file_line, name, row.lineNumber)}")
                    OperationLine(row.operation, accounts)
                    if (row.status == ImportRowStatus.CONFLICT) {
                        Text(stringResource(R.string.import_row_original), style = MaterialTheme.typography.labelLarge)
                        row.existingOperation?.let { OperationLine(it, accounts) }
                        TextButton(onClick = { form.keepExisting(row.fileId, row.lineNumber) }, enabled = !state.working) {
                            Text(stringResource(R.string.import_keep_existing))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PendingTransferPanel(state: ImportFormState, form: ImportFormViewModel) {
    val accounts = state.accounts.associateBy { it.id }
    val candidates = state.pendingTransfers.orEmpty()
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(stringResource(R.string.import_transfer_candidates), style = MaterialTheme.typography.headlineSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = form::closePreview, enabled = !state.working) {
                    Text(stringResource(R.string.import_back_to_form))
                }
                TextButton(onClick = { form.reviewTransfers(!state.includeRejected) }, enabled = !state.working) {
                    Text(stringResource(if (state.includeRejected) R.string.import_hide_rejected else R.string.import_show_rejected))
                }
            }
            if (state.working) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (candidates.isEmpty() && !state.working) Text(stringResource(R.string.import_no_transfers))
        }
        items(candidates) { candidate ->
            TransferCard(candidate, accounts, null, !state.working, !state.working, allowReset = false) { status ->
                if (status != null) form.savePendingDecision(candidate, status)
            }
        }
    }
}

@Composable
private fun TransferCard(
    candidate: TransferCandidate,
    accounts: Map<String, Account>,
    status: TransferDecisionStatus?,
    canConfirm: Boolean,
    enabled: Boolean,
    allowReset: Boolean = true,
    onDecision: (TransferDecisionStatus?) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            OperationLine(candidate.outgoing, accounts)
            OperationLine(candidate.incoming, accounts)
            if (status != null) {
                Text(stringResource(if (status == TransferDecisionStatus.CONFIRMED)
                    R.string.import_transfer_confirmed else R.string.import_transfer_rejected))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onDecision(TransferDecisionStatus.CONFIRMED) }, enabled = canConfirm && status != TransferDecisionStatus.CONFIRMED) {
                    Text(stringResource(R.string.import_confirm_transfer))
                }
                TextButton(onClick = { onDecision(TransferDecisionStatus.REJECTED) }, enabled = enabled && status != TransferDecisionStatus.REJECTED) {
                    Text(stringResource(R.string.import_reject_transfer))
                }
                if (allowReset && status != null) {
                    TextButton(onClick = { onDecision(null) }, enabled = enabled) {
                        Text(stringResource(R.string.import_defer_transfer))
                    }
                }
            }
        }
    }
}

@Composable
private fun OperationLine(operation: Operation, accounts: Map<String, Account>) {
    val formatter = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU"))
    val amount = formatter.format(BigDecimal.valueOf(operation.amountMinor, 2))
    val account = accounts[operation.accountId]?.label ?: stringResource(R.string.import_account)
    if (operation.description.isNotBlank()) Text(operation.description)
    Text(stringResource(R.string.import_operation_details, account, operation.date, amount), style = MaterialTheme.typography.bodySmall)
}

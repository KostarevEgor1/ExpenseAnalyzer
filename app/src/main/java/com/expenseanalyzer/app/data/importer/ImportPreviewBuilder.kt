package com.expenseanalyzer.app.data.importer

import com.expenseanalyzer.app.data.repository.recheck
import com.expenseanalyzer.app.domain.importer.FileIssue
import com.expenseanalyzer.app.domain.importer.ImportContext
import com.expenseanalyzer.app.domain.importer.ImportPreview
import com.expenseanalyzer.app.domain.importer.ImportRow
import com.expenseanalyzer.app.domain.importer.ImportRowStatus
import com.expenseanalyzer.app.domain.importer.ImportedFile
import com.expenseanalyzer.app.domain.importer.MAX_IMPORT_ROWS
import com.expenseanalyzer.app.domain.importer.ParseError
import com.expenseanalyzer.app.domain.importer.StatementParser
import com.expenseanalyzer.app.domain.importer.TransferCandidate
import com.expenseanalyzer.app.domain.importer.TransferDecision
import com.expenseanalyzer.app.domain.model.Operation
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import java.io.IOException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.temporal.ChronoUnit
import kotlin.math.abs

internal data class ImportSource(
    val displayName: String,
    val context: ImportContext,
    val open: () -> InputStream?,
)

internal class ImportPreviewBuilder(
    private val repository: ExpenseRepository,
    private val parser: StatementParser = DemoStatementParser(),
) {
    suspend fun prepare(sources: List<ImportSource>): ImportPreview {
        val files = mutableListOf<ImportedFile>()
        val rows = mutableListOf<ImportRow>()
        val issues = mutableListOf<FileIssue>()
        for (source in sources) {
            val context = source.context
            val digest = MessageDigest.getInstance("SHA-256")
            val parsed = try {
                source.open()?.use { parser.parse(DigestInputStream(it, digest), context) }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            if (parsed == null) {
                issues.add(FileIssue(context.fileId, ParseError(null, "Не удалось открыть выписку. Выберите файл заново.")))
                continue
            }
            if (parsed.errors.isNotEmpty()) {
                issues.addAll(parsed.errors.map { FileIssue(context.fileId, it) })
                continue
            }
            if (rows.size + parsed.rows.size > MAX_IMPORT_ROWS) {
                issues.add(FileIssue(context.fileId, ParseError(null, "В партии допускается до $MAX_IMPORT_ROWS строк.")))
                break
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            files.add(ImportedFile(context.fileId, context.account, source.displayName, context.format, context.period, hash, parsed.rows.size))
            rows.addAll(parsed.rows.map { ImportRow(context.fileId, it.lineNumber, it.operation, ImportRowStatus.NEW) })
        }
        return refresh(ImportPreview(files, rows, issues, emptyList(), emptyList()))
    }

    suspend fun refresh(preview: ImportPreview): ImportPreview {
        if (preview.files.isEmpty()) return preview
        val history = repository.findImportedFiles(preview.files.map { it.contentSha256 }.toSet())
        val known = repository.findKnownOperations(preview.rows.mapNotNull { it.operation.externalKey }.toSet())
        val checked = preview.recheck(history, known)
        val newOperations = checked.rows.filter { it.status == ImportRowStatus.NEW }.map { it.operation }
        if (newOperations.isEmpty()) {
            return checked.copy(transferCandidates = emptyList(), transferDecisions = emptyList())
        }
        val saved = repository.loadUnlinkedOperations()
        val newIds = newOperations.map { it.id }.toSet()
        val candidates = matchTransfers(newOperations + saved, repository.loadRejectedDecisions())
            .filter { it.outgoing.id in newIds || it.incoming.id in newIds }
        val pairs = candidates.map { it.outgoing.id to it.incoming.id }.toSet()
        return checked.copy(
            transferCandidates = candidates,
            transferDecisions = checked.transferDecisions.filter { (it.outgoingId to it.incomingId) in pairs },
        )
    }

    suspend fun pendingTransfers(includeRejected: Boolean = false): List<TransferCandidate> {
        val rejected = if (includeRejected) emptyList() else repository.loadRejectedDecisions()
        return matchTransfers(repository.loadUnlinkedOperations(), rejected)
    }

    private fun matchTransfers(operations: List<Operation>, rejected: List<TransferDecision>): List<TransferCandidate> {
        val credits = operations.filter { it.amountMinor > 0 && it.currency == "RUB" && !it.isConfirmedTransfer }
            .groupBy { it.date to it.amountMinor }
        val rejectedIds = rejected.map { it.outgoingId to it.incomingId }.toSet()
        return operations.filter { it.amountMinor < 0 && it.currency == "RUB" && !it.isConfirmedTransfer }
            .flatMap { outgoing ->
                listOf(0L, -1L, 1L).flatMap { offset ->
                    credits[outgoing.date.plusDays(offset) to -outgoing.amountMinor].orEmpty()
                        .filter { incoming ->
                            outgoing.accountId != incoming.accountId &&
                                (outgoing.isTransferInStatement() || incoming.isTransferInStatement()) &&
                                (outgoing.id to incoming.id) !in rejectedIds
                        }
                        .map { TransferCandidate(outgoing, it) }
                }
            }
            .sortedWith(compareBy<TransferCandidate> { abs(ChronoUnit.DAYS.between(it.outgoing.date, it.incoming.date)) }
                .thenBy { it.outgoing.date }.thenBy { it.outgoing.id }.thenBy { it.incoming.id })
    }

    private fun Operation.isTransferInStatement() =
        sourceCategory.equals("Перевод", ignoreCase = true) || sourceCategory.equals("Transfer", ignoreCase = true)
}

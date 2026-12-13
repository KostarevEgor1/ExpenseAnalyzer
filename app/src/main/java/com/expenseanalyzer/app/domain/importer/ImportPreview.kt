package com.expenseanalyzer.app.domain.importer

import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.Operation

internal const val MAX_IMPORT_ROWS = 5_000
internal const val MAX_OPERATION_MINOR = 100_000_000_000L

data class ImportedFile(
    val id: String,
    val account: Account,
    val displayName: String,
    val format: StatementFormat,
    val period: DateRange,
    val contentSha256: String,
    val rowCount: Int,
)

enum class ImportRowStatus {
    NEW,
    KNOWN,
    CONFLICT,
    SKIPPED_CONFLICT,
}

data class ImportRow(
    val fileId: String,
    val lineNumber: Int,
    val operation: Operation,
    val status: ImportRowStatus,
    val existingOperation: Operation? = null,
)

enum class FileConflictKind {
    ACCOUNT_MISMATCH,
    PERIOD_MISMATCH,
    EMPTY_FILE_REQUIRES_CONFIRMATION,
}

data class FileConflict(
    val fileId: String,
    val matchedFile: ImportedFile,
    val kind: FileConflictKind,
)

data class FileIssue(
    val fileId: String,
    val error: ParseError,
)

data class TransferCandidate(
    val outgoing: Operation,
    val incoming: Operation,
)

enum class TransferDecisionStatus {
    CONFIRMED,
    REJECTED,
}

data class TransferDecision(
    val outgoingId: String,
    val incomingId: String,
    val status: TransferDecisionStatus,
)

data class ImportPreview(
    val files: List<ImportedFile>,
    val rows: List<ImportRow>,
    val issues: List<FileIssue>,
    val fileConflicts: List<FileConflict>,
    val transferCandidates: List<TransferCandidate>,
    val transferDecisions: List<TransferDecision> = emptyList(),
    /** Пустые выписки, для которых пользователь подтвердил назначение. */
    val confirmedEmptyFileIds: Set<String> = emptySet(),
)

sealed interface CommitResult {
    data class Saved(
        val insertedCount: Int,
        val duplicateCount: Int,
        val skippedConflictCount: Int,
    ) : CommitResult

    data class NeedsReview(val preview: ImportPreview) : CommitResult

    data class Failed(val message: String) : CommitResult
}

package com.expenseanalyzer.app.data.repository

import com.expenseanalyzer.app.domain.importer.*
import com.expenseanalyzer.app.domain.model.Operation
import com.expenseanalyzer.app.domain.model.OperationOrigin

/** Проверяем готовый предпросмотр по снимку базы внутри транзакции. */
internal fun ImportPreview.recheck(
    history: List<ImportedFile>,
    saved: List<Operation>,
): ImportPreview {
    val byId = files.associateBy { it.id }
    require(files.isNotEmpty() && byId.size == files.size && rows.size <= MAX_IMPORT_ROWS) {
        "Проверьте состав партии и ограничение в $MAX_IMPORT_ROWS строк."
    }
    val groups = rows.groupBy { it.fileId }
    require(groups.keys.all { it in byId }) { "Для операции не найдена выписка." }
    val seen = history.groupBy { it.contentSha256 }.mapValues { it.value.toMutableList() }.toMutableMap()
    val conflicts = mutableListOf<FileConflict>()
    val known = saved.associateBy { requireNotNull(it.externalKey) }.toMutableMap()
    val checked = mutableListOf<ImportRow>()
    for (file in files) {
        val group = groups[file.id].orEmpty()
        require(group.distinctBy { it.lineNumber }.size == group.size) { "Повтор номера строки." }
        require(file.rowCount == group.size && file.account.currency == "RUB" &&
            file.contentSha256.isNotBlank() && file.id.isNotBlank() &&
            file.account.id.isNotBlank() && file.account.label.isNotBlank()
        ) { "Проверьте реквизиты файла и количество строк." }
        val matches = seen.getOrPut(file.contentSha256) { mutableListOf() }
        val sameAssignment = matches.any { it.account.id == file.account.id && it.period == file.period }
        val other = matches.firstOrNull().takeUnless { sameAssignment }
        if (other != null) {
            val kind = when {
                file.rowCount == 0 && other.rowCount == 0 ->
                    FileConflictKind.EMPTY_FILE_REQUIRES_CONFIRMATION
                other.account.id != file.account.id -> FileConflictKind.ACCOUNT_MISMATCH
                else -> FileConflictKind.PERIOD_MISMATCH
            }
            if (kind != FileConflictKind.EMPTY_FILE_REQUIRES_CONFIRMATION ||
                file.id !in confirmedEmptyFileIds
            ) conflicts.add(FileConflict(file.id, other, kind))
        }
        matches.add(file)
        for (row in group.sortedBy { it.lineNumber }) {
            val op = row.operation
            val key = requireNotNull(op.externalKey) { "В выписке отсутствует идентификатор операции." }
            require(op.id.isNotBlank() && key.externalId.isNotBlank() &&
                op.accountId == file.account.id && op.importFileId == file.id &&
                op.date in file.period && op.origin == OperationOrigin.IMPORTED &&
                op.currency == "RUB" && op.amountMinor != 0L &&
                op.amountMinor in -MAX_OPERATION_MINOR..MAX_OPERATION_MINOR
            ) { "Проверьте данные в строке ${row.lineNumber} файла ${file.displayName}." }
            val prior = known[key]
            val status = when {
                prior == null -> ImportRowStatus.NEW
                prior.date == op.date && prior.amountMinor == op.amountMinor &&
                    prior.currency == op.currency && prior.description == op.description ->
                    ImportRowStatus.KNOWN
                row.status == ImportRowStatus.SKIPPED_CONFLICT && row.existingOperation == prior ->
                    ImportRowStatus.SKIPPED_CONFLICT
                else -> ImportRowStatus.CONFLICT
            }
            if (prior == null) known[key] = op
            checked.add(row.copy(status = status, existingOperation = prior))
        }
    }
    return copy(rows = checked, fileConflicts = conflicts)
}

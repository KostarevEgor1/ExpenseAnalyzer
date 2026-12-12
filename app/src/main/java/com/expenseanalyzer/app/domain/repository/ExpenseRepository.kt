package com.expenseanalyzer.app.domain.repository

import com.expenseanalyzer.app.domain.importer.CommitResult
import com.expenseanalyzer.app.domain.importer.ImportPreview
import com.expenseanalyzer.app.domain.importer.ImportedFile
import com.expenseanalyzer.app.domain.importer.TransferDecision
import com.expenseanalyzer.app.domain.model.AccountCoverage
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.ExternalKey
import com.expenseanalyzer.app.domain.model.Operation
import kotlinx.coroutines.flow.Flow

interface ExpenseRepository {
    fun observeOperations(period: DateRange): Flow<List<Operation>>

    fun observeCoverage(): Flow<List<AccountCoverage>>

    suspend fun findKnownOperations(keys: Set<ExternalKey>): List<Operation>

    suspend fun findImportedFiles(hashes: Set<String>): List<ImportedFile>

    suspend fun loadUnlinkedOperations(): List<Operation>

    /** Отклонённые пары, которые не следует повторно предлагать автоматически. */
    suspend fun loadRejectedDecisions(): List<TransferDecision> = emptyList()

    /** Повторно проверяем предпросмотр и сохраняем всю партию в одной транзакции. */
    suspend fun commitImport(preview: ImportPreview): CommitResult

    /** Сохраняем решение по переводу между ранее загруженными операциями. */
    suspend fun saveTransferDecision(decision: TransferDecision)
}

package com.expenseanalyzer.app.data.repository

import androidx.room.withTransaction
import com.expenseanalyzer.app.data.local.*
import com.expenseanalyzer.app.domain.importer.*
import com.expenseanalyzer.app.domain.model.*
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map

class RoomExpenseRepository(private val db: ExpenseDatabase) : ExpenseRepository {
    private val dao = db.expenseDao()

    override fun observeOperations(period: DateRange) =
        dao.observe(period.start.toEpochDay(), period.endInclusive.toEpochDay())
            .map { rows -> rows.map { it.domain() } }

    override fun observeCoverage() = dao.coverage().map { rows ->
        rows.groupBy { it.account }.map { (account, intervals) ->
            // Интервалы уже отсортированы по началу. Пробелы между выписками сохраняем.
            val ranges = mutableListOf<DateRange>()
            for (row in intervals) {
                val last = ranges.lastOrNull()
                val end = LocalDate.ofEpochDay(row.periodEnd)
                if (last == null || row.periodStart > last.endInclusive.toEpochDay() + 1) {
                    ranges.add(DateRange(LocalDate.ofEpochDay(row.periodStart), end))
                } else if (end > last.endInclusive) {
                    ranges[ranges.lastIndex] = last.copy(endInclusive = end)
                }
            }
            AccountCoverage(account.domain(), ranges)
        }
    }

    override suspend fun findKnownOperations(keys: Set<ExternalKey>): List<Operation> {
        // Оставляем запас до ограничения SQLite на количество параметров запроса.
        return keys.groupBy { it.accountId }.flatMap { (account, group) ->
            group.map { it.externalId }.chunked(900).flatMap { ids ->
                dao.known(account, ids).map { it.domain() }
            }
        }
    }

    override suspend fun findImportedFiles(hashes: Set<String>): List<ImportedFile> =
        hashes.chunked(900).flatMap { chunk ->
            dao.files(chunk).map { row ->
                val f = row.file
                ImportedFile(
                    f.id, row.account.domain(), f.displayName, StatementFormat.valueOf(f.format),
                    DateRange(LocalDate.ofEpochDay(f.periodStart), LocalDate.ofEpochDay(f.periodEnd)),
                    f.contentSha256, f.rowCount,
                )
            }
        }

    override suspend fun loadUnlinkedOperations() = dao.unlinked().map { it.domain() }

    override suspend fun loadRejectedDecisions() = dao.rejected().map {
        TransferDecision(it.outgoingId, it.incomingId, TransferDecisionStatus.REJECTED)
    }

    override suspend fun commitImport(preview: ImportPreview): CommitResult = try {
        db.withTransaction {
            if (preview.issues.isNotEmpty() || preview.fileConflicts.isNotEmpty()) {
                return@withTransaction CommitResult.NeedsReview(preview)
            }
            val files = preview.files
            val hashes = files.map { it.contentSha256 }.toSet()
            val keys = preview.rows.mapNotNull { it.operation.externalKey }.toSet()
            val checked = preview.recheck(findImportedFiles(hashes), findKnownOperations(keys))
            val previous = preview.rows.associateBy { it.fileId to it.lineNumber }
            if (checked.fileConflicts.isNotEmpty() || checked.rows.any { row ->
                    row.status == ImportRowStatus.CONFLICT ||
                        previous[row.fileId to row.lineNumber]?.status != row.status
                }
            ) {
                return@withTransaction CommitResult.NeedsReview(checked)
            }
            persist(checked)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (changed: LinkChanged) {
        // Исключение покидает транзакцию до возврата результата, поэтому записи откатятся.
        CommitResult.NeedsReview(preview.copy(
            transferDecisions = preview.transferDecisions - changed.decision,
            transferCandidates = preview.transferCandidates.filterNot {
                it.outgoing.id == changed.decision.outgoingId &&
                    it.incoming.id == changed.decision.incomingId
            },
        ))
    } catch (invalid: IllegalArgumentException) {
        CommitResult.Failed(invalid.message ?: "Проверьте данные выписки.")
    } catch (error: android.database.sqlite.SQLiteException) {
        CommitResult.Failed("Не удалось сохранить партию. Проверьте счета и идентификаторы.")
    }

    private suspend fun persist(preview: ImportPreview): CommitResult.Saved {
        val batchId = UUID.randomUUID().toString()
        val rows = preview.rows.groupBy { it.fileId }
        val files = preview.files.map { file ->
            val account = file.account
            val entity = AccountEntity(account.id, account.bank.name, account.label, account.currency)
            val stored = dao.account(account.id)
            if (stored == null) dao.addAccount(entity)
            else require(stored == entity) { "Данные счёта изменились." }

            val group = rows[file.id].orEmpty()
            ImportFileEntity(
                file.id, batchId, account.id, file.displayName, file.format.name,
                file.contentSha256, file.period.start.toEpochDay(), file.period.endInclusive.toEpochDay(),
                file.rowCount, group.count { it.status == ImportRowStatus.NEW },
                group.count { it.status == ImportRowStatus.KNOWN },
                group.count { it.status == ImportRowStatus.SKIPPED_CONFLICT },
            )
        }
        val batch = ImportBatchEntity(
            batchId, System.currentTimeMillis(), files.sumOf { it.insertedCount },
            files.sumOf { it.duplicateCount }, files.sumOf { it.skippedConflictCount },
        )
        dao.addBatch(batch)
        dao.addFiles(files)
        dao.addOperations(preview.rows.filter { it.status == ImportRowStatus.NEW }.map {
            val op = it.operation
            OperationEntity(
                op.id, op.accountId, it.fileId, op.externalId, op.date.toEpochDay(),
                op.amountMinor, op.currency, op.description, op.sourceCategory,
                op.categoryId.name, op.origin.name,
            )
        })
        preview.transferDecisions.forEach { writeDecision(it) }
        return CommitResult.Saved(batch.insertedCount, batch.duplicateCount, batch.skippedConflictCount)
    }

    override suspend fun saveTransferDecision(decision: TransferDecision) {
        db.withTransaction { writeDecision(decision) }
    }

    private suspend fun writeDecision(decision: TransferDecision) {
        val out = dao.operation(decision.outgoingId) ?: throw LinkChanged(decision)
        val incoming = dao.operation(decision.incomingId) ?: throw LinkChanged(decision)
        val a = out.operation
        val b = incoming.operation
        val old = dao.decision(a.id, b.id)
        if (old?.status == decision.status.name) return
        if (decision.status == TransferDecisionStatus.CONFIRMED) {
            if (out.confirmed || incoming.confirmed) throw LinkChanged(decision)
            require(
                a.accountId != b.accountId && a.currency == "RUB" && b.currency == "RUB" &&
                    a.amountMinor < 0 && b.amountMinor > 0 && a.amountMinor == -b.amountMinor &&
                    kotlin.math.abs(a.date - b.date) <= 1
            ) { "Операции не образуют внутренний перевод." }
        }
        dao.saveDecision(TransferDecisionEntity(
            old?.id ?: UUID.randomUUID().toString(), a.id, b.id,
            decision.status.name, System.currentTimeMillis(),
        ))
    }

    private class LinkChanged(val decision: TransferDecision) :
        IllegalStateException("Операции отсутствуют или уже связаны с другим переводом.")
}

private fun AccountEntity.domain() = Account(id, Bank.valueOf(bank), label, currency)

private fun StoredOperation.domain() = with(operation) {
    Operation(
        id, accountId, importFileId, externalId, LocalDate.ofEpochDay(date), amountMinor,
        currency, description, sourceCategory, CategoryId.valueOf(categoryId),
        OperationOrigin.valueOf(origin), confirmed,
    )
}

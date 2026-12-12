package com.expenseanalyzer.app.data.repository

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.expenseanalyzer.app.data.local.ExpenseDatabase
import com.expenseanalyzer.app.domain.importer.*
import com.expenseanalyzer.app.domain.model.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomExpenseRepositoryTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "test-${UUID.randomUUID()}.db"
    private lateinit var db: ExpenseDatabase
    private lateinit var repo: RoomExpenseRepository
    private val day = LocalDate.of(2026, 10, 31)
    private val range = DateRange(day, day)

    @Before fun open() {
        db = ExpenseDatabase.open(context, name)
        repo = RoomExpenseRepository(db)
    }

    @After fun close() {
        db.close()
        context.deleteDatabase(name)
    }

    private fun sample(
        id: String = "a",
        account: String = "A",
        amount: Long = -100,
        date: LocalDate = day,
        key: String = "1",
        hash: String = id,
    ): ImportPreview {
        val file = ImportedFile(
            id, Account(account, Bank.ALFA, account), "выписка.csv",
            StatementFormat.ALFA_DEMO_CSV, DateRange(date, date), hash, 1,
        )
        val op = Operation(
            "op-$id", account, id, key, date, amount, "RUB", "Перевод",
            "Перевод", CategoryId.TRANSFER, OperationOrigin.IMPORTED,
        )
        return ImportPreview(
            listOf(file), listOf(ImportRow(id, 2, op, ImportRowStatus.NEW)),
            emptyList(), emptyList(), emptyList(),
        )
    }

    @Test fun survivesReopening() = runBlocking {
        val batch = sample()
        assertEquals(CommitResult.Saved(1, 0, 0), repo.commitImport(batch))
        db.close()
        open()
        assertEquals(batch.rows.single().operation, repo.observeOperations(range).first().single())
        assertEquals(batch.files, repo.findImportedFiles(setOf("a")))
        assertEquals(listOf(range), repo.observeCoverage().first().single().periods)
    }

    @Test fun stalePreviewRequiresReview() = runBlocking {
        repo.commitImport(sample())
        val result = repo.commitImport(sample("b", hash = "a")) as CommitResult.NeedsReview
        assertEquals(ImportRowStatus.KNOWN, result.preview.rows.single().status)
        assertEquals(CommitResult.Saved(0, 1, 0), repo.commitImport(result.preview))
        assertEquals(1, repo.observeOperations(range).first().size)
        val conflict = repo.commitImport(sample("c", amount = -200)) as CommitResult.NeedsReview
        assertEquals(ImportRowStatus.CONFLICT, conflict.preview.rows.single().status)
    }

    @Test fun decisionAcrossMonthsCanBeRevised() = runBlocking {
        repo.commitImport(sample())
        repo.commitImport(sample("b", "B", 100, day.plusDays(1)))
        val decision = TransferDecision("op-a", "op-b", TransferDecisionStatus.CONFIRMED)
        repo.saveTransferDecision(decision)
        assertTrue(repo.observeOperations(range).first().single().isConfirmedTransfer)
        assertTrue(repo.loadUnlinkedOperations().isEmpty())
        val rejected = decision.copy(status = TransferDecisionStatus.REJECTED)
        repo.saveTransferDecision(rejected)
        assertEquals(listOf(rejected), repo.loadRejectedDecisions())
        assertFalse(repo.observeOperations(range).first().single().isConfirmedTransfer)
    }

    @Test fun missingTransferRollsBackBatch() = runBlocking {
        val decision = TransferDecision("op-a", "missing", TransferDecisionStatus.CONFIRMED)
        val batch = sample().copy(transferDecisions = listOf(decision))
        assertTrue(repo.commitImport(batch) is CommitResult.NeedsReview)
        assertTrue(repo.findImportedFiles(setOf("a")).isEmpty())
        assertTrue(repo.observeCoverage().first().isEmpty())
        assertTrue(repo.loadUnlinkedOperations().isEmpty())
    }

    @Test fun emptyFileRequiresConfirmationForDifferentAccount() = runBlocking {
        fun empty(batch: ImportPreview) = batch.copy(
            files = batch.files.map { it.copy(rowCount = 0) }, rows = emptyList(),
        )
        repo.commitImport(empty(sample()))
        val other = empty(sample("b", "B", hash = "a"))
        val result = repo.commitImport(other) as CommitResult.NeedsReview
        assertEquals(FileConflictKind.EMPTY_FILE_REQUIRES_CONFIRMATION,
            result.preview.fileConflicts.single().kind)
        assertEquals(CommitResult.Saved(0, 0, 0),
            repo.commitImport(other.copy(confirmedEmptyFileIds = setOf("b"))))
    }

    @Test fun mergesAdjacentIntervalsButKeepsGaps() = runBlocking {
        for (i in listOf(0L, 1L, 3L)) {
            repo.commitImport(sample("f$i", date = day.plusDays(i), key = i.toString()))
        }
        assertEquals(
            listOf(DateRange(day, day.plusDays(1)), DateRange(day.plusDays(3), day.plusDays(3))),
            repo.observeCoverage().first().single().periods,
        )
    }
}

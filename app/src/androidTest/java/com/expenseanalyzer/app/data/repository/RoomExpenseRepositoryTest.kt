package com.expenseanalyzer.app.data.repository

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.expenseanalyzer.app.data.importer.ImportPreviewBuilder
import com.expenseanalyzer.app.data.importer.ImportSource
import com.expenseanalyzer.app.data.local.ExpenseDatabase
import com.expenseanalyzer.app.domain.usecase.AnalyticsCalculator
import com.expenseanalyzer.app.domain.usecase.ComparisonPeriods
import com.expenseanalyzer.app.domain.usecase.SummaryCalculator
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

    @Test fun conflictingFileAssignmentWritesNothing() = runBlocking {
        repo.commitImport(sample())
        val result = repo.commitImport(sample("b", "B", hash = "a")) as CommitResult.NeedsReview
        assertEquals(FileConflictKind.ACCOUNT_MISMATCH, result.preview.fileConflicts.single().kind)
        assertEquals(1, repo.observeCoverage().first().size)
        assertEquals(1, repo.findImportedFiles(setOf("a")).size)
    }

    @Test fun confirmedTransferCannotBeUsedTwice() = runBlocking {
        repo.commitImport(sample())
        repo.commitImport(sample("b", "B", 100))
        val first = TransferDecision("op-a", "op-b", TransferDecisionStatus.CONFIRMED)
        repo.saveTransferDecision(first)
        val third = sample("c", "C", 100).copy(
            transferDecisions = listOf(first.copy(incomingId = "op-c")),
        )
        assertTrue(repo.commitImport(third) is CommitResult.NeedsReview)
        assertTrue(repo.findImportedFiles(setOf("c")).isEmpty())
        assertTrue(repo.loadUnlinkedOperations().isEmpty())
    }

    @Test fun uniqueIndexFailureRollsBackNewAccountAndFile() = runBlocking {
        repo.commitImport(sample())
        val other = sample("b", "B")
        val row = other.rows.single()
        val invalid = other.copy(rows = listOf(row.copy(operation = row.operation.copy(id = "op-a"))))
        assertTrue(repo.commitImport(invalid) is CommitResult.Failed)
        assertTrue(repo.findImportedFiles(setOf("b")).isEmpty())
        assertNull(db.expenseDao().account("B"))
        assertEquals(CommitResult.Saved(1, 0, 0), repo.commitImport(other))
    }

    @Test fun csvPreviewPersistsConfirmedTransferAndRecognizesRepeat() = runBlocking {
        fun sources(suffix: String) = listOf(
            ImportSource(
                "alfa.csv", ImportContext("a-$suffix", Account("A", Bank.ALFA, "A"), StatementFormat.ALFA_DEMO_CSV, range),
            ) {
                ("id;date;amount;currency;category;description\n" +
                    "A1;31.10.2026;-5000,00;RUB;Перевод;Между своими счетами\n" +
                    "A2;31.10.2026;-200,00;RUB;Кафе;Обед").byteInputStream()
            },
            ImportSource(
                "tbank.csv", ImportContext("t-$suffix", Account("T", Bank.TBANK, "T"), StatementFormat.TBANK_DEMO_CSV, range),
            ) {
                ("operation_id,operation_date,operation_amount,currency,category,description\n" +
                    "T1,2026-10-31,5000.00,RUB,Transfer,Пополнение").byteInputStream()
            },
        )
        val preview = ImportPreviewBuilder(repo).prepare(sources("first"))
        assertTrue(preview.issues.isEmpty())
        val pair = preview.transferCandidates.single()
        val decision = TransferDecision(pair.outgoing.id, pair.incoming.id, TransferDecisionStatus.CONFIRMED)
        assertEquals(CommitResult.Saved(3, 0, 0), repo.commitImport(preview.copy(transferDecisions = listOf(decision))))

        db.close()
        open()
        val operations = repo.observeOperations(range).first()
        assertEquals(3, operations.size)
        assertEquals(2, operations.count { it.isConfirmedTransfer })
        assertEquals(20_000L, SummaryCalculator.calculate(range, operations, repo.observeCoverage().first()).totalMinor)
        val repeat = ImportPreviewBuilder(repo).prepare(sources("repeat"))
        assertTrue(repeat.rows.all { it.status == ImportRowStatus.KNOWN })
        assertTrue(repeat.transferCandidates.isEmpty())
        assertEquals(CommitResult.Saved(0, 3, 0), repo.commitImport(repeat))
        assertEquals(3, repo.observeOperations(range).first().size)
    }

    @Test fun previewToRoomToAnalyticsAfterRestart() = runBlocking {
        val demo = DemoExpenseRepository()
        val october = DemoExpenseRepository.previousPeriod
        val november = DemoExpenseRepository.currentPeriod
        val all = DateRange(october.start, november.endInclusive)
        val source = demo.observeOperations(all).first()
        val files = demo.observeCoverage().first().map { entry ->
            val owner = entry.account
            val format = when (owner.bank) {
                Bank.ALFA -> StatementFormat.ALFA_DEMO_CSV
                Bank.TBANK -> StatementFormat.TBANK_DEMO_CSV
            }
            ImportedFile(owner.id, owner, "учебная.csv", format, all, owner.id,
                source.count { it.accountId == owner.id })
        }
        val rows = source.mapIndexed { index, op ->
            ImportRow(requireNotNull(op.importFileId), index + 2,
                op.copy(isConfirmedTransfer = false), ImportRowStatus.NEW)
        }
        fun id(key: String) = source.single { it.externalId == key }.id
        val decision = TransferDecision(id("A007"), id("T006"), TransferDecisionStatus.CONFIRMED)
        val preview = ImportPreview(files, rows, emptyList(), emptyList(), emptyList(), listOf(decision))
        assertEquals(CommitResult.Saved(14, 0, 0), repo.commitImport(preview))
        db.close()
        open()

        val current = repo.observeOperations(november).first()
        val previous = repo.observeOperations(october).first()
        val coverage = repo.observeCoverage().first()
        val summary = SummaryCalculator.calculate(november, current, coverage)
        assertEquals(1_260_000L, summary.totalMinor)
        assertEquals(1, summary.transferCount)
        assertEquals(880_000L, SummaryCalculator.calculate(october, previous, coverage).totalMinor)
        val calculator = AnalyticsCalculator()
        val periods = ComparisonPeriods(november, october)
        val totals = requireNotNull(calculator.calculate(periods, current, previous, coverage).totals)
        assertEquals(380_000L, totals.deltaMinor)
        assertEquals(totals.deltaMinor, totals.categories.sumOf { it.deltaMinor })
        val excluded = calculator.calculate(periods, current, previous, coverage, setOf(id("T007")))
        assertEquals(150_000L, requireNotNull(excluded.totals).deltaMinor)
        val unchanged = repo.observeOperations(november).first()
        assertEquals(summary, SummaryCalculator.calculate(november, unchanged, coverage))
    }
}

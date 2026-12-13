package com.expenseanalyzer.app.data.importer

import com.expenseanalyzer.app.data.repository.DemoExpenseRepository
import com.expenseanalyzer.app.domain.importer.FileConflictKind
import com.expenseanalyzer.app.domain.importer.ImportContext
import com.expenseanalyzer.app.domain.importer.ImportRowStatus
import com.expenseanalyzer.app.domain.importer.ImportedFile
import com.expenseanalyzer.app.domain.importer.StatementFormat
import com.expenseanalyzer.app.domain.importer.TransferDecision
import com.expenseanalyzer.app.domain.importer.TransferDecisionStatus
import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.Bank
import com.expenseanalyzer.app.domain.model.CategoryId
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.ExternalKey
import com.expenseanalyzer.app.domain.model.Operation
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportPreviewBuilderTest {
    private val period = DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 30))
    private val alfa = Account("a", Bank.ALFA, "А")
    private val tbank = Account("t", Bank.TBANK, "Т")

    @Test
    fun demoFilesYieldFourteenOperationsAndOneTransfer() = runBlocking {
        val repository = Snapshot()
        val builder = ImportPreviewBuilder(repository)
        val first = builder.prepare(listOf(demo("alfa_demo.csv", alfa, "a1"), demo("tbank_demo.csv", tbank, "t1")))

        assertTrue(first.issues.isEmpty())
        assertEquals(14, first.rows.count { it.status == ImportRowStatus.NEW })
        assertEquals(listOf(7, 7), first.files.map { it.rowCount })
        val pair = first.transferCandidates.single()
        assertEquals("A007", pair.outgoing.externalId)
        assertEquals("T006", pair.incoming.externalId)
        assertEquals(-500_000L, pair.outgoing.amountMinor)
        assertEquals(500_000L, pair.incoming.amountMinor)

        repository.history = first.files
        repository.operations = first.rows.map { it.operation }
        val repeat = builder.prepare(listOf(demo("alfa_demo.csv", alfa, "a2"), demo("tbank_demo.csv", tbank, "t2")))
        assertEquals(14, repeat.rows.count { it.status == ImportRowStatus.KNOWN })
        assertTrue(repeat.fileConflicts.isEmpty())
        assertTrue(repeat.transferCandidates.isEmpty())
    }

    @Test
    fun transferCanMatchAnEarlierImportAndRejectedPairStaysHidden() = runBlocking {
        val repository = Snapshot()
        val builder = ImportPreviewBuilder(repository)
        val original = builder.prepare(listOf(demo("alfa_demo.csv", alfa, "a1")))
        repository.operations = original.rows.map { it.operation }
        val found = builder.prepare(listOf(demo("tbank_demo.csv", tbank, "t1")))
        val pair = found.transferCandidates.single()
        assertEquals("A007", pair.outgoing.externalId)
        assertEquals("T006", pair.incoming.externalId)

        repository.operations += found.rows.map { it.operation }
        repository.rejected = listOf(TransferDecision(pair.outgoing.id, pair.incoming.id, TransferDecisionStatus.REJECTED))
        assertTrue(builder.pendingTransfers().isEmpty())
        assertEquals(listOf(pair), builder.pendingTransfers(includeRejected = true))
    }

    @Test
    fun identicalFileConflictsWhenAssignedToAnotherAccount() = runBlocking {
        val repository = Snapshot()
        val builder = ImportPreviewBuilder(repository)
        val first = builder.prepare(listOf(demo("alfa_demo.csv", alfa, "first")))
        repository.history = first.files
        val other = demo("alfa_demo.csv", alfa.copy(id = "other", label = "Другой"), "second")
        val preview = builder.prepare(listOf(other.copy(displayName = "Переименованный.csv")))
        assertEquals(FileConflictKind.ACCOUNT_MISMATCH, preview.fileConflicts.single().kind)
    }

    @Test
    fun exactRepeatOfEmptyFileNeedsNoNewConfirmation() = runBlocking {
        val repository = Snapshot()
        val builder = ImportPreviewBuilder(repository)
        val source = ImportSource("empty.csv", context(alfa, "first")) {
            "id;date;amount;currency;category;description\n".byteInputStream()
        }
        val first = builder.prepare(listOf(source)).files.single()
        val other = first.copy(id = "other", period = DateRange(period.start.minusDays(1), period.endInclusive))
        repository.history = listOf(other, first)

        val repeat = builder.prepare(listOf(source.copy(context = context(alfa, "repeat"))))
        assertTrue(repeat.fileConflicts.isEmpty())
        assertTrue(repeat.rows.isEmpty())
        assertEquals(0, repeat.files.single().rowCount)
    }

    @Test
    fun handlesBomQuotedFieldsAndReportsStrictDateAndAmountErrors() = runBlocking {
        val text = "\uFEFFid;date;amount;currency;category;description\r\n" +
            "1;03.10.2026;-0,01;RUB;Новая категория;\"Строка; с \"\"кавычками\"\"\r\nи переносом\"\r\n" +
            "2;31.11.2026;5,00;RUB;Кафе;Покупка\r\n" +
            "3;01.11.2026;0,001;RUB;Кафе;Мелочь"
        val source = ImportSource("example.csv", context(alfa, "a1")) { text.byteInputStream() }
        val parsed = source.open()!!.use { DemoStatementParser().parse(it, source.context) }
        val row = parsed.rows.single()
        assertEquals(2, row.lineNumber)
        assertEquals(-1L, row.operation.amountMinor)
        assertEquals(CategoryId.OTHER, row.operation.categoryId)
        assertEquals("Строка; с \"кавычками\"\nи переносом", row.operation.description)
        assertEquals(listOf(4, 5), parsed.errors.map { it.lineNumber })
        val preview = ImportPreviewBuilder(Snapshot()).prepare(listOf(source))
        assertEquals(2, preview.issues.size)
        assertTrue(preview.files.isEmpty())
    }

    private fun demo(filename: String, account: Account, id: String): ImportSource {
        val file = File("../examples", filename).takeIf { it.isFile } ?: File("examples", filename)
        return ImportSource(filename, context(account, id)) { file.inputStream() }
    }

    private fun context(account: Account, id: String) = ImportContext(
        id, account,
        if (account.bank == Bank.ALFA) StatementFormat.ALFA_DEMO_CSV else StatementFormat.TBANK_DEMO_CSV,
        period,
    )

    private class Snapshot : ExpenseRepository by DemoExpenseRepository() {
        var history: List<ImportedFile> = emptyList()
        var operations: List<Operation> = emptyList()
        var rejected: List<TransferDecision> = emptyList()
        override suspend fun findImportedFiles(hashes: Set<String>) = history.filter { it.contentSha256 in hashes }
        override suspend fun findKnownOperations(keys: Set<ExternalKey>) =
            operations.filter { operation -> operation.externalKey?.let(keys::contains) == true }
        override suspend fun loadUnlinkedOperations() = operations
        override suspend fun loadRejectedDecisions() = rejected
    }
}

package com.expenseanalyzer.app.data.repository

import com.expenseanalyzer.app.domain.importer.CommitResult
import com.expenseanalyzer.app.domain.importer.ImportPreview
import com.expenseanalyzer.app.domain.importer.ImportedFile
import com.expenseanalyzer.app.domain.importer.StatementFormat
import com.expenseanalyzer.app.domain.importer.TransferDecision
import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.AccountCoverage
import com.expenseanalyzer.app.domain.model.Bank
import com.expenseanalyzer.app.domain.model.CategoryId
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.ExternalKey
import com.expenseanalyzer.app.domain.model.Operation
import com.expenseanalyzer.app.domain.model.OperationOrigin
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.flowOf

/** Учебные данные из каталога examples доступны только для чтения. */
class DemoExpenseRepository : ExpenseRepository {
    private val alfa = Account("demo-alfa", Bank.ALFA, "Счёт A")
    private val tbank = Account("demo-tbank", Bank.TBANK, "Счёт T")
    private val coverage = DateRange(previousPeriod.start, currentPeriod.endInclusive)

    private val files = listOf(
        ImportedFile(
            id = alfa.id,
            account = alfa,
            displayName = "alfa_demo.csv",
            format = StatementFormat.ALFA_DEMO_CSV,
            period = coverage,
            contentSha256 = "c1531024bb2c03ea04662e61639e87f173a90d6512b4913d95fd34817059f966",
            rowCount = 7,
        ),
        ImportedFile(
            id = tbank.id,
            account = tbank,
            displayName = "tbank_demo.csv",
            format = StatementFormat.TBANK_DEMO_CSV,
            period = coverage,
            contentSha256 = "fa6a677599f04d1b25bb1fb75621c5a546baaea33810110858724705c67fc3ee",
            rowCount = 7,
        ),
    )

    private val operations = listOf(
        operation(alfa, "A001", 10, 3, -350_000, CategoryId.GROCERIES, "Магазин А"),
        operation(alfa, "A002", 10, 11, -180_000, CategoryId.CAFE, "Кафе А"),
        operation(alfa, "A003", 10, 1, 3_500_000, CategoryId.INCOME, "Учебное поступление"),
        operation(alfa, "A004", 11, 4, -300_000, CategoryId.GROCERIES, "Магазин А"),
        operation(alfa, "A005", 11, 8, -160_000, CategoryId.CAFE, "Кафе А"),
        operation(alfa, "A006", 11, 15, -170_000, CategoryId.TAXI, "Поездка"),
        operation(alfa, "A007", 11, 12, -500_000, CategoryId.TRANSFER, "Перевод на свой счёт T"),
        operation(tbank, "T001", 10, 5, -250_000, CategoryId.GROCERIES, "Магазин T"),
        operation(tbank, "T002", 10, 18, -100_000, CategoryId.TAXI, "Поездка"),
        operation(tbank, "T003", 11, 6, -240_000, CategoryId.GROCERIES, "Магазин T"),
        operation(tbank, "T004", 11, 10, -160_000, CategoryId.CAFE, "Кафе T"),
        operation(tbank, "T005", 11, 1, 3_500_000, CategoryId.INCOME, "Учебное поступление"),
        operation(tbank, "T006", 11, 12, 500_000, CategoryId.TRANSFER, "Перевод со своего счёта A"),
        operation(tbank, "T007", 11, 17, -230_000, CategoryId.REPAIR, "Материалы"),
    ).sortedWith(compareByDescending<Operation> { it.date }.thenBy { it.id })

    override fun observeOperations(period: DateRange) =
        flowOf(operations.filter { it.date in period })

    override fun observeCoverage() =
        flowOf(listOf(alfa, tbank).map { AccountCoverage(it, listOf(coverage)) })

    override suspend fun findKnownOperations(keys: Set<ExternalKey>) =
        operations.filter { it.externalKey?.let(keys::contains) == true }

    override suspend fun findImportedFiles(hashes: Set<String>) =
        files.filter { it.contentSha256 in hashes }

    override suspend fun loadUnlinkedOperations() =
        operations.filterNot { it.isConfirmedTransfer }

    override suspend fun commitImport(preview: ImportPreview): CommitResult =
        CommitResult.Failed("Демонстрационные данные доступны только для чтения.")

    override suspend fun saveTransferDecision(decision: TransferDecision) {
        throw UnsupportedOperationException("Демонстрационные данные доступны только для чтения.")
    }

    private fun operation(
        account: Account,
        externalId: String,
        month: Int,
        day: Int,
        amountMinor: Long,
        categoryId: CategoryId,
        description: String,
    ): Operation = Operation(
        id = "${account.id}:$externalId",
        accountId = account.id,
        importFileId = account.id,
        externalId = externalId,
        date = LocalDate.of(DEMO_YEAR, month, day),
        amountMinor = amountMinor,
        currency = account.currency,
        description = description,
        sourceCategory = null,
        categoryId = categoryId,
        origin = OperationOrigin.IMPORTED,
        isConfirmedTransfer = categoryId == CategoryId.TRANSFER,
    )

    companion object {
        private const val DEMO_YEAR = 2026

        val previousPeriod = monthRange(YearMonth.of(DEMO_YEAR, 10))
        val currentPeriod = monthRange(YearMonth.of(DEMO_YEAR, 11))

        private fun monthRange(month: YearMonth) = DateRange(month.atDay(1), month.atEndOfMonth())
    }
}

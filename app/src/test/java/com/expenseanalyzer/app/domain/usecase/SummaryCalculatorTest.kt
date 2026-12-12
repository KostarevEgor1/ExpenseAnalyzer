package com.expenseanalyzer.app.domain.usecase

import com.expenseanalyzer.app.domain.model.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SummaryCalculatorTest {
    private val first = LocalDate.of(2026, 11, 1)
    private val period = DateRange(first, first.plusDays(29))
    private val account = Account("a", Bank.ALFA, "Основной")
    private val full = AccountCoverage(account, listOf(period))
    private val debit = Operation(
        "1", "a", "file", "key", first, -101, "RUB", "Кафе",
        null, CategoryId.CAFE, OperationOrigin.IMPORTED,
    )

    @Test fun noStatementDiffersFromZeroExpenses() {
        assertFalse(SummaryCalculator.calculate(period, emptyList(), emptyList()).hasData)
        val zero = SummaryCalculator.calculate(period, emptyList(), listOf(full))
        assertTrue(zero.hasData)
        assertFalse(zero.incompleteCoverage)
        assertEquals(0L, zero.totalMinor)
        assertTrue(zero.categories.isEmpty())
    }

    @Test fun countsOutgoingTransferOnceAndIgnoresIncome() {
        val records = listOf(
            debit, debit.copy(id = "2", amountMinor = 100),
            debit.copy(id = "3", isConfirmedTransfer = true),
            debit.copy(id = "4", amountMinor = 101, isConfirmedTransfer = true),
        )
        val result = SummaryCalculator.calculate(period, records, listOf(full))
        assertEquals(101L, result.totalMinor)
        assertEquals(1, result.expenseCount)
        assertEquals(1, result.transferCount)
    }

    @Test fun bothBoundariesIncludedAndCategoriesSorted() {
        val records = listOf(
            debit, debit.copy(id = "2", date = period.endInclusive),
            debit.copy(id = "3", categoryId = CategoryId.TAXI, amountMinor = -303),
            debit.copy(id = "4", date = first.minusDays(1)),
            debit.copy(id = "5", date = period.endInclusive.plusDays(1)),
        )
        val result = SummaryCalculator.calculate(period, records, listOf(full))
        assertEquals(505L, result.totalMinor)
        assertEquals(listOf(303L, 202L), result.categories.map { it.amountMinor })
        assertEquals(0.6f, result.categories.first().share, 0.0001f)
    }

    @Test fun partialAccountStillContributesToSummary() {
        val extra = AccountCoverage(account.copy(id = "b"), listOf(DateRange(first, first)))
        val rows = listOf(debit, debit.copy(id = "2", accountId = "b"))
        val result = SummaryCalculator.calculate(period, rows, listOf(full, extra))
        assertTrue(result.incompleteCoverage)
        assertEquals(202L, result.totalMinor)
    }

    @Test fun adjacentStatementsCoverMonthButOneMissingDayBreaksCoverage() {
        val left = AccountCoverage(account, listOf(DateRange(first, first.plusDays(9))))
        fun summary(offset: Long) = SummaryCalculator.calculate(
            period, emptyList(),
            listOf(full.copy(periods = listOf(DateRange(first.plusDays(offset), period.endInclusive))), left),
        )
        assertFalse(summary(10).incompleteCoverage)
        assertTrue(summary(11).incompleteCoverage)
    }
}

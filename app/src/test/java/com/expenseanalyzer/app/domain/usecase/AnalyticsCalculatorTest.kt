package com.expenseanalyzer.app.domain.usecase

import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.AccountCoverage
import com.expenseanalyzer.app.domain.model.Bank
import com.expenseanalyzer.app.domain.model.CategoryId
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.Operation
import com.expenseanalyzer.app.domain.model.OperationOrigin
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Test

class AnalyticsCalculatorTest {
    private val calculator = AnalyticsCalculator(
        Clock.fixed(Instant.parse("2026-12-11T12:00:00Z"), ZoneOffset.UTC),
    )
    private val alfa = Account("a", Bank.ALFA, "Счёт A")
    private val tbank = Account("t", Bank.TBANK, "Счёт T")
    private val periods = requireNotNull(calculator.comparisonPeriods(YearMonth.of(2026, 11)))
    private val fullCoverage = listOf(alfa, tbank).map {
        AccountCoverage(it, listOf(range("2026-10-01", "2026-11-30")))
    }
    private val current = listOf(
        operation("groceries-nov", alfa, "2026-11-03", -540_000L, CategoryId.GROCERIES),
        operation("cafe-nov", alfa, "2026-11-08", -320_000L, CategoryId.CAFE),
        operation("repair", tbank, "2026-11-17", -230_000L, CategoryId.REPAIR),
        operation("taxi-nov", tbank, "2026-11-15", -170_000L, CategoryId.TAXI),
        operation("transfer-out", alfa, "2026-11-12", -500_000L, CategoryId.TRANSFER, true),
        operation("transfer-in", tbank, "2026-11-12", 500_000L, CategoryId.TRANSFER, true),
        operation("income", alfa, "2026-11-01", 2_000_000L, CategoryId.INCOME),
        operation("refund", alfa, "2026-11-20", 10_000L, CategoryId.GROCERIES),
    )
    private val previous = listOf(
        operation("groceries-oct", alfa, "2026-10-03", -600_000L, CategoryId.GROCERIES),
        operation("cafe-oct", alfa, "2026-10-08", -180_000L, CategoryId.CAFE),
        operation("taxi-oct", tbank, "2026-10-15", -100_000L, CategoryId.TAXI),
    )

    @Test
    fun completedMonthsUseFullCalendarIntervals() {
        check(periods.current == range("2026-11-01", "2026-11-30"))
        check(periods.previous == range("2026-10-01", "2026-10-31"))
    }

    @Test
    fun currentMonthUsesOnlyCompletedDays() {
        val result = requireNotNull(calculator.comparisonPeriods(YearMonth.of(2026, 12)))
        check(result.current == range("2026-12-01", "2026-12-10"))
        check(result.previous == range("2026-11-01", "2026-11-10"))
    }

    @Test
    fun currentMonthIsLimitedByPreviousMonthLength() {
        val normal = requireNotNull(calculator.comparisonPeriods(YearMonth.of(2026, 3), date("2026-03-31")))
        val leap = requireNotNull(calculator.comparisonPeriods(YearMonth.of(2024, 3), date("2024-03-31")))
        check(normal.current.endInclusive == date("2026-03-28"))
        check(normal.previous.endInclusive == date("2026-02-28"))
        check(leap.current.endInclusive == date("2024-03-29"))
        check(leap.previous.endInclusive == date("2024-02-29"))
    }

    @Test
    fun firstDayAndFutureMonthAreUnavailable() {
        check(calculator.comparisonPeriods(YearMonth.of(2026, 12), date("2026-12-01")) == null)
        check(calculator.comparisonPeriods(YearMonth.of(2027, 1)) == null)
    }

    @Test
    fun totalsAndCategoryContributionsMatch() {
        val result = compare()
        val totals = requireNotNull(result.totals)
        check(totals.currentMinor == 1_260_000L)
        check(totals.previousMinor == 880_000L)
        check(totals.deltaMinor == 380_000L)
        check(kotlin.math.abs(requireNotNull(totals.percentChange) - 43.1818181818) < 0.000001)
        check(totals.categories.associate { it.categoryId to it.deltaMinor } == mapOf(
            CategoryId.REPAIR to 230_000L,
            CategoryId.CAFE to 140_000L,
            CategoryId.TAXI to 70_000L,
            CategoryId.GROCERIES to -60_000L,
        ))
        check(totals.categories.sumOf { it.deltaMinor } == totals.deltaMinor)
        check(result.includedAccountIds == setOf("a", "t"))
    }

    @Test
    fun excludingRepairRecalculatesAndKeepsOperationForDetailPanel() {
        val result = compare(excluded = setOf("repair"))
        val totals = requireNotNull(result.totals)
        check(totals.currentMinor == 1_030_000L)
        check(totals.previousMinor == 880_000L)
        check(totals.deltaMinor == 150_000L)
        check(result.excludedOperations.map { it.id } == listOf("repair"))
        check(result.currentExpenses.any { it.id == "repair" })
        check(totals.categories.sumOf { it.deltaMinor } == totals.deltaMinor)
    }

    @Test
    fun previousPeriodExclusionsAndRestorationRecalculateBothTotals() {
        val both = requireNotNull(compare(excluded = setOf("repair", "cafe-oct")).totals)
        check(both.currentMinor == 1_030_000L)
        check(both.previousMinor == 700_000L)
        check(both.deltaMinor == 330_000L)
        val restored = requireNotNull(compare(excluded = setOf("cafe-oct")).totals)
        check(restored.deltaMinor == 560_000L)
        check(requireNotNull(compare().totals).deltaMinor == 380_000L)
    }

    @Test
    fun incomeRefundsAndConfirmedTransfersAreNotExpenses() {
        val result = compare(excluded = setOf("income", "refund", "transfer-out", "unknown"))
        check(result.excludedIds.isEmpty())
        check(result.currentExpenses.map { it.id }.toSet() == setOf("groceries-nov", "cafe-nov", "repair", "taxi-nov"))
        val unconfirmed = operation("unconfirmed", alfa, "2026-11-21", -20_000L, CategoryId.TRANSFER)
        check(requireNotNull(compare(currentRows = current + unconfirmed).totals).currentMinor == 1_280_000L)
    }

    @Test
    fun incompleteAccountIsRemovedFromBothPeriods() {
        val coverage = listOf(fullCoverage.first(), AccountCoverage(tbank, listOf(periods.previous)))
        val result = compare(coverage = coverage)
        val totals = requireNotNull(result.totals)
        check(result.includedAccountIds == setOf("a"))
        check(totals.currentMinor == 860_000L)
        check(totals.previousMinor == 780_000L)
        check(totals.deltaMinor == 80_000L)
        check(result.coverage.single { it.account.id == "t" }.missingCurrent == listOf(periods.current))
        check((result.currentExpenses + result.previousExpenses).all { it.accountId == "a" })
    }

    @Test
    fun coverageUsesUnionAndReportsGaps() {
        val joined = listOf(
            AccountCoverage(alfa, listOf(range("2026-10-01", "2026-11-14"))),
            AccountCoverage(alfa, listOf(range("2026-11-15", "2026-11-30"))),
        )
        check(compare(coverage = joined).includedAccountIds == setOf("a"))
        val gaps = calculator.missingRanges(periods.current, listOf(
            range("2026-11-03", "2026-11-10"), range("2026-11-12", "2026-11-28"),
        ))
        check(gaps == listOf(range("2026-11-01", "2026-11-02"), range("2026-11-11", "2026-11-11"), range("2026-11-29", "2026-11-30")))
    }

    @Test
    fun noComparableAccountsIsNotZeroSpending() {
        val result = compare(coverage = emptyList())
        check(result.totals == null)
        check(result.includedAccountIds.isEmpty())
    }

    @Test
    fun zeroBaselineDoesNotDivideByZero() {
        val empty = requireNotNull(compare(currentRows = emptyList(), previousRows = emptyList()).totals)
        check(empty.currentMinor == 0L && empty.previousMinor == 0L && empty.deltaMinor == 0L)
        check(empty.percentChange == null)
        val nonzero = requireNotNull(compare(previousRows = emptyList()).totals)
        check(nonzero.deltaMinor == 1_260_000L)
        check(nonzero.percentChange == null)
    }

    private fun compare(
        excluded: Set<String> = emptySet(),
        coverage: List<AccountCoverage> = fullCoverage,
        currentRows: List<Operation> = current,
        previousRows: List<Operation> = previous,
    ): AnalyticsResult = calculator.calculate(periods, currentRows, previousRows, coverage, excluded)

    private fun date(value: String): LocalDate = LocalDate.parse(value)

    private fun range(start: String, end: String): DateRange = DateRange(date(start), date(end))

    private fun operation(
        id: String,
        account: Account,
        day: String,
        amount: Long,
        category: CategoryId,
        confirmed: Boolean = false,
    ): Operation = Operation(
        id = id, accountId = account.id, importFileId = null, externalId = id,
        date = date(day), amountMinor = amount, currency = account.currency,
        description = id, sourceCategory = null, categoryId = category,
        origin = OperationOrigin.IMPORTED, isConfirmedTransfer = confirmed,
    )
}

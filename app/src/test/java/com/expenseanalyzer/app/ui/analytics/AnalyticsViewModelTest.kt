package com.expenseanalyzer.app.ui.analytics

import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.AccountCoverage
import com.expenseanalyzer.app.domain.model.Bank
import com.expenseanalyzer.app.domain.model.CategoryId
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.Operation
import com.expenseanalyzer.app.domain.model.OperationOrigin
import com.expenseanalyzer.app.domain.usecase.AnalyticsCalculator
import com.expenseanalyzer.app.domain.usecase.AnalyticsResult
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Test

class AnalyticsViewModelTest {
    private val november = YearMonth.of(2026, 11)
    private val october = november.minusMonths(1)
    private val calculator = AnalyticsCalculator(
        Clock.fixed(Instant.parse("2026-12-11T12:00:00Z"), ZoneOffset.UTC),
    )
    private val periods = requireNotNull(calculator.comparisonPeriods(november))
    private val account = Account("a", Bank.ALFA, "Счёт A")
    private val coverage = listOf(
        AccountCoverage(account, listOf(DateRange(periods.previous.start, periods.current.endInclusive))),
    )
    private val current = listOf(
        operation("repair", "2026-11-17", -230_000L, CategoryId.REPAIR),
        operation("other-nov", "2026-11-08", -1_030_000L, CategoryId.OTHER),
        operation("income", "2026-11-01", 500_000L, CategoryId.INCOME),
        operation("transfer", "2026-11-12", -500_000L, CategoryId.TRANSFER, true),
    )
    private val previous = listOf(
        operation("cafe-oct", "2026-10-08", -180_000L, CategoryId.CAFE),
        operation("other-oct", "2026-10-03", -700_000L, CategoryId.OTHER),
    )
    private val viewModel = AnalyticsViewModel(november)

    @Test
    fun initialSelectionHasRequestedMonthAndNoExclusions() {
        check(viewModel.selection.value.month == november)
        check(viewModel.selection.value.excludedIds.isEmpty())
    }

    @Test
    fun excludingRepairRecalculatesComparison() {
        check(requireNotNull(compare().totals).deltaMinor == 380_000L)
        viewModel.exclude("repair", compare())
        val result = compare()
        val totals = requireNotNull(result.totals)
        check(viewModel.selection.value.excludedIds == setOf("repair"))
        check(totals.currentMinor == 1_030_000L)
        check(totals.previousMinor == 880_000L)
        check(totals.deltaMinor == 150_000L)
        check(result.excludedOperations.map { it.id } == listOf("repair"))
    }

    @Test
    fun excludingPreviousExpenseAndRestoringOnePreservesOtherExclusions() {
        viewModel.exclude("repair", compare())
        viewModel.exclude("cafe-oct", compare())
        check(viewModel.selection.value.excludedIds == setOf("repair", "cafe-oct"))
        check(requireNotNull(compare().totals).deltaMinor == 330_000L)
        viewModel.restore("repair")
        check(viewModel.selection.value.excludedIds == setOf("cafe-oct"))
        check(requireNotNull(compare().totals).deltaMinor == 560_000L)
        viewModel.restore("cafe-oct")
        check(viewModel.selection.value.excludedIds.isEmpty())
        check(requireNotNull(compare().totals).deltaMinor == 380_000L)
    }

    @Test
    fun duplicateExclusionDoesNotChangeSelection() {
        viewModel.exclude("repair", compare())
        viewModel.exclude("repair", compare())
        check(viewModel.selection.value.excludedIds == setOf("repair"))
        check(requireNotNull(compare().totals).deltaMinor == 150_000L)
    }

    @Test
    fun unknownIncomeAndConfirmedTransferCannotBeExcluded() {
        val original = compare()
        for (id in listOf("unknown", "income", "transfer")) {
            viewModel.exclude(id, original)
        }
        check(viewModel.selection.value.excludedIds.isEmpty())
        check(requireNotNull(compare().totals).deltaMinor == 380_000L)
    }

    @Test
    fun noComparableAccountsRejectExclusion() {
        val unavailable = calculator.calculate(periods, current, previous, emptyList())
        check(unavailable.totals == null)
        viewModel.exclude("repair", unavailable)
        check(viewModel.selection.value.excludedIds.isEmpty())
    }

    @Test
    fun restoringUnknownIdDoesNotRemoveOtherExclusions() {
        viewModel.exclude("repair", compare())
        viewModel.restore("unknown")
        check(viewModel.selection.value.excludedIds == setOf("repair"))
    }

    @Test
    fun resetClearsAllExclusionsAndRestoresTotals() {
        viewModel.exclude("repair", compare())
        viewModel.exclude("cafe-oct", compare())
        viewModel.resetExclusions()
        check(viewModel.selection.value.month == november)
        check(viewModel.selection.value.excludedIds.isEmpty())
        check(requireNotNull(compare().totals).deltaMinor == 380_000L)
    }

    @Test
    fun selectingSameMonthKeepsExclusions() {
        viewModel.exclude("repair", compare())
        viewModel.selectMonth(november)
        check(viewModel.selection.value.excludedIds == setOf("repair"))
    }

    @Test
    fun changingMonthClearsExclusionsAndRejectsStaleComparison() {
        viewModel.exclude("repair", compare())
        val stale = compare()
        viewModel.selectMonth(october)
        check(viewModel.selection.value.month == october)
        check(viewModel.selection.value.excludedIds.isEmpty())
        viewModel.exclude("repair", stale)
        check(viewModel.selection.value.excludedIds.isEmpty())
        viewModel.selectMonth(november)
        check(requireNotNull(compare().totals).deltaMinor == 380_000L)
    }

    @Test
    fun newViewModelStartsWithoutExclusions() {
        viewModel.exclude("repair", compare())
        val newViewModel = AnalyticsViewModel(november)
        check(newViewModel.selection.value.excludedIds.isEmpty())
        check(viewModel.selection.value.excludedIds == setOf("repair"))
    }

    private fun compare(): AnalyticsResult = calculator.calculate(
        periods, current, previous, coverage, viewModel.selection.value.excludedIds,
    )

    private fun operation(
        id: String,
        day: String,
        amount: Long,
        category: CategoryId,
        confirmed: Boolean = false,
    ): Operation = Operation(
        id = id, accountId = account.id, importFileId = null, externalId = id,
        date = LocalDate.parse(day), amountMinor = amount, currency = account.currency,
        description = id, sourceCategory = null, categoryId = category,
        origin = OperationOrigin.IMPORTED, isConfirmedTransfer = confirmed,
    )
}

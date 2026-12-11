package com.expenseanalyzer.app.domain.usecase

import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.AccountCoverage
import com.expenseanalyzer.app.domain.model.CategoryId
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.Operation
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

/** Actual inclusive intervals used for a comparison (BR-05). */
data class ComparisonPeriods(val current: DateRange, val previous: DateRange)

data class ComparisonCoverage(
    val account: Account,
    val missingCurrent: List<DateRange>,
    val missingPrevious: List<DateRange>,
) {
    val missingRanges: List<DateRange> get() = missingCurrent + missingPrevious
    val included: Boolean get() = missingCurrent.isEmpty() && missingPrevious.isEmpty()
}

data class CategoryDelta(
    val categoryId: CategoryId,
    val currentMinor: Long,
    val previousMinor: Long,
) {
    val deltaMinor: Long get() = currentMinor - previousMinor
}

data class ComparisonTotals(
    val currentMinor: Long,
    val previousMinor: Long,
    val categories: List<CategoryDelta>,
) {
    val deltaMinor: Long get() = currentMinor - previousMinor
    val percentChange: Double?
        get() = if (previousMinor > 0L) 100.0 * deltaMinor / previousMinor else null
}

/** Eligible expenses include excluded rows so detail panels can still display them. */
data class AnalyticsResult(
    val periods: ComparisonPeriods,
    val coverage: List<ComparisonCoverage>,
    val currentExpenses: List<Operation>,
    val previousExpenses: List<Operation>,
    val excludedIds: Set<String>,
    val totals: ComparisonTotals?,
) {
    val includedAccountIds: Set<String>
        get() = coverage.filter { it.included }.map { it.account.id }.toSet()

    val excludedOperations: List<Operation>
        get() = (currentExpenses + previousExpenses).filter { it.id in excludedIds }
}

/** Pure business logic. Does not depend on Android, Compose or persistence. */
class AnalyticsCalculator(private val clock: Clock = Clock.systemDefaultZone()) {

    fun comparisonPeriods(month: YearMonth, today: LocalDate = LocalDate.now(clock)): ComparisonPeriods? {
        val currentMonth = YearMonth.from(today)
        if (month > currentMonth) return null
        val previous = month.minusMonths(1)
        if (month < currentMonth) {
            return ComparisonPeriods(
                DateRange(month.atDay(1), month.atEndOfMonth()),
                DateRange(previous.atDay(1), previous.atEndOfMonth()),
            )
        }
        val days = minOf(today.dayOfMonth - 1, previous.lengthOfMonth())
        if (days == 0) return null
        return ComparisonPeriods(
            DateRange(month.atDay(1), month.atDay(days)),
            DateRange(previous.atDay(1), previous.atDay(days)),
        )
    }

    fun missingRanges(period: DateRange, coverage: List<DateRange>): List<DateRange> {
        val gaps = mutableListOf<DateRange>()
        var gapStart: LocalDate? = null
        var date = period.start
        while (true) {
            if (coverage.none { date in it }) {
                if (gapStart == null) gapStart = date
            } else {
                gapStart?.let { gaps.add(DateRange(it, date.minusDays(1))) }
                gapStart = null
            }
            if (date == period.endInclusive) break
            date = date.plusDays(1)
        }
        gapStart?.let { gaps.add(DateRange(it, period.endInclusive)) }
        return gaps
    }

    fun calculate(
        periods: ComparisonPeriods,
        currentOperations: List<Operation>,
        previousOperations: List<Operation>,
        coverage: List<AccountCoverage>,
        excludedIds: Set<String> = emptySet(),
    ): AnalyticsResult {
        // Union all coverage intervals belonging to the same account.
        val accountCoverage = coverage.groupBy { it.account.id }.values.map { entries ->
            val ranges = entries.flatMap { it.periods }
            ComparisonCoverage(
                account = entries.first().account,
                missingCurrent = missingRanges(periods.current, ranges),
                missingPrevious = missingRanges(periods.previous, ranges),
            )
        }
        val accounts = accountCoverage.filter { it.included }.map { it.account.id }.toSet()
        val current = eligibleExpenses(currentOperations, periods.current, accounts)
        val previous = eligibleExpenses(previousOperations, periods.previous, accounts)
        val validExcludedIds = (current + previous).map { it.id }.toSet().intersect(excludedIds)

        // No comparable accounts is not the same as zero spending.
        val totals = if (accounts.isEmpty()) null else {
            val currentByCategory = expensesByCategory(current, validExcludedIds)
            val previousByCategory = expensesByCategory(previous, validExcludedIds)
            val categories = (currentByCategory.keys + previousByCategory.keys).map { category ->
                CategoryDelta(
                    category,
                    currentByCategory[category] ?: 0L,
                    previousByCategory[category] ?: 0L,
                )
            }
            // The UI sorts nonzero contributions by magnitude and localized category name.
            ComparisonTotals(currentByCategory.values.sum(), previousByCategory.values.sum(), categories)
        }
        return AnalyticsResult(periods, accountCoverage, current, previous, validExcludedIds, totals)
    }

    private fun eligibleExpenses(
        operations: List<Operation>,
        period: DateRange,
        accounts: Set<String>,
    ): List<Operation> = operations.filter {
        it.accountId in accounts && it.date in period && it.amountMinor < 0L && !it.isConfirmedTransfer
    }

    private fun expensesByCategory(
        operations: List<Operation>,
        excludedIds: Set<String>,
    ): Map<CategoryId, Long> = operations.filterNot { it.id in excludedIds }
        .groupBy { it.categoryId }
        .mapValues { (_, rows) -> rows.sumOf { -it.amountMinor } }
}

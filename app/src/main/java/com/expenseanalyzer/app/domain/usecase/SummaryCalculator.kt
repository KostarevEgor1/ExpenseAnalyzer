package com.expenseanalyzer.app.domain.usecase

import com.expenseanalyzer.app.domain.model.AccountCoverage
import com.expenseanalyzer.app.domain.model.CategoryId
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.Operation

data class SummaryCategory(val id: CategoryId, val amountMinor: Long, val share: Float)

data class SummaryResult(
    val totalMinor: Long,
    val expenseCount: Int,
    val transferCount: Int,
    val categories: List<SummaryCategory>,
    val hasData: Boolean,
    val incompleteCoverage: Boolean,
)

object SummaryCalculator {
    // В сводке участвуют все счета, включая частично покрытые. Исключения аналитики не применяются.
    fun calculate(
        period: DateRange,
        operations: List<Operation>,
        coverage: List<AccountCoverage>,
    ): SummaryResult {
        val records = operations.filter { it.date in period }
        val expenses = records.filter { it.amountMinor < 0 && !it.isConfirmedTransfer }
        val total = expenses.sumOf { -it.amountMinor }
        val categories = expenses.groupBy { it.categoryId }.map { (id, rows) ->
            val amount = rows.sumOf { -it.amountMinor }
            SummaryCategory(id, amount, if (total > 0) (amount.toDouble() / total).toFloat() else 0f)
        }.sortedByDescending { it.amountMinor }

        val ranges = coverage.groupBy { it.account.id }.mapValues { (_, entries) ->
            entries.flatMap { it.periods }
        }
        val overlaps = ranges.values.any { intervals ->
            intervals.any { it.start <= period.endInclusive && it.endInclusive >= period.start }
        }
        val incomplete = ranges.isEmpty() || records.any { it.accountId !in ranges } ||
            ranges.values.any { intervals ->
                var next = period.start.toEpochDay()
                for (interval in intervals.sortedBy { it.start }) {
                    if (interval.start.toEpochDay() > next) break
                    next = maxOf(next, interval.endInclusive.toEpochDay() + 1)
                }
                next <= period.endInclusive.toEpochDay()
            }
        return SummaryResult(
            total, expenses.size, records.count { it.isConfirmedTransfer && it.amountMinor < 0 },
            categories, overlaps || records.isNotEmpty(), incomplete,
        )
    }
}

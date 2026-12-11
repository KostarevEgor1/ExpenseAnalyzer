package com.expenseanalyzer.app.ui.analytics

import androidx.lifecycle.ViewModel
import com.expenseanalyzer.app.domain.usecase.AnalyticsResult
import java.time.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Temporary comparison settings; never written to the expense repository. */
data class AnalyticsSelection(
    val month: YearMonth,
    val excludedIds: Set<String> = emptySet(),
)

/** Retained for the lifetime of the analytics destination (including rotation). */
class AnalyticsViewModel(initialMonth: YearMonth) : ViewModel() {
    private val mutableSelection = MutableStateFlow(AnalyticsSelection(initialMonth))
    val selection: StateFlow<AnalyticsSelection> = mutableSelection.asStateFlow()

    /** Call on the main thread from the screen's navigation events. */
    fun selectMonth(month: YearMonth) {
        if (month != mutableSelection.value.month) {
            mutableSelection.value = AnalyticsSelection(month)
        }
    }

    /** Only eligible expenses from the current comparison may be excluded. */
    fun exclude(operationId: String, result: AnalyticsResult) {
        val current = mutableSelection.value
        if (YearMonth.from(result.periods.current.start) != current.month) return
        if (result.totals == null) return
        val eligible = result.currentExpenses.any { it.id == operationId } ||
                result.previousExpenses.any { it.id == operationId }
        if (!eligible || operationId in current.excludedIds) return
        mutableSelection.value = current.copy(excludedIds = current.excludedIds + operationId)
    }

    fun restore(operationId: String) {
        val current = mutableSelection.value
        if (operationId in current.excludedIds) {
            mutableSelection.value = current.copy(excludedIds = current.excludedIds - operationId)
        }
    }

    fun resetExclusions() {
        val current = mutableSelection.value
        if (current.excludedIds.isNotEmpty()) {
            mutableSelection.value = current.copy(excludedIds = emptySet())
        }
    }
}

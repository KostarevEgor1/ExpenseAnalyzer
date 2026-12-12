package com.expenseanalyzer.app.ui.analytics

import androidx.lifecycle.ViewModel
import com.expenseanalyzer.app.domain.usecase.AnalyticsResult
import java.time.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Временные настройки сравнения не сохраняются в репозитории. */
data class AnalyticsSelection(
    val month: YearMonth,
    val excludedIds: Set<String> = emptySet(),
)

/** Состояние живёт до закрытия экрана аналитики и сохраняется при повороте устройства. */
class AnalyticsViewModel(initialMonth: YearMonth) : ViewModel() {
    private val mutableSelection = MutableStateFlow(AnalyticsSelection(initialMonth))
    val selection: StateFlow<AnalyticsSelection> = mutableSelection.asStateFlow()

    /** Вызывается в главном потоке при навигации. */
    fun selectMonth(month: YearMonth) {
        if (month != mutableSelection.value.month) {
            mutableSelection.value = AnalyticsSelection(month)
        }
    }

    /** Исключать можно только расходы, участвующие в текущем сравнении. */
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

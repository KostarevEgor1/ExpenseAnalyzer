
package com.expenseanalyzer.app.ui.analytics

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expenseanalyzer.app.R
import com.expenseanalyzer.app.data.repository.DemoExpenseRepository
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import com.expenseanalyzer.app.ui.ScreenContent
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun AnalyticsScreen(
    repository: ExpenseRepository,
    selectedMonth: YearMonth = YearMonth.from(
        DemoExpenseRepository.currentPeriod.start
    ),
) {
    val previousMonth = selectedMonth.minusMonths(1)

    val currentPeriod = DateRange(
        selectedMonth.atDay(1),
        selectedMonth.atEndOfMonth()
    )

    val previousPeriod = DateRange(
        previousMonth.atDay(1),
        previousMonth.atEndOfMonth()
    )

    val currentFlow = remember(repository, currentPeriod) {
        repository.observeOperations(currentPeriod)
    }

    val previousFlow = remember(repository, previousPeriod) {
        repository.observeOperations(previousPeriod)
    }

    val current = key(repository, currentPeriod) {
        currentFlow.collectAsStateWithLifecycle(
            initialValue = emptyList()
        ).value
    }

    val previous = key(repository, previousPeriod) {
        previousFlow.collectAsStateWithLifecycle(
            initialValue = emptyList()
        ).value
    }

    ScreenContent {
        Text(
            stringResource(R.string.analytics_title),
            style = MaterialTheme.typography.headlineSmall
        )

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Text(
                    "${monthTitle(selectedMonth)} · операций: ${current.size}"
                )

                Text(
                    "${monthTitle(previousMonth)} · операций: ${previous.size}"
                )
            }
        }

        Text(
            stringResource(R.string.analytics_next_step),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

private fun monthTitle(month: YearMonth): String {
    val locale = Locale.forLanguageTag("ru-RU")
    val formatter = DateTimeFormatter.ofPattern(
        "LLLL yyyy",
        locale
    )

    return month.format(formatter).replaceFirstChar {
        it.titlecase(locale)
    }
}

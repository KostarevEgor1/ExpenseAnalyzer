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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expenseanalyzer.app.R
import com.expenseanalyzer.app.data.repository.DemoExpenseRepository
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import com.expenseanalyzer.app.ui.ScreenContent

@Composable
fun AnalyticsScreen(repository: ExpenseRepository) {
    val currentFlow = remember(repository) {
        repository.observeOperations(DemoExpenseRepository.currentPeriod)
    }
    val previousFlow = remember(repository) {
        repository.observeOperations(DemoExpenseRepository.previousPeriod)
    }
    val current by currentFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val previous by previousFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    ScreenContent {
        Text(stringResource(R.string.analytics_title), style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Text(stringResource(R.string.analytics_current_count, current.size))
                Text(stringResource(R.string.analytics_previous_count, previous.size))
            }
        }
        Text(stringResource(R.string.analytics_next_step), style = MaterialTheme.typography.bodyMedium)
    }
}

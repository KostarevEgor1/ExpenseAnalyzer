package com.expenseanalyzer.app.ui.summary

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
fun SummaryScreen(
    repository: ExpenseRepository,
    openImport: () -> Unit,
    openAnalytics: () -> Unit,
) {
    val operationsFlow = remember(repository) {
        repository.observeOperations(DemoExpenseRepository.currentPeriod)
    }
    val operations by operationsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    ScreenContent {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Text(stringResource(R.string.summary_demo_label), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.summary_operation_counts, operations.size))
            }
        }
        Button(onClick = openAnalytics) {
            Text(stringResource(R.string.summary_open_analytics))
        }
        OutlinedButton(onClick = openImport) {
            Text(stringResource(R.string.summary_open_import))
        }
    }
}

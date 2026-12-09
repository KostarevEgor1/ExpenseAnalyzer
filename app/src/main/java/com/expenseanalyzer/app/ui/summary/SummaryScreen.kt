package com.expenseanalyzer.app.ui.summary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expenseanalyzer.app.R
import com.expenseanalyzer.app.data.repository.DemoExpenseRepository
import com.expenseanalyzer.app.domain.model.AccountCoverage
import com.expenseanalyzer.app.domain.model.Bank
import com.expenseanalyzer.app.domain.model.CategoryId
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.Operation
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import com.expenseanalyzer.app.ui.ScreenContent
import com.expenseanalyzer.app.ui.theme.ExpenseTheme
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine

private data class SummaryData(
    val operations: List<Operation> = emptyList(),
    val coverage: List<AccountCoverage> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false,
)

@Composable
fun SummaryScreen(
    repository: ExpenseRepository,
    openImport: () -> Unit,
    openAnalytics: (YearMonth) -> Unit,
) {
    var selectedMonth by rememberSaveable {
        mutableStateOf(
            YearMonth.from(
                DemoExpenseRepository.currentPeriod.start
            ).toString()
        )
    }

    var retry by remember { mutableStateOf(0) }

    val month = YearMonth.parse(selectedMonth)
    val period = DateRange(
        month.atDay(1),
        month.atEndOfMonth()
    )

    val dataFlow = remember(repository, period, retry) {
        combine(
            repository.observeOperations(period),
            repository.observeCoverage()
        ) { operations, coverage ->
            SummaryData(operations, coverage)
        }.catch {
            emit(SummaryData(error = true))
        }
    }

    val data = key(repository, period, retry) {
        dataFlow.collectAsStateWithLifecycle(
            initialValue = SummaryData(loading = true)
        ).value
    }

    val expenses = data.operations.filter {
        it.amountMinor < 0 && !it.isConfirmedTransfer
    }

    val total = expenses.sumOf { -it.amountMinor }

    val categories = expenses
        .groupBy { it.categoryId }
        .mapValues { (_, operations) ->
            operations.sumOf { -it.amountMinor }
        }
        .toList()
        .sortedByDescending { it.second }

    val transferCount = data.operations.count {
        it.isConfirmedTransfer && it.amountMinor < 0
    }

    val hasCoverage = data.coverage.any { account ->
        account.periods.any {
            it.start <= period.endInclusive &&
                    it.endInclusive >= period.start
        }
    }

    val incompleteCoverage = data.coverage.any { account ->
        !(1..month.lengthOfMonth()).all { day ->
            account.periods.any {
                month.atDay(day) in it
            }
        }
    }

    ScreenContent {

        // Выбор месяца
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MonthArrowButton(
                previous = true,
                onClick = {
                    selectedMonth = month.minusMonths(1).toString()
                }
            )

            Text(
                text = monthTitle(month),
                style = MaterialTheme.typography.titleMedium
            )

            MonthArrowButton(
                previous = false,
                enabled = month < YearMonth.now(),
                onClick = {
                    selectedMonth = month.plusMonths(1).toString()
                }
            )
        }

        when {
            data.loading -> {
                CircularProgressIndicator()
            }

            data.error -> {
                Text(stringResource(R.string.summary_loading_error))

                Button(onClick = { retry++ }) {
                    Text(stringResource(R.string.summary_retry))
                }
            }

            !hasCoverage && data.operations.isEmpty() -> {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            stringResource(R.string.summary_empty_title),
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            stringResource(R.string.summary_empty_description)
                        )

                        Button(onClick = openImport) {
                            Text(stringResource(R.string.summary_import_action))
                        }
                    }
                }
            }

            else -> {

                // Общая сумма расходов
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor =
                            MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            stringResource(R.string.summary_total_expenses),
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            text = formatMoney(total),
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )

                        Text(
                            stringResource(R.string.summary_expense_count, expenses.size),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                // Предупреждение о неполном покрытии
                if (incompleteCoverage || !hasCoverage) {
                    Text(
                        stringResource(R.string.summary_incomplete_coverage),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                // Расходы по категориям
                Text(
                    stringResource(R.string.summary_category_breakdown),
                    style = MaterialTheme.typography.titleLarge
                )

                if (categories.isEmpty()) {
                    Text(stringResource(R.string.summary_no_expenses))
                }

                categories.forEach { (category, amount) ->

                    val share = if (total > 0) {
                        (amount.toDouble() / total).toFloat()
                    } else {
                        0f
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(categoryTitle(category))
                            Text(formatMoney(amount))
                        }

                        LinearProgressIndicator(
                            progress = { share },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = String.format(
                                Locale.forLanguageTag("ru-RU"),
                                stringResource(R.string.summary_category_share),
                                share * 100
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                HorizontalDivider()

                // Загруженные периоды
                Text(
                    stringResource(R.string.summary_loaded_statements),
                    style = MaterialTheme.typography.titleLarge
                )

                data.coverage.forEach { accountCoverage ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                bankTitle(accountCoverage.account.bank),
                                style = MaterialTheme.typography.titleMedium
                            )

                            Text(accountCoverage.account.label)

                            accountCoverage.periods.forEach { range ->
                                val formatter =
                                    DateTimeFormatter.ofPattern("dd.MM.yyyy")

                                Text(
                                    stringResource(
                                        R.string.summary_date_range,
                                        range.start.format(formatter),
                                        range.endInclusive.format(formatter)
                                    ),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                Text(
                    stringResource(R.string.summary_transfer_count, transferCount),
                    style = MaterialTheme.typography.bodyMedium
                )

                Text(
                    stringResource(R.string.summary_expense_note),
                    style = MaterialTheme.typography.bodySmall
                )

                Button(
                    onClick = { openAnalytics(month) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.summary_go_to_analytics))
                }

                OutlinedButton(
                    onClick = openImport,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.summary_import_statements))
                }
            }
        }
    }
}

@Composable
private fun MonthArrowButton(
    previous: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(
        if (previous) R.string.summary_previous_month else R.string.summary_next_month
    )

    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = colors.primaryContainer,
            contentColor = colors.primary,
            disabledContainerColor = colors.onSurface.copy(alpha = 0.12f),
            disabledContentColor = colors.onSurface.copy(alpha = 0.38f)
        )
    ) {
        val arrowColor = LocalContentColor.current

        Canvas(
            modifier = Modifier
                .size(24.dp)
                .semantics { contentDescription = description }
        ) {
            val tipX = size.width * (if (previous) 0.35f else 0.65f)
            val baseX = size.width * (if (previous) 0.65f else 0.35f)
            val tip = Offset(tipX, size.height * 0.5f)
            val strokeWidth = 2.5.dp.toPx()

            drawLine(
                color = arrowColor,
                start = Offset(baseX, size.height * 0.25f),
                end = tip,
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
            drawLine(
                color = arrowColor,
                start = tip,
                end = Offset(baseX, size.height * 0.75f),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun formatMoney(amountMinor: Long): String {
    val formatter = NumberFormat.getNumberInstance(
        Locale.forLanguageTag("ru-RU")
    ).apply {
        minimumFractionDigits = if (amountMinor % 100 == 0L) 0 else 2
        maximumFractionDigits = 2
    }

    return stringResource(
        R.string.summary_money_format,
        formatter.format(BigDecimal.valueOf(amountMinor, 2))
    )
}

private fun monthTitle(month: YearMonth): String {
    val locale = Locale.forLanguageTag("ru-RU")
    val formatter = DateTimeFormatter.ofPattern("LLLL yyyy", locale)

    return month.format(formatter).replaceFirstChar {
        it.titlecase(locale)
    }
}

@Composable
private fun categoryTitle(category: CategoryId): String = stringResource(
    when (category) {
        CategoryId.GROCERIES -> R.string.category_groceries
        CategoryId.CAFE -> R.string.category_cafe
        CategoryId.TAXI -> R.string.category_taxi
        CategoryId.REPAIR -> R.string.category_repair
        CategoryId.TRANSFER -> R.string.category_transfer
        CategoryId.INCOME -> R.string.category_income
        CategoryId.OTHER -> R.string.category_other
    }
)

@Composable
private fun bankTitle(bank: Bank): String = stringResource(
    when (bank) {
        Bank.ALFA -> R.string.bank_alfa
        Bank.TBANK -> R.string.bank_tbank
    }
)

@Preview(
    name = "Summary",
    showBackground = true,
    widthDp = 393,
    heightDp = 852
)
@Composable
private fun SummaryScreenPreview() {
    ExpenseTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            val repository = remember {
                DemoExpenseRepository()
            }

            SummaryScreen(
                repository = repository,
                openImport = {},
                openAnalytics = {}
            )
        }
    }
}

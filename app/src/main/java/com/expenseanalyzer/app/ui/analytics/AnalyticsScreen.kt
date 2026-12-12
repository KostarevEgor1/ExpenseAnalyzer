package com.expenseanalyzer.app.ui.analytics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.expenseanalyzer.app.R
import com.expenseanalyzer.app.domain.model.AccountCoverage
import com.expenseanalyzer.app.domain.model.Bank
import com.expenseanalyzer.app.domain.model.CategoryId
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.Operation
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import com.expenseanalyzer.app.domain.usecase.AnalyticsCalculator
import com.expenseanalyzer.app.domain.usecase.AnalyticsResult
import com.expenseanalyzer.app.domain.usecase.ComparisonPeriods
import com.expenseanalyzer.app.ui.ScreenContent
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine

private data class AnalyticsData(
    val current: List<Operation> = emptyList(),
    val previous: List<Operation> = emptyList(),
    val coverage: List<AccountCoverage> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false,
)

private data class CategoryContribution(val title: String, val delta: Long)

/** Данные и действия для панелей категорий и исключений. */
data class AnalyticsPanelActions(
    val result: AnalyticsResult,
    val onExclude: (String) -> Unit,
    val onRestore: (String) -> Unit,
    val onResetExclusions: () -> Unit,
)

@Composable
fun AnalyticsScreen(
    repository: ExpenseRepository,
    selectedMonth: YearMonth = YearMonth.now(),
    openImport: (() -> Unit)? = null,
    comparisonRequest: Long = 0L,
    panelContent: @Composable (AnalyticsPanelActions) -> Unit = {},
) {
    val factory = remember(selectedMonth) {
        viewModelFactory { initializer { AnalyticsViewModel(selectedMonth) } }
    }
    val analyticsViewModel: AnalyticsViewModel = viewModel(factory = factory)
    val selection by analyticsViewModel.selection.collectAsStateWithLifecycle()

    // При переходе на экран используем месяц, выбранный в навигации.
    // Запоминаем последнее значение, чтобы при повороте экрана сохранить локальный выбор.
    var appliedMonth by rememberSaveable { mutableStateOf(selectedMonth.toString()) }
    // Повторное нажатие «Сравнить» должно вернуть месяц сводки даже после ручного выбора.
    var appliedRequest by rememberSaveable { mutableStateOf(comparisonRequest) }
    LaunchedEffect(selectedMonth, comparisonRequest, analyticsViewModel) {
        if (appliedRequest != comparisonRequest || appliedMonth != selectedMonth.toString()) {
            appliedRequest = comparisonRequest
            analyticsViewModel.selectMonth(selectedMonth)
            appliedMonth = selectedMonth.toString()
        }
    }
    val month = selection.month
    val today = LocalDate.now()
    val calculator = remember { AnalyticsCalculator() }
    val periods = calculator.comparisonPeriods(month, today)

    ScreenContent {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnalyticsMonthButton(previous = true) {
                analyticsViewModel.selectMonth(month.minusMonths(1))
            }
            Text(monthTitle(month), style = MaterialTheme.typography.titleMedium)
            AnalyticsMonthButton(previous = false, enabled = month < YearMonth.from(today)) {
                analyticsViewModel.selectMonth(month.plusMonths(1))
            }
        }
        Text(stringResource(R.string.analytics_title), style = MaterialTheme.typography.headlineSmall)

        if (periods == null) {
            Text(stringResource(R.string.analytics_no_completed_days))
        } else {
            AnalyticsComparison(
                repository = repository,
                calculator = calculator,
                periods = periods,
                openImport = openImport,
                excludedIds = selection.excludedIds,
                analyticsViewModel = analyticsViewModel,
                panelContent = panelContent,
            )
        }
    }
}

@Composable
private fun AnalyticsComparison(
    repository: ExpenseRepository,
    calculator: AnalyticsCalculator,
    periods: ComparisonPeriods,
    openImport: (() -> Unit)?,
    excludedIds: Set<String>,
    analyticsViewModel: AnalyticsViewModel,
    panelContent: @Composable (AnalyticsPanelActions) -> Unit,
) {
    var retry by remember { mutableIntStateOf(0) }
    val dataFlow = remember(repository, periods, retry) {
        combine(
            repository.observeOperations(periods.current),
            repository.observeOperations(periods.previous),
            repository.observeCoverage(),
        ) { current, previous, coverage ->
            AnalyticsData(current, previous, coverage)
        }.catch { emit(AnalyticsData(error = true)) }
    }
    val data = key(repository, periods, retry) {
        dataFlow.collectAsStateWithLifecycle(initialValue = AnalyticsData(loading = true)).value
    }

    when {
        data.loading -> CircularProgressIndicator()
        data.error -> {
            Text(stringResource(R.string.summary_loading_error))
            Button(onClick = { retry++ }) { Text(stringResource(R.string.summary_retry)) }
        }
        else -> {
            val result = remember(calculator, periods, data, excludedIds) {
                calculator.calculate(
                    periods = periods,
                    currentOperations = data.current,
                    previousOperations = data.previous,
                    coverage = data.coverage,
                    excludedIds = excludedIds,
                )
            }
            val totals = result.totals
            val accounts = result.includedAccountIds
            if (totals == null) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.analytics_insufficient_data), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.analytics_coverage_explanation))
                        ImportAction(openImport)
                    }
                }
            } else {
                val currentTotal = totals.currentMinor
                val previousTotal = totals.previousMinor
                val delta = totals.deltaMinor

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PeriodTotal(periods.current, currentTotal)
                        HorizontalDivider()
                        PeriodTotal(periods.previous, previousTotal)
                        HorizontalDivider()
                        Text(stringResource(R.string.analytics_change))
                        Text(
                            money(delta, signed = true),
                            style = MaterialTheme.typography.headlineLarge,
                            color = if (delta > 0) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        val percent = totals.percentChange?.let {
                            String.format(RUSSIAN, "%+.1f%%", it)
                        } ?: stringResource(R.string.analytics_percentage_unavailable)
                        Text(stringResource(R.string.analytics_relative_change, percent))
                    }
                }

                Text(stringResource(R.string.analytics_category_contributions), style = MaterialTheme.typography.titleLarge)
                val contributions = mutableListOf<CategoryContribution>()
                for (category in totals.categories) {
                    if (category.deltaMinor != 0L) {
                        contributions.add(CategoryContribution(categoryTitle(category.categoryId), category.deltaMinor))
                    }
                }
                val sorted = contributions.sortedWith(
                    compareByDescending<CategoryContribution> { abs(it.delta) }.thenBy { it.title },
                )
                val largest = sorted.maxOfOrNull { abs(it.delta) } ?: 0L
                if (sorted.isEmpty()) {
                    Text(stringResource(R.string.analytics_no_category_changes))
                } else {
                    for (contribution in sorted) {
                        val color = if (contribution.delta > 0) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(contribution.title)
                                Text(money(contribution.delta, signed = true), color = color)
                            }
                            LinearProgressIndicator(
                                progress = { if (largest > 0L) (abs(contribution.delta).toDouble() / largest).toFloat() else 0f },
                                modifier = Modifier.fillMaxWidth(),
                                color = color,
                            )
                        }
                    }
                }
                Text(stringResource(R.string.summary_expense_note), style = MaterialTheme.typography.bodySmall)

                ExclusionsSummary(result.excludedIds.size)

                // Передаём панелям детализации состояние и обработчики событий.
                // По умолчанию область детализации остаётся пустой.
                panelContent(
                    AnalyticsPanelActions(
                        result = result,
                        onExclude = { id -> analyticsViewModel.exclude(id, result) },
                        onRestore = analyticsViewModel::restore,
                        onResetExclusions = analyticsViewModel::resetExclusions,
                    ),
                )
            }

            HorizontalDivider()
            Text(stringResource(R.string.analytics_coverage_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.analytics_coverage_count, accounts.size, result.coverage.size))
            Text(periodTitle(periods.current), style = MaterialTheme.typography.bodySmall)
            Text(periodTitle(periods.previous), style = MaterialTheme.typography.bodySmall)
            for (coverage in result.coverage) {
                val missing = coverage.missingRanges
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val bank = stringResource(
                            when (coverage.account.bank) {
                                Bank.ALFA -> R.string.bank_alfa
                                Bank.TBANK -> R.string.bank_tbank
                            },
                        )
                        Text(stringResource(R.string.analytics_account_label, bank, coverage.account.label), style = MaterialTheme.typography.titleMedium)
                        if (missing.isEmpty()) {
                            Text(stringResource(R.string.analytics_account_included), color = MaterialTheme.colorScheme.primary)
                        } else {
                            Text(stringResource(R.string.analytics_account_missing), color = MaterialTheme.colorScheme.error)
                            for (range in missing) Text(periodTitle(range), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (accounts.isNotEmpty() && result.coverage.any { !it.included }) {
                ImportAction(openImport)
            }
        }
    }
}

/** Показываем итоги, даже если вклад каждой категории равен нулю. */
@Composable
private fun ExclusionsSummary(count: Int) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.analytics_excluded_count, count),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(
                    if (count == 0) R.string.analytics_exclusions_empty
                    else R.string.analytics_exclusions_active,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = if (count == 0) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun ImportAction(openImport: (() -> Unit)?) {
    if (openImport != null) {
        Button(onClick = openImport) { Text(stringResource(R.string.summary_import_statements)) }
    } else {
        Text(stringResource(R.string.analytics_import_hint))
    }
}

@Composable
private fun PeriodTotal(period: DateRange, total: Long) {
    Text(monthTitle(YearMonth.from(period.start)), style = MaterialTheme.typography.titleMedium)
    Text(periodTitle(period), style = MaterialTheme.typography.bodySmall)
    Text(money(total), style = MaterialTheme.typography.headlineSmall)
}

@Composable
private fun AnalyticsMonthButton(previous: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(if (previous) R.string.summary_previous_month else R.string.summary_next_month)
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = colors.primaryContainer,
            contentColor = colors.primary,
            disabledContainerColor = colors.onSurface.copy(alpha = 0.12f),
            disabledContentColor = colors.onSurface.copy(alpha = 0.38f),
        ),
    ) {
        val arrowColor = LocalContentColor.current
        Canvas(Modifier.size(24.dp).semantics { contentDescription = description }) {
            val tipX = size.width * (if (previous) 0.35f else 0.65f)
            val baseX = size.width * (if (previous) 0.65f else 0.35f)
            val tip = Offset(tipX, size.height * 0.5f)
            drawLine(color = arrowColor, start = Offset(baseX, size.height * 0.25f), end = tip, strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
            drawLine(color = arrowColor, start = tip, end = Offset(baseX, size.height * 0.75f), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

private val RUSSIAN = Locale.forLanguageTag("ru-RU")

private fun monthTitle(month: YearMonth): String = month
    .format(DateTimeFormatter.ofPattern("LLLL yyyy", RUSSIAN))
    .replaceFirstChar { it.titlecase(RUSSIAN) }

@Composable
private fun periodTitle(period: DateRange): String {
    val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", RUSSIAN)
    return stringResource(R.string.summary_date_range, period.start.format(formatter), period.endInclusive.format(formatter))
}

@Composable
private fun money(amount: Long, signed: Boolean = false): String {
    val formatter = NumberFormat.getNumberInstance(RUSSIAN).apply {
        minimumFractionDigits = if (amount % 100 == 0L) 0 else 2
        maximumFractionDigits = 2
    }
    val value = formatter.format(BigDecimal.valueOf(amount, 2))
    return stringResource(R.string.summary_money_format, if (signed && amount > 0L) "+$value" else value)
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
    },
)

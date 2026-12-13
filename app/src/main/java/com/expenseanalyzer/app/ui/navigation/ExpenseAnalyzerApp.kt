package com.expenseanalyzer.app.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.expenseanalyzer.app.R
import com.expenseanalyzer.app.data.repository.DemoExpenseRepository
import com.expenseanalyzer.app.domain.repository.ExpenseRepository
import com.expenseanalyzer.app.ui.analytics.AnalyticsScreen
import com.expenseanalyzer.app.ui.importscreen.ImportScreen
import com.expenseanalyzer.app.ui.summary.SummaryScreen
import com.expenseanalyzer.app.ui.theme.ExpenseTheme
import java.time.YearMonth

private enum class Destination(
    val route: String,
    @param:StringRes val label: Int,
    val symbol: String,
) {
    SUMMARY("summary", R.string.route_summary, "▤"),
    IMPORT("import", R.string.route_import, "↓"),
    ANALYTICS("analytics", R.string.route_analytics, "↗"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseAnalyzerApp(repository: ExpenseRepository) {
    val navController = rememberNavController()

    var analyticsMonth by rememberSaveable {
        mutableStateOf(
            YearMonth.now().toString()
        )
    }

    var comparisonRequest by rememberSaveable { mutableStateOf(0L) }

    val entry by navController.currentBackStackEntryAsState()

    val currentDestination = Destination.entries.firstOrNull {
        it.route == entry?.destination?.route
    } ?: Destination.SUMMARY

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(currentDestination.label))
                }
            )
        },
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = currentDestination == destination,
                        onClick = {
                            navController.select(destination)
                        },
                        icon = {
                            Text(
                                destination.symbol,
                                Modifier.clearAndSetSemantics {}
                            )
                        },
                        label = {
                            Text(stringResource(destination.label))
                        },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Destination.SUMMARY.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            composable(Destination.SUMMARY.route) {
                SummaryScreen(
                    repository = repository,
                    openImport = {
                        navController.select(Destination.IMPORT)
                    },
                    openAnalytics = { month ->
                        analyticsMonth = month.toString()
                        comparisonRequest++
                        navController.select(Destination.ANALYTICS)
                    },
                )
            }

            composable(Destination.IMPORT.route) {
                ImportScreen(repository = repository, openSummary = { navController.select(Destination.SUMMARY) })
            }

            composable(Destination.ANALYTICS.route) {
                AnalyticsScreen(
                    repository = repository,
                    selectedMonth = YearMonth.parse(analyticsMonth),
                    comparisonRequest = comparisonRequest,
                    openImport = {
                        navController.select(Destination.IMPORT)
                    },
                )
            }
        }
    }
}

private fun NavHostController.select(destination: Destination) {
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

@Preview(
    name = "ExpenseAnalyzer App",
    showBackground = true,
    widthDp = 393,
    heightDp = 852
)
@Composable
private fun ExpenseAnalyzerAppPreview() {
    ExpenseTheme {
        val repository = remember {
            DemoExpenseRepository()
        }

        ExpenseAnalyzerApp(repository = repository)
    }
}

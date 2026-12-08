package com.expenseanalyzer.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.expenseanalyzer.app.data.repository.DemoExpenseRepository
import com.expenseanalyzer.app.ui.navigation.ExpenseAnalyzerApp
import com.expenseanalyzer.app.ui.theme.ExpenseTheme

class MainActivity : ComponentActivity() {
    private val repository = DemoExpenseRepository()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ExpenseTheme {
                ExpenseAnalyzerApp(repository = repository)
            }
        }
    }
}

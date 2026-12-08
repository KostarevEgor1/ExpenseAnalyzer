package com.expenseanalyzer.app.ui.importscreen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.expenseanalyzer.app.R
import com.expenseanalyzer.app.ui.ScreenContent

@Composable
fun ImportScreen() {
    ScreenContent {
        Text(stringResource(R.string.import_files_label), style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Text("alfa_demo.csv")
                Text("tbank_demo.csv")
            }
        }
        Text(stringResource(R.string.import_next_step), style = MaterialTheme.typography.bodyMedium)
    }
}

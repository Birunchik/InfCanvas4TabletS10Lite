package com.infinitecanvas.board.presentation.screen.board

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.infinitecanvas.feature.board.R

@Composable
internal fun FormulaDialog(model: FormulaCollection) {
    val context = LocalContext.current
    LaunchedEffect(model, context) {
        model.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }
    val export = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) {
        it?.let(model::export)
    }
    if (!model.visible) return
    AlertDialog(
        onDismissRequest = model::close,
        title = { Text(stringResource(R.string.formulas)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (model.size > 0) {
                    Text(stringResource(R.string.formula_ink, model.size))
                    OutlinedTextField(
                        value = model.latex,
                        onValueChange = { model.latex = it },
                        enabled = !model.busy,
                        label = { Text(stringResource(R.string.formula_latex)) },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(stringResource(R.string.formula_hint))
                }
                model.count?.let { Text(stringResource(R.string.formula_total, it)) }
                Text(stringResource(R.string.formula_backup), style = MaterialTheme.typography.bodySmall)
                TextButton(
                    enabled = !model.busy && (model.count ?: 0) > 0,
                    onClick = { export.launch("InfCanvas-${System.currentTimeMillis()}.jsonl") }
                ) { Text(stringResource(R.string.formula_export)) }
            }
        },
        confirmButton = {
            if (model.size > 0) {
                TextButton(onClick = model::save, enabled = !model.busy) {
                    Text(stringResource(R.string.formula_save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = model::close, enabled = !model.busy) {
                Text(stringResource(R.string.formula_close))
            }
        }
    )
}

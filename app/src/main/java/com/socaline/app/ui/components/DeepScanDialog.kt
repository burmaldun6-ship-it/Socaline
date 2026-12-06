package com.socaline.app.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.socaline.app.R

/**
 * Диалог согласия на глубокое сканирование ресурсов SoundCloud.
 * Единая точка для всех экранов: правила AGENTS.md — глубокий сканер только по согласию.
 */
@Composable
fun DeepScanDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.search_dialog_title)) },
        text = { Text(stringResource(R.string.search_dialog_text)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.search_scan_start)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.search_cancel)) }
        },
    )
}

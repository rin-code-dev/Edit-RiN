package com.hikariatelier.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@Composable
internal fun WorkRevisionDiffDialog(
    revision: WorkRevision,
    editorText: String,
    codeFontFamily: FontFamily,
    onRestore: () -> Unit,
    onDismiss: () -> Unit,
    textTranslator: (String, Array<out Any?>) -> String
) {
    EditSettingsDialog(
        onDismissRequest = onDismiss,
        title = { Text(textTranslator("変更内容を確認", emptyArray())) },
        text = {
            Column {
                Text(textTranslator("− 現在のコード / + 復元するコード", emptyArray()))
                Text(
                    text = remember(editorText, revision) { revisionDifference(editorText, revision.code) },
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState()),
                    fontFamily = codeFontFamily
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onRestore) {
                Text(textTranslator("復元", emptyArray()))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(textTranslator("キャンセル", emptyArray()))
            }
        }
    )
}

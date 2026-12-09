package com.kpyruy.takt.core.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t

@Composable
fun WorkActionsMenu(expanded: Boolean, onDismiss: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    TaktChoiceMenu(expanded, onDismissRequest = onDismiss) {
        TaktChoiceMenuItem(text = { Text(t(UiKey.TEXT_EDIT)) }, onClick = { onDismiss(); onEdit() })
        TaktChoiceMenuItem(text = { Text(t(UiKey.TEXT_DELETE)) }, onClick = { onDismiss(); onDelete() })
    }
}

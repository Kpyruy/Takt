package com.kpyruy.takt.feature.settings

import com.kpyruy.takt.core.model.UiKey
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import com.kpyruy.takt.core.ui.components.glassSurface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kpyruy.takt.core.ui.i18n.t

@Composable
internal fun UisLoadingOverlay(onCancel: () -> Unit, title: String = UiKey.TEXT_CONNECTING_TO_UIS) {
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    // A modal window dims and blocks the entire activity, including the bottom navigation.
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp).testTag("uis-loading-overlay"),
            contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 320.dp).fillMaxWidth().glassSurface(RoundedCornerShape(28.dp), extendBackdrop = true)
                    .verticalScroll(rememberScrollState()).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val accent = MaterialTheme.colorScheme.primary
                Box(Modifier.size(64.dp).testTag("uis-loading-ring"), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.fillMaxSize(), strokeWidth = 3.dp, trackColor = accent.copy(.16f))
                    Icon(Icons.Outlined.School, null, Modifier.size(28.dp), tint = accent)
                }
                Text(t(title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(50))) {
                    Text(t(UiKey.ACTION_CANCEL))
                }
            }
        }
    }
}

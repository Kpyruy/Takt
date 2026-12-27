package com.kpyruy.takt.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.glassSurface
import com.kpyruy.takt.core.ui.i18n.t

internal enum class DocumentNotice(
    private val messageKey: String,
    private val actionKey: String = UiKey.TEXT_CHECK,
    override val duration: SnackbarDuration = SnackbarDuration.Indefinite,
) : SnackbarVisuals {
    CONNECT(UiKey.TEXT_CONNECT_DOCUMENTS_TAKT_TO_AUTOSAVE_AND_RESTORE_DATA, UiKey.TEXT_CONNECT, SnackbarDuration.Long),
    CONFLICT(UiKey.TEXT_THE_COPY_IN_DOCUMENTS_TAKT_IS_DIFFERENT_FROM_THE_DATA_ON_THE_PHONE),
    ERROR(UiKey.TEXT_FAILED_TO_SYNC_DOCUMENTS_TAKT);

    override val message get() = t(messageKey)
    override val actionLabel get() = t(actionKey)
    override val withDismissAction = true
}

@Composable
internal fun DocumentNoticeCard(data: SnackbarData, notice: DocumentNotice) {
    val colors = MaterialTheme.colorScheme
    // SnackbarHost scales in from 80%. Cover the entire pane even with its initial screen offset.
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 480.dp).fillMaxWidth()
        .glassSurface(RoundedCornerShape(24.dp), extendBackdrop = true).testTag("document-notice").padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.FolderCopy, null, Modifier.size(40.dp).background(colors.primary.copy(.12f),
                CircleShape).padding(9.dp), tint = colors.primary)
            Text(notice.message, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface)
            IconButton(onClick = data::dismiss) {
                Icon(Icons.Outlined.Close, t(UiKey.ACTION_CLOSE), tint = colors.onSurfaceVariant)
            }
        }
        TextButton(onClick = data::performAction, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .glassSurface(CircleShape, colors.primaryContainer, extendBackdrop = true)
            .testTag("document-notice-check")) {
            Text(notice.actionLabel, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(18.dp))
        }
    }
}

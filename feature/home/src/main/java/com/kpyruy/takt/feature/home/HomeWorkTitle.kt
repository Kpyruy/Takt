package com.kpyruy.takt.feature.home

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow

/** Reserve space for the complete code before measuring the single-line title. */
@Composable
internal fun HomeWorkTitle(
    title: String,
    courseCode: String,
    completed: Boolean = false,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    dueLabel: String? = null,
    dueColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    // Reserve fixed gaps for metadata before ellipsizing the title (about 5-7 fewer visible characters).
    // Baseline alignment keeps the deadline exactly level with the title and course code.
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp)) {
        Text(title, Modifier.weight(1f).alignByBaseline(),
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 21.sp), color = titleColor,
            textDecoration = if (completed) TextDecoration.LineThrough else TextDecoration.None,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (courseCode.isNotBlank()) {
            Spacer(Modifier.width(14.dp))
            Text("| $courseCode", Modifier.alignByBaseline(),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, softWrap = false)
        }
        if (!dueLabel.isNullOrBlank()) {
            Spacer(Modifier.width(16.dp))
            Text(dueLabel, Modifier.alignByBaseline(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
                color = dueColor, maxLines = 1, softWrap = false)
        }
    }
}

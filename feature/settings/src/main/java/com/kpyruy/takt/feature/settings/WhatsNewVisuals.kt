package com.kpyruy.takt.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.model.ExamLayout
import com.kpyruy.takt.core.ui.components.EntityIconTile
import com.kpyruy.takt.core.ui.components.ExamDateCard
import com.kpyruy.takt.core.ui.components.ExamRegistrationStatus
import com.kpyruy.takt.core.ui.components.ExamStatusBadge
import com.kpyruy.takt.core.ui.components.GlassSurface
import com.kpyruy.takt.core.ui.i18n.t
import java.time.LocalDateTime

private val sampleExamStart = LocalDateTime.of(2027, 1, 15, 9, 0)

@Composable
internal fun ExamsReleaseVisual() {
    ExamDateCard(start = sampleExamStart, end = sampleExamStart.plusHours(1), room = "T-201",
        form = t(UiKey.UIS_EXAM_WRITTEN), layout = ExamLayout.DATE_TILES, places = "2/25") {
        ExamStatusBadge(Icons.AutoMirrored.Filled.ArrowForward, t(UiKey.UIS_EXAM_REGISTER))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            ExamRegistrationStatus(registered = true, modifier = Modifier.weight(1f))
            GlassSurface(shape = MaterialTheme.shapes.small) {
                Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Outlined.ExitToApp, null, Modifier.size(16.dp))
                    Text(t(UiKey.UIS_EXAM_UNREGISTER), style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f, fill = false))
                }
            }
        }
    }
}

@Composable
internal fun DayOffReleaseVisual() {
    ReleaseVisual(UiKey.TEXT_TODAY) {
        val colors = MaterialTheme.colorScheme
        GlassSurface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, tint = colors.tertiaryContainer) {
            Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                EntityIconTile(colors.tertiary, Modifier.size(28.dp)) { tint ->
                    Icon(Icons.Outlined.Coffee, null, Modifier.size(17.dp), tint)
                }
                Column(Modifier.weight(1f)) {
                    Text(t(UiKey.ACADEMIC_DAY_OFF), style = MaterialTheme.typography.titleSmall)
                    Text(t(UiKey.ACADEMIC_DAY_OFF_NO_REGULAR_CLASSES), style = MaterialTheme.typography.labelSmall)
                }
                Icon(Icons.Outlined.ExpandLess, null, Modifier.size(17.dp))
            }
        }
        CancelledLessonVisual("09:00", UiKey.WHATS_NEW_SAMPLE_MATH)
        CancelledLessonVisual("11:00", UiKey.WHATS_NEW_SAMPLE_PHYSICS)
    }
}

@Composable
private fun CancelledLessonVisual(time: String, title: String) {
    GlassSurface(Modifier.fillMaxWidth().padding(start = 12.dp), shape = MaterialTheme.shapes.small) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(time, style = MaterialTheme.typography.labelSmall)
            Text(t(title), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                textDecoration = TextDecoration.LineThrough)
            Text(t(UiKey.TEXT_CANCELLED), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TaskReleaseVisual() {
    ReleaseVisual(UiKey.TEXT_UPCOMING_WORK) {
        Text(t(UiKey.TEXT_AWAITING_GRADE), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        GlassSurface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
            Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                EntityIconTile(MaterialTheme.colorScheme.primary, Modifier.size(28.dp)) { tint ->
                    Icon(Icons.Outlined.Edit, null, Modifier.size(15.dp), tint)
                }
                Column(Modifier.weight(1f)) {
                    Text(t(UiKey.WHATS_NEW_SAMPLE_TASK), style = MaterialTheme.typography.titleSmall)
                    Text(t(UiKey.WHATS_NEW_SAMPLE_PHYSICS), style = MaterialTheme.typography.labelSmall)
                }
                Icon(Icons.Outlined.MoreHoriz, null, Modifier.size(17.dp))
            }
        }
        GlassSurface(Modifier.align(Alignment.End).fillMaxWidth(.77f), shape = MaterialTheme.shapes.small,
            tint = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t(UiKey.TEXT_EDIT), style = MaterialTheme.typography.labelMedium)
                HorizontalDivider()
                Text(t(UiKey.TEXT_DELETE), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
internal fun RestoreReleaseVisual() {
    ReleaseVisual(UiKey.TEXT_RESTORE) {
        RestoreChoiceVisual(UiKey.TEXT_SUBJECTS, 5, 6)
        RestoreChoiceVisual(UiKey.TEXT_SCHEDULE_TIMETABLE, 8, 10)
        RestoreChoiceVisual(UiKey.TEXT_APPEARANCE, 1, 1)
    }
}

@Composable
private fun RestoreChoiceVisual(title: String, localCount: Int, backupCount: Int) {
    val selected = localCount != backupCount
    GlassSurface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (selected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, null,
                Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(t(title), style = MaterialTheme.typography.labelMedium)
                if (selected) Text("${t(UiKey.TEXT_PHONE)} $localCount · ${t(UiKey.TEXT_FILE)} $backupCount",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ReleaseVisual(title: String, content: @Composable ColumnScope.() -> Unit) {
    GlassSurface(Modifier.fillMaxSize(), shape = MaterialTheme.shapes.large,
        tint = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
            Text(t(title), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

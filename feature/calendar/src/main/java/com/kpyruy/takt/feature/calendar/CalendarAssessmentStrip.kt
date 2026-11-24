package com.kpyruy.takt.feature.calendar

import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.kpyruy.takt.core.ui.components.TaktSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.GradeItem
import com.kpyruy.takt.core.model.GradeItemType
import com.kpyruy.takt.core.ui.theme.taktSubjectColor

@Composable
internal fun CalendarAssessmentStrip(item: GradeItem, courseTitle: String, onClick: () -> Unit) {
    val icon = when (item.type) {
        GradeItemType.TEST, GradeItemType.MIDTERM -> Icons.Outlined.Quiz
        GradeItemType.EXAM -> Icons.Outlined.School
        else -> Icons.Outlined.Assignment
    }
    CalendarWorkStrip(item.courseId, "calendar-assessment-${item.id}", item.title,
        "${t(item.type.label)} · $courseTitle", icon,
        if (item.completed) "${item.earnedPoints.pointLabel()}/${item.maxPoints.pointLabel()}"
        else t(uiMessage(UiKey.FORMAT_UP_TO_VALUE_PTS, item.maxPoints.pointLabel())), onClick)
}

@Composable
internal fun CalendarExamStrip(exam: CalendarExam, courseTitle: String, onClick: () -> Unit) {
    val time = exam.start?.let { start -> exam.end?.let { "$start–$it" } ?: start.toString() }
    CalendarWorkStrip(exam.courseId, "calendar-exam-${exam.id}", courseTitle,
        listOfNotNull(t(UiKey.TEXT_EXAM), time, exam.room).joinToString(" · "),
        Icons.Outlined.School, null, onClick)
}

@Composable
private fun CalendarWorkStrip(
    courseId: String,
    tag: String,
    title: String,
    subtitle: String,
    icon: ImageVector,
    trailing: String?,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        shape = RoundedCornerShape(13.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Icon(icon, contentDescription = null, tint = taktSubjectColor(courseId))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun Double.pointLabel(): String = if (this % 1.0 == 0.0) toInt().toString() else toString()

package com.kpyruy.takt.feature.home

import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kpyruy.takt.core.model.StudyTask
import com.kpyruy.takt.core.ui.components.SwipeCompletionBox
import com.kpyruy.takt.core.ui.components.EntityIconTile
import com.kpyruy.takt.core.ui.components.WorkRequirementIcons
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun HomeTaskRow(task: StudyTask, courseCode: String, onCompletedChange: (Boolean) -> Unit) {
    val today = LocalDate.now()
    val due = task.dueDate?.let { when (it) {
        today -> t(UiKey.TEXT_TODAY)
        today.plusDays(1) -> t(UiKey.TEXT_TOMORROW_456A73BB)
        else -> it.format(DateTimeFormatter.ofPattern("dd.MM"))
    } }
    val overdue = !task.completed && task.dueDate?.isBefore(today) == true
    val shape = RoundedCornerShape(20.dp)
    val colors = MaterialTheme.colorScheme
    // One uniform translucent pane: no stacked glass sheen behind the title.
    val cardFill = if (overdue) colors.errorContainer.copy(alpha = .84f)
        else colors.surface.copy(alpha = .68f)
    SwipeCompletionBox(completed = task.completed, onCompletedChange = onCompletedChange) {
        Row(Modifier.fillMaxWidth().testTag("home-task-${task.id}").animateContentSize()
            .clip(shape).background(cardFill, shape)
            .border(1.dp, colors.outlineVariant.copy(alpha = .62f), shape)
            .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            EntityIconTile(com.kpyruy.takt.core.ui.theme.taktSubjectColor(task.courseId), Modifier.size(46.dp)) { foreground ->
                IconToggleButton(checked = task.completed, onCheckedChange = onCompletedChange,
                    modifier = Modifier.size(46.dp)) {
                    Icon(if (task.completed) Icons.Outlined.CheckCircle else Icons.Outlined.Assignment,
                        task.title, tint = foreground, modifier = Modifier.size(27.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                HomeWorkTitle(task.title, courseCode, completed = task.completed,
                    titleColor = if (overdue) colors.error else colors.onSurface,
                    dueLabel = due, dueColor = if (overdue) colors.error else colors.onSurfaceVariant)
                WorkRequirementIcons(
                    requiredForExam = task.requiredForExam,
                    minimumPointsForExam = task.minimumPointsForExam,
                    admissionWarning = task.completed && !task.meetsAdmissionRequirement,
                    tagPrefix = "home-task-${task.id}",
                )
                task.maxPoints?.let { maximum ->
                    Row(Modifier.fillMaxWidth().padding(end = 8.dp), horizontalArrangement = Arrangement.End) {
                        Text(
                            if (task.earnedPoints != null)
                                t(uiMessage(UiKey.FORMAT_VALUE_VALUE_PTS, task.earnedPoints?.pointText(), maximum.pointText()))
                            else t(uiMessage(UiKey.FORMAT_UP_TO_VALUE_PTS, maximum.pointText())),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
                            color = colors.primary,
                        )
                    }
                }
            }
        }
    }
}

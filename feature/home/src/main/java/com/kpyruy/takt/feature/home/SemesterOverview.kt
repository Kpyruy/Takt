package com.kpyruy.takt.feature.home

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.*
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.SectionCard
import com.kpyruy.takt.core.ui.i18n.*
import com.kpyruy.takt.core.ui.motion.TaktMotion
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
internal fun SemesterOverview(report: SemesterReport) {
    val colors = MaterialTheme.colorScheme
    val totals = report.lessons
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(880, easing = TaktMotion.StandardEasing)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("report-overview"),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard {
            Text(t(UiKey.REPORT_ATTENDANCE), style = MaterialTheme.typography.titleLarge)
            if (totals.total == 0) Text(t(UiKey.REPORT_EMPTY), style = MaterialTheme.typography.bodyMedium)
            else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.size(94.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
                            val stroke = Stroke(9.dp.toPx(), cap = StrokeCap.Round)
                            drawCircle(colors.primary.copy(.12f), style = stroke)
                            val rate = totals.attendance ?: return@Canvas
                            drawArc(colors.primary, -90f, rate.toFloat() * 3.6f * reveal.value, false, style = stroke)
                        }
                        Text(totals.attendance?.let { "${it.roundToInt()}%" } ?: "—",
                            style = MaterialTheme.typography.titleLarge, color = colors.primary)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        ReportLine(t(UiKey.REPORT_LESSON_COUNT), totals.total.toString())
                        ReportLine(t(UiKey.REPORT_ATTENDED), totals.attended.toString())
                        ReportLine(t(UiKey.TEXT_ABSENT), totals.missed.toString())
                        ReportLine(t(UiKey.TEXT_CANCELLED), totals.cancelled.toString())
                    }
                }
                HorizontalDivider(color = colors.outlineVariant)
                LessonHours(totals)
            }
        }
        if (report.weeks.isNotEmpty()) SectionCard {
            Text(t(UiKey.REPORT_WEEKS), style = MaterialTheme.typography.titleMedium)
            WeekGraph(report.weeks) { reveal.value }
        }
        SectionCard {
            Text(t(UiKey.REPORT_RESULTS), style = MaterialTheme.typography.titleLarge)
            ReportLine(t(UiKey.UIS_PLAN_PASSED), "${report.passed} / ${report.subjects.size}")
            ReportLine(t(UiKey.BACKUP_STUDY_EARNED_CREDITS), "${report.credits} / ${report.totalCredits}")
            if (report.average != null) ReportLine(t(UiKey.REPORT_AVERAGE), report.averageText())
            if (report.early.isNotEmpty()) ReportLine(t(UiKey.REPORT_EARLY), report.early.size.toString())
            if (report.retries.isNotEmpty()) ReportLine(t(UiKey.REPORT_RETRIES), report.retries.size.toString())
            val format = DateTimeFormatter.ofPattern("d MMM", TaktI18n.locale)
            val badge = 44.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            for (subject in report.subjects) {
                HorizontalDivider(color = colors.outlineVariant.copy(.55f))
                val details = listOfNotNull(
                    if (subject.exam) t(UiKey.TEXT_EXAM) else null,
                    subject.date?.format(format),
                    subject.examDay?.let { tf(UiKey.REPORT_EXAM_DAY, it) },
                    subject.attempts?.let { tf(UiKey.UIS_EXAM_ATTEMPT_NUMBER, it) },
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(subject.course.title, style = MaterialTheme.typography.titleMedium)
                        if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
                    Box(Modifier.size(badge).background(colors.primary.copy(.1f), RoundedCornerShape(12.dp))
                        .testTag("report-grade-${subject.course.id}"), contentAlignment = Alignment.Center) {
                        Text(subject.grade?.name ?: if (subject.passed) "✓" else "—", Modifier.semantics {
                            if (subject.grade == null) contentDescription = t(if (subject.passed) UiKey.TEXT_PASSED else UiKey.REPORT_PENDING)
                        }, style = MaterialTheme.typography.titleMedium, color = if (subject.passed) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun LessonHours(totals: LessonTotals) {
    ReportLine(t(UiKey.REPORT_SCHEDULED), formatDurationMinutes(totals.minutes))
    ReportLine(t(UiKey.REPORT_ATTENDED), formatDurationMinutes(totals.attendedMinutes))
    ReportLine(t(UiKey.TEXT_ABSENT), formatDurationMinutes(totals.missedMinutes))
    ReportLine(t(UiKey.TEXT_CANCELLED), formatDurationMinutes(totals.cancelledMinutes))
}

@Composable
private fun WeekGraph(weeks: List<LessonTotals>, reveal: () -> Float) {
    val colors = MaterialTheme.colorScheme
    val peak = weeks.maxOf { it.total }.coerceAtLeast(1)
    var selected by rememberSaveable(weeks.size) { mutableIntStateOf(-1) }
    val weekLabel = t(UiKey.TEXT_WEEK)
    val barColors = listOf(colors.primary, colors.error, colors.tertiary)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = (maxWidth / weeks.size).coerceIn(24.dp, 50.dp)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            weeks.forEachIndexed { index, week ->
                val active = selected == index
                Column(Modifier.width(width).clip(RoundedCornerShape(8.dp))
                    .background(colors.primary.copy(if (active) .14f else 0f))
                    .clickable { selected = if (active) -1 else index }.testTag("report-week-$index")
                    .semantics { contentDescription = "$weekLabel ${index + 1}"; this.selected = active }
                    .padding(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val counts = listOf(week.attended, week.missed, week.cancelled)
                    val outline = remember { Path() }
                    Canvas(Modifier.fillMaxWidth().height(64.dp).testTag("report-bar-$index")) {
                        val fraction = (reveal() * 1.65f - .65f * index / weeks.size).coerceIn(0f, 1f)
                        val unit = size.height * fraction / peak
                        val top = size.height - week.total * unit
                        if (top >= size.height) return@Canvas
                        outline.reset()
                        outline.addRoundRect(RoundRect(0f, top, size.width, size.height, CornerRadius(5.dp.toPx())))
                        clipPath(outline) {
                            var y = size.height
                            counts.forEachIndexed { i, count ->
                                val height = unit * count
                                y -= height
                                drawRect(barColors[i], Offset(0f, y), Size(size.width, height))
                            }
                        }
                    }
                    Text((index + 1).toString(), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    Column(Modifier.animateContentSize(TaktMotion.standard()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val week = weeks.getOrNull(selected)
        if (week == null) Text(t(UiKey.REPORT_WEEK_HINT), style = MaterialTheme.typography.bodySmall)
        else {
            ReportLine("$weekLabel ${selected + 1}", "${t(UiKey.REPORT_LESSON_COUNT)} · ${week.total}")
            LessonHours(week)
        }
    }
}

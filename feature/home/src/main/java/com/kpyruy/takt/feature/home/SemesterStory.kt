package com.kpyruy.takt.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.SemesterReport
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.*
import com.kpyruy.takt.core.ui.motion.TaktMotion
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

@Composable
internal fun SemesterStory(report: SemesterReport, onCard: () -> Unit) {
    val pager = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val chapter = pager.currentPage
    val accent = Color(0xFFE6E2FF)
    val lessons = report.lessons
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF393564), Color(0xFF161733))))
            .padding(16.dp).testTag("report-story"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { i ->
                    LinearProgressIndicator(progress = { (pager.currentPage + pager.currentPageOffsetFraction + 1 - i).coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f).height(4.dp), color = accent, trackColor = accent.copy(.22f),
                        gapSize = 0.dp, drawStopIndicator = {})
                }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), pageSpacing = 16.dp) { index ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("report-chapter-$index"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SemesterArt(orbit = index == 2, night = index == 1, modifier = Modifier.fillMaxWidth().aspectRatio(1.7f).graphicsLayer {
                        val offset = pager.currentPage - index + pager.currentPageOffsetFraction
                        translationX = size.width * .18f * offset
                        scaleX = 1f - .12f * offset.absoluteValue
                        scaleY = scaleX
                    })
                    Column(Modifier.graphicsLayer {
                        val distance = (pager.currentPage - index + pager.currentPageOffsetFraction).absoluteValue
                        translationY = 62.dp.toPx() * distance
                        alpha = (1f - distance).coerceIn(0f, 1f)
                    }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(tf(UiKey.REPORT_STORY_PAGE, index + 1), color = accent, style = MaterialTheme.typography.labelLarge)
                        when (index) {
                            0 -> {
                                Text(t(UiKey.REPORT_TIME), style = MaterialTheme.typography.titleLarge)
                                if (lessons.total == 0) Text(t(UiKey.REPORT_EMPTY)) else {
                                    Text(formatDurationMinutes(lessons.attendedMinutes), style = MaterialTheme.typography.displaySmall)
                                    ReportLine(t(UiKey.REPORT_SCHEDULED), formatDurationMinutes(lessons.minutes))
                                    Text(t(UiKey.REPORT_NOTE), color = accent, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            1 -> {
                                Text(t(if (lessons.total == 0) UiKey.REPORT_RESULTS else UiKey.REPORT_BREAK), style = MaterialTheme.typography.titleLarge)
                                if (lessons.total == 0) {
                                    Text("${report.credits} / ${report.totalCredits}", style = MaterialTheme.typography.displaySmall)
                                    Text(t(UiKey.BACKUP_STUDY_EARNED_CREDITS))
                                } else {
                                    Text(formatDurationMinutes(lessons.missedMinutes + lessons.cancelledMinutes),
                                        style = MaterialTheme.typography.displaySmall)
                                    ReportLine(t(UiKey.TEXT_ABSENT), "${lessons.missed} · ${formatDurationMinutes(lessons.missedMinutes)}")
                                    ReportLine(t(UiKey.TEXT_CANCELLED), "${lessons.cancelled} · ${formatDurationMinutes(lessons.cancelledMinutes)}")
                                }
                            }
                            else -> {
                                Text(t(UiKey.UIS_PLAN_PASSED), style = MaterialTheme.typography.titleLarge)
                                Text("${report.passed} / ${report.subjects.size}", style = MaterialTheme.typography.displaySmall)
                                ReportLine(t(UiKey.BACKUP_STUDY_EARNED_CREDITS), "${report.credits} / ${report.totalCredits}")
                                if (report.average != null) ReportLine(t(UiKey.REPORT_AVERAGE), report.averageText())
                                val first = report.exams.filter { it.passed && it.attempts == 1 }
                                for ((key, subjects) in listOf(UiKey.REPORT_EARLY to report.early,
                                    UiKey.REPORT_FIRST to first, UiKey.REPORT_RETRIES to report.retries)) {
                                    if (subjects.isNotEmpty()) {
                                        Text(t(key), color = accent, style = MaterialTheme.typography.titleMedium)
                                        Text(subjects.joinToString { it.course.title }, style = MaterialTheme.typography.bodyLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            fun advance(by: Int) {
                scope.launch { pager.animateScrollToPage((chapter + by).coerceIn(0, 2), animationSpec = TaktMotion.emphasized()) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedIconButton({ advance(-1) }, enabled = chapter > 0, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, t(UiKey.ACTION_BACK), tint = accent.copy(if (chapter > 0) 1f else .3f))
                }
                Button({ if (chapter == 2) onCard() else advance(1) }, enabled = !pager.isScrollInProgress,
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("report-next"), shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color(0xFF1F1E44),
                        disabledContainerColor = accent, disabledContentColor = Color(0xFF1F1E44))) {
                    Text(t(if (chapter == 2) UiKey.REPORT_VIEW_CARD else UiKey.TEXT_NEXT))
                    Spacer(Modifier.width(10.dp))
                    Icon(if (chapter == 2) Icons.Outlined.AutoAwesome else Icons.AutoMirrored.Outlined.ArrowForward, null)
                }
            }
        }
    }
}

package com.kpyruy.takt.feature.home

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.kpyruy.takt.core.data.SemesterReport
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.SemesterStoryScene
import com.kpyruy.takt.core.ui.i18n.*
import com.kpyruy.takt.core.ui.motion.TaktMotion
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

@Composable
internal fun SemesterStory(report: SemesterReport, style: Int, onCard: () -> Unit) {
    val pager = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val chapter = pager.currentPage
    val accent = semesterMetals[style % 4]
    val orbit = style / 4 == 0
    val ink = if (orbit) Color(0xFF080E20) else Color(0xFF19152E)
    val sky = lerp(ink, accent, .13f)
    val shape = RoundedCornerShape(28.dp)
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(650, easing = TaktMotion.StandardEasing)) }
    val drift = rememberInfiniteTransition(label = "story").animateFloat(
        0f, 1f, infiniteRepeatable(tween(16000, easing = LinearEasing)), label = "sky"
    )
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxSize().clip(shape).background(Brush.verticalGradient(0f to ink, .5f to ink, 1f to sky))
            .border(1.dp, accent.copy(.24f), shape).testTag("report-story")) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(pager.pageCount) { i ->
                    LinearProgressIndicator(progress = { (pager.currentPage + pager.currentPageOffsetFraction + 1 - i).coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f).height(4.dp), color = accent, trackColor = accent.copy(.22f),
                        gapSize = 0.dp, drawStopIndicator = {})
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val artHeight = minOf(maxWidth * .6f, (maxHeight * .48f).coerceIn(128.dp, 300.dp))
                HorizontalPager(pager, Modifier.fillMaxSize()) { index ->
                    fun offset() = pager.currentPage - index + pager.currentPageOffsetFraction
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("report-chapter-$index"),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        SemesterStoryScene(index, orbit, accent, ink, drift, Modifier.fillMaxWidth().height(artHeight)
                            .graphicsLayer {
                                translationX = size.width * .28f * offset()
                                scaleX = 1.12f - .12f * reveal.value + .14f * offset().absoluteValue
                                scaleY = scaleX
                                alpha = (1f - offset().absoluteValue).coerceIn(0f, 1f)
                            })
                        Column(Modifier.widthIn(max = 500.dp).fillMaxWidth().padding(horizontal = 18.dp)
                            .graphicsLayer {
                                val progress = reveal.value * (1f - offset().absoluteValue).coerceIn(0f, 1f)
                                translationY = 36.dp.toPx() * (1f - progress)
                                alpha = progress
                            }, horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            StoryChapter(report, index, accent)
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
            }
            fun advance(by: Int) {
                scope.launch { pager.animateScrollToPage((chapter + by).coerceIn(0, 2), animationSpec = TaktMotion.emphasized()) }
            }
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledIconButton({ advance(-1) }, enabled = chapter > 0 && !pager.isScrollInProgress,
                    modifier = Modifier.size(50.dp), colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = accent.copy(.14f), contentColor = accent,
                        disabledContainerColor = accent.copy(.07f), disabledContentColor = accent.copy(.38f))) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, t(UiKey.ACTION_BACK))
                }
                Button({ if (chapter == 2) onCard() else advance(1) }, enabled = !pager.isScrollInProgress,
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("report-next"), shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = ink,
                        disabledContainerColor = accent, disabledContentColor = ink)) {
                    Text(t(if (chapter == 2) UiKey.REPORT_VIEW_CARD else UiKey.TEXT_NEXT),
                        Modifier.weight(1f, fill = false), textAlign = TextAlign.Center)
                    Spacer(Modifier.width(10.dp))
                    Icon(if (chapter == 2) Icons.Outlined.AutoAwesome else Icons.AutoMirrored.Outlined.ArrowForward, null)
                }
            }
        }
    }
}

@Composable
private fun StoryChapter(report: SemesterReport, index: Int, accent: Color) {
    val lessons = report.lessons
    val empty = lessons.total == 0
    val credits = "${report.credits} / ${report.totalCredits}"
    val title = when (index) {
        0 -> UiKey.REPORT_TIME
        1 -> if (empty) UiKey.REPORT_RESULTS else UiKey.REPORT_BREAK
        else -> UiKey.UIS_PLAN_PASSED
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(Modifier.width(24.dp), color = accent.copy(.5f))
        Text(tf(UiKey.REPORT_STORY_PAGE, index + 1), color = accent, style = MaterialTheme.typography.labelMedium,
            letterSpacing = 1.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
        HorizontalDivider(Modifier.width(24.dp), color = accent.copy(.5f))
    }
    Text(t(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    if (index == 0 && empty) {
        Text(t(UiKey.REPORT_EMPTY), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        return
    }
    val value = when (index) {
        0 -> formatDurationMinutes(lessons.attendedMinutes)
        1 -> if (empty) credits else formatDurationMinutes(lessons.missedMinutes + lessons.cancelledMinutes)
        else -> "${report.passed} / ${report.subjects.size}"
    }
    val metric = buildAnnotatedString {
        append(value)
        val unit = SpanStyle(fontSize = .56.em, fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
        value.forEachIndexed { i, char -> if (!char.isDigit()) addStyle(unit, i, i + 1) }
    }
    Text(metric, style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Bold,
        letterSpacing = (-1.6).sp, brush = Brush.linearGradient(listOf(Color.White, accent))), textAlign = TextAlign.Center)
    Spacer(Modifier.height(2.dp))
    Column(Modifier.fillMaxWidth().background(accent.copy(.08f), RoundedCornerShape(18.dp))
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (index) {
            0 -> ReportLine(t(UiKey.REPORT_SCHEDULED), formatDurationMinutes(lessons.minutes))
            1 -> if (empty) {
                Text(t(UiKey.BACKUP_STUDY_EARNED_CREDITS), Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            } else {
                ReportLine(t(UiKey.TEXT_ABSENT), "${lessons.missed} · ${formatDurationMinutes(lessons.missedMinutes)}")
                ReportLine(t(UiKey.TEXT_CANCELLED), "${lessons.cancelled} · ${formatDurationMinutes(lessons.cancelledMinutes)}")
            }
            else -> {
                ReportLine(t(UiKey.BACKUP_STUDY_EARNED_CREDITS), credits)
                if (report.average != null) ReportLine(t(UiKey.REPORT_AVERAGE), report.averageText())
                val first = report.exams.filter { it.passed && it.attempts == 1 }
                for ((key, subjects) in listOf(UiKey.REPORT_EARLY to report.early,
                    UiKey.REPORT_FIRST to first, UiKey.REPORT_RETRIES to report.retries)) {
                    if (subjects.isNotEmpty()) {
                        HorizontalDivider(color = accent.copy(.2f))
                        Text(t(key), color = accent, style = MaterialTheme.typography.titleMedium)
                        Text(subjects.joinToString { it.course.title }, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

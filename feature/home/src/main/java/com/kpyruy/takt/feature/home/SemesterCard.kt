package com.kpyruy.takt.feature.home

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.*
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.SemesterArt
import com.kpyruy.takt.core.ui.components.TaktSegmentedTabs
import com.kpyruy.takt.core.ui.i18n.*
import com.kpyruy.takt.core.ui.motion.TaktMotion
import kotlin.math.roundToInt

internal val semesterCardShape = CutCornerShape(20.dp)

@Composable
internal fun SemesterCard(report: SemesterReport, style: Int, onStyleChange: (Int) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("report-card"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        InteractiveCard(report, style)
        OutlinedButton({ editing = !editing }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("report-design")) {
            Icon(if (editing) Icons.Outlined.Check else Icons.Outlined.Palette, null)
            Spacer(Modifier.width(8.dp))
            Text(t(if (editing) UiKey.TEXT_DONE else UiKey.REPORT_DESIGN))
        }
        AnimatedVisibility(editing) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TaktSegmentedTabs(listOf(t(UiKey.REPORT_ORBIT), t(UiKey.REPORT_HORIZON)), style / 4,
                    { onStyleChange(it * 4 + style % 4) }, tabTag = { "report-art-$it" }, segmentCornerRadius = 16.dp)
                Row(Modifier.padding(top = 8.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    semesterMetals.forEachIndexed { index, metal ->
                        val label = tf(UiKey.REPORT_COLOR, index + 1)
                        Box(Modifier.size(48.dp).clip(CircleShape).background(metal).testTag("report-color-$index")
                            .semantics { contentDescription = label }.selectable(style % 4 == index, role = Role.RadioButton) {
                                onStyleChange(style / 4 * 4 + index)
                            }, contentAlignment = Alignment.Center) {
                            if (style % 4 == index) Icon(Icons.Outlined.Check, null, tint = Color.Black)
                        }
                    }
                }
            }
        }
        SemesterCardExport(report, style)
        Text(t(if (report.rarity == null) UiKey.REPORT_LOCKED else UiKey.REPORT_RARITY_HINT),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun InteractiveCard(report: SemesterReport, style: Int) {
    val color by animateColorAsState(semesterMetals[style % 4], TaktMotion.emphasized(), label = "card-metal")
    val reveal = remember { Animatable(0f) }
    val shine = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(650, easing = TaktMotion.StandardEasing)) }
    LaunchedEffect(style) {
        shine.snapTo(0f)
        shine.animateTo(1f, tween(1050, easing = LinearEasing))
    }
    var touch by remember { mutableStateOf<Offset?>(null) }
    val tilt = animateOffsetAsState(touch ?: Offset.Zero,
        spring(dampingRatio = 1f, stiffness = if (touch == null) 210f else 950f,
            visibilityThreshold = Offset(.001f, .001f)), label = "card-tilt")
    val light = animateFloatAsState(if (touch == null) 0f else 1f, TaktMotion.standard(), label = "card-light")
    SemesterCardFace(report, style, color, Modifier.widthIn(max = 410.dp).fillMaxWidth().testTag("report-card-face")
        .pointerInput(Unit) {
            // Observe without consuming. The scroll container owns vertical drags.
            awaitEachGesture {
                var finger = awaitFirstDown(requireUnconsumed = false)
                try {
                    while (finger.pressed) {
                        val point = finger.position
                        touch = Offset((2f * point.x / size.width - 1f).coerceIn(-1f, 1f),
                            (2f * point.y / size.height - 1f).coerceIn(-1f, 1f))
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        finger = event.changes.firstOrNull { it.id == finger.id && !it.isConsumed } ?: break
                    }
                } finally {
                    touch = null
                }
            }
        }.graphicsLayer {
            val remaining = 1f - reveal.value
            rotationX = -5f * tilt.value.y
            rotationY = -68f * remaining + 7f * tilt.value.x
            rotationZ = -5f * remaining
            cameraDistance = 16 * density
            scaleX = 1f - .17f * remaining
            scaleY = scaleX
            alpha = reveal.value
            shape = semesterCardShape
            clip = true
        }.drawWithContent {
            drawContent()
            drawCardSheen(report.rarity, color, tilt.value, light.value, shine.value)
        })
}

@Composable
internal fun SemesterCardFace(report: SemesterReport, style: Int, color: Color, modifier: Modifier) {
    val term = report.term
    val rank = t(when (report.rarity) {
        SemesterRarity.CLASSIC -> UiKey.REPORT_CLASSIC
        SemesterRarity.RARE -> UiKey.REPORT_RARE
        SemesterRarity.EPIC -> UiKey.REPORT_EPIC
        null -> UiKey.REPORT_LIVE
    })
    Column(modifier.clip(semesterCardShape).cardFrame(color, report.rarity).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CompositionLocalProvider(LocalContentColor provides Color(0xFFE9F2FF)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TAKT  ·  № ${term.number.toString().padStart(3, '0')}", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = color)
                Text(rank.uppercase(TaktI18n.locale) + " " + "✦".repeat((report.rarity?.ordinal ?: -1) + 1),
                    style = MaterialTheme.typography.labelSmall, color = color)
            }
            Text(tf(UiKey.FORMAT_SEMESTER_VALUE, term.number), style = MaterialTheme.typography.headlineSmall)
            Crossfade(style / 4, animationSpec = TaktMotion.emphasized(), label = "card-art") { illustration ->
                SemesterArt(illustration == 0, Modifier.fillMaxWidth().aspectRatio(1.87f)
                    .border(1.dp, color.copy(.6f), RoundedCornerShape(16.dp)), color)
            }
            val lessons = report.lessons
            if (lessons.total > 0) {
                lessons.attendance?.let { ReportLine(t(UiKey.REPORT_ATTENDANCE), "${it.roundToInt()}%") }
                ReportLine(t(UiKey.REPORT_ATTENDED), formatDurationMinutes(lessons.attendedMinutes))
                HorizontalDivider(color = color.copy(.25f))
            }
            ReportLine(t(UiKey.UIS_PLAN_PASSED), "${report.passed} / ${report.subjects.size}")
            ReportLine(t(UiKey.BACKUP_STUDY_EARNED_CREDITS), "${report.credits} / ${report.totalCredits}")
            if (report.average != null) ReportLine(t(UiKey.REPORT_AVERAGE), report.averageText())
            val first = report.exams.count { it.passed && it.attempts == 1 }
            if (first > 0) ReportLine(t(UiKey.REPORT_FIRST), first.toString(),
                Modifier.background(color.copy(.1f), RoundedCornerShape(10.dp)).padding(10.dp))
        }
    }
}

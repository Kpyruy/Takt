package com.kpyruy.takt.feature.home

import androidx.compose.animation.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kpyruy.takt.core.data.*
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.*
import com.kpyruy.takt.core.ui.i18n.*
import com.kpyruy.takt.core.ui.motion.TaktMotion
import java.time.LocalDateTime

internal val semesterMetals = listOf(Color(0xFFFFDB93), Color(0xFF99CEFF), Color(0xFFC7ABFF), Color(0xFF80EAC7))

@Composable
internal fun SemesterReportEntry(plan: PlanningSnapshot, attempts: List<UisExamAttempt>, grades: GradeRepository,
    now: LocalDateTime, allowInvite: Boolean) {
    val terms = remember(plan.courses, plan.examInfos, plan.settings, now.toLocalDate()) { plan.reportTerms(now.toLocalDate()) }
    val current = terms.firstOrNull() ?: return
    val context = LocalContext.current
    val store = remember(context) { SemesterReportStore(context) }
    // Resolve manual grades and UIS attempts before deciding which invitation to show.
    val summary = key(current, plan.rules, plan.oneOffEvents, plan.exceptions, plan.absences, plan.examInfos,
        plan.settings.parityOverride, attempts, now.toLocalDate()) {
        produceState<SemesterReport?>(null) {
            if (current.offer) value = store.report(plan, current, attempts, grades, now)
        }.value
    }
    val latest = summary?.term ?: current
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var invite by rememberSaveable(latest.key, latest.stage) { mutableStateOf(false) }
    LaunchedEffect(allowInvite, summary, selected) {
        if (allowInvite && selected == null && summary != null && store.shouldInvite(latest)) invite = true
    }
    fun open(tab: Int) {
        store.acknowledge(latest)
        invite = false
        selected = latest.number
        page = tab
    }
    TaktIconButton(Icons.Outlined.AutoAwesome, t(UiKey.REPORT_TITLE), { open(0) }, Modifier.testTag("semester-report"))
    if (invite && allowInvite && selected == null) {
        fun dismiss() {
            store.acknowledge(latest)
            invite = false
        }
        val final = latest.stage == ReportStage.FINAL
        Dialog(onDismissRequest = ::dismiss) {
            Column(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(28.dp), extendBackdrop = true)
                .verticalScroll(rememberScrollState()).padding(16.dp).testTag("report-invite"),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SemesterArt(orbit = final, modifier = Modifier.fillMaxWidth().aspectRatio(2.2f))
                Text(tf(UiKey.FORMAT_SEMESTER_VALUE, latest.number), color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
                Text(t(if (final) UiKey.REPORT_FINAL_TITLE else UiKey.REPORT_TEACHING_TITLE),
                    style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(t(if (final) UiKey.REPORT_FINAL_BODY else UiKey.REPORT_TEACHING_BODY),
                    style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                TaktPrimaryButton({ open(1) }, Modifier.fillMaxWidth().testTag("report-open")) { Text(t(UiKey.REPORT_OPEN)) }
                TextButton(::dismiss, Modifier.fillMaxWidth()) { Text(t(UiKey.TEXT_LATER)) }
            }
        }
    }
    if (selected == null) return
    val term = if (selected == latest.number) latest else terms.firstOrNull { it.number == selected } ?: latest
    val dismiss = { selected = null }
    TaktFullSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.96f).padding(horizontal = 16.dp).padding(bottom = 12.dp)
            .testTag("report-sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    var choosing by remember { mutableStateOf(false) }
                    Row(Modifier.clickable(enabled = terms.size > 1) { choosing = true }.testTag("report-semester"),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f, fill = false)) {
                            Text(tf(UiKey.FORMAT_SEMESTER_VALUE, term.number), style = MaterialTheme.typography.headlineSmall)
                            Text(t(when (term.stage) {
                                ReportStage.LIVE -> UiKey.REPORT_LIVE
                                ReportStage.TEACHING -> UiKey.REPORT_TEACHING
                                ReportStage.FINAL -> UiKey.REPORT_FINAL
                            }), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        }
                        if (terms.size > 1) Icon(Icons.Outlined.ExpandMore, t(UiKey.TEXT_CHOOSE_A_SEMESTER))
                    }
                    TaktChoiceMenu(choosing, { choosing = false }) {
                        terms.forEach { other ->
                            TaktChoiceMenuItem(text = { Text(tf(UiKey.FORMAT_SEMESTER_VALUE, other.number)) },
                                onClick = { selected = other.number; choosing = false },
                                modifier = Modifier.testTag("report-term-${other.number}"))
                        }
                    }
                }
                TaktIconButton(Icons.Outlined.Close, t(UiKey.ACTION_CLOSE), dismiss, Modifier.testTag("report-close"))
            }
            TaktSegmentedTabs(listOf(t(UiKey.REPORT_STATS), t(UiKey.REPORT_STORY), t(UiKey.REPORT_CARD)), page,
                { page = it }, tabTag = { "report-tab-$it" }, segmentCornerRadius = 16.dp)
            key(term.key) {
                var design by remember { mutableIntStateOf(store.design(term)) }
                val loaded by produceState(if (term == latest) summary else null, plan, attempts,
                    now.withSecond(0).withNano(0)) {
                    value = store.report(plan, term, attempts, grades, now)
                }
                val report = loaded
                if (report == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                } else AnimatedContent(page, modifier = Modifier.weight(1f).fillMaxWidth(), transitionSpec = {
                    val direction = if (targetState > initialState) 1 else -1
                    (fadeIn(TaktMotion.standard()) + slideInHorizontally(TaktMotion.emphasized()) { direction * it / 6 })
                        .togetherWith(fadeOut(TaktMotion.fast()) + slideOutHorizontally(TaktMotion.standard()) { -direction * it / 8 })
                }, label = "report-page") { tab ->
                    when (tab) {
                        0 -> SemesterOverview(report)
                        1 -> SemesterStory(report, design) { page = 2 }
                        else -> SemesterCard(report, design) { value ->
                            design = value
                            store.saveDesign(term, value)
                        }
                    }
                }
            }
        }
    }
}

internal fun SemesterReport.averageText() = average?.let { String.format(TaktI18n.locale, "%.2f", it) } ?: "—"

@Composable
internal fun ReportLine(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}

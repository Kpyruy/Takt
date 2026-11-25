package com.kpyruy.takt.app

import android.os.Handler
import android.os.HandlerThread
import android.os.Debug
import android.os.Build
import android.view.FrameMetrics
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.platform.app.InstrumentationRegistry
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.AddButtonPlacement
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t
import androidx.test.uiautomator.UiDevice
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PopulatedGlassPerformanceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun populatedRootsSubjectTabsAndScrollingStayResponsive() {
        val data = (compose.activity.application as TaktApplication).dataContainer
        runBlocking {
            data.seedLiquidGlassReview()
            data.settingsRepository.setLanguage(AppLanguage.ENGLISH)
        }
        compose.waitForIdle()
        val frames = mutableListOf<LongArray>()
        val displayHz = compose.runOnIdle { compose.activity.window.decorView.display?.refreshRate }
        val thread = HandlerThread("TaktPopulatedFrames").apply { start() }
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metric, _ ->
            frames.add(longArrayOf(metric.getMetric(FrameMetrics.TOTAL_DURATION),
                if (Build.VERSION.SDK_INT >= 31) metric.getMetric(FrameMetrics.DEADLINE) else -1L,
                metric.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION),
                metric.getMetric(FrameMetrics.DRAW_DURATION), metric.getMetric(FrameMetrics.SYNC_DURATION),
                metric.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION), metric.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION)))
        }
        compose.activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
        val report = mutableListOf<String>()
        fun measure(name: String, block: () -> Unit) {
            val start = System.nanoTime()
            block(); compose.waitForIdle()
            val ms = (System.nanoTime() - start) / 1_000_000.0
            report += "$name=$ms ms"
            assertTrue("$name stalled for $ms ms", ms < 5_000)
        }
        try {
            for (label in listOf(t(UiKey.TEXT_CALENDAR), t(UiKey.TEXT_SUBJECTS), t(UiKey.STUDIES_TITLE),
                t(UiKey.TEXT_TODAY), t(UiKey.TEXT_SUBJECTS))) {
                measure("root_$label") { compose.onAllNodes(hasText(label) and hasClickAction()).onLast().performClick() }
                compose.onNodeWithTag("root-content").performTouchInput { swipeUp(durationMillis = 600) }
                compose.onNodeWithTag("root-content").performTouchInput { swipeDown(durationMillis = 600) }
                if (label == t(UiKey.TEXT_CALENDAR)) {
                    compose.onNodeWithTag("calendar-view-month").performClick()
                    measure("month_forward") { compose.onNodeWithTag("month-grid").performTouchInput { swipeLeft() } }
                    measure("month_back") { compose.onNodeWithTag("month-grid").performTouchInput { swipeRight() } }
                }
                if (label == t(UiKey.TEXT_TODAY)) {
                    val addTag = if (data.settingsRepository.settings.value.addButtonPlacement == AddButtonPlacement.CENTER)
                        "root-add" else "floating-add"
                    measure("add_open") { compose.onNodeWithTag(addTag).performClick() }
                    measure("add_close") { UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack() }
                }
            }
            compose.onNode(hasText("Фізика") and hasClickAction()).performClick()
            for (tab in listOf("Tasks", "Exam", "Notes", "Overview")) {
                measure("subject_$tab") {
                    compose.onNode(hasText(tab) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
                }
                compose.onRoot().performTouchInput { swipeUp(durationMillis = 600) }
            }
        } finally {
            compose.activity.window.removeOnFrameMetricsAvailableListener(listener)
            thread.quitSafely()
            thread.join()
            val times = frames.map { it[0] }.sorted()
            report += "display_hz_at_start=$displayHz"
            val deadlines = frames.filter { it[1] > 0 }
            if (deadlines.isNotEmpty()) {
                report += "missed_deadlines=${deadlines.count { it[0] > it[1] }}/${deadlines.size}"
            }
            if (times.isNotEmpty()) {
                report += "frames=${times.size}; p50_ms=${times[times.size / 2] / 1e6}; p95_ms=${times[(times.size * .95).toInt().coerceAtMost(times.lastIndex)] / 1e6}"
            }
            for ((index, label) in listOf("layout", "draw", "sync", "commands", "swap").withIndex()) {
                val values = frames.map { it[index + 2] }.sorted()
                if (values.isNotEmpty()) report += "${label}_p50_ms=${values[values.size / 2] / 1e6}; ${label}_p95_ms=${values[(values.size * .95).toInt().coerceAtMost(values.lastIndex)] / 1e6}"
            }
            val memory = Debug.MemoryInfo().also(Debug::getMemoryInfo)
            report += "pss_kb=${memory.totalPss}"
            InstrumentationRegistry.getInstrumentation().targetContext.openFileOutput("populated-performance.txt", 0)
                .use { it.write(report.joinToString("\n").toByteArray()) }
        }
    }
}

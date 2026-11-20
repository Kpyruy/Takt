package com.kpyruy.takt.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/** Source-level regression guard for the START demo layout. Device screenshots remain the visual QA. */
class DemoTaskLayoutContractTest {
    private val root = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }
    private fun read(path: String) = File(root, path).readText()

    @Test fun demoDoesNotApplyStatusBarInsetsTwice() {
        val src = read("app/src/main/java/com/kpyruy/takt/app/TaktApp.kt")
        assertTrue(src.contains("contentWindowInsets = if (demoMode) WindowInsets(0, 0, 0, 0)"))
    }

    @Test fun taskCardHasOnlyOneFlatSurfaceAndNoExtraGlassGradient() {
        val src = read("feature/home/src/main/java/com/kpyruy/takt/feature/home/HomeTaskRow.kt")
        assertTrue(src.contains(".background(cardFill, shape)"))
        assertFalse(src.contains(".glassSurface("))
    }

    @Test fun titleCourseAndDateShareOneBaselineAndHaveBreathingRoom() {
        val src = read("feature/home/src/main/java/com/kpyruy/takt/feature/home/HomeWorkTitle.kt")
        assertTrue(src.contains("dueLabel: String? = null"))
        assertTrue(src.contains("Spacer(Modifier.width(14.dp))"))
        assertTrue(src.contains("Spacer(Modifier.width(16.dp))"))
        assertTrue(src.contains("Text(dueLabel, Modifier.alignByBaseline()"))
        assertTrue(src.contains("Modifier.weight(1f).alignByBaseline()"))
    }
}

package com.kpyruy.takt.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guardrails for the production Compose entry points used by the START demo.
 * Interactive device tests additionally verify pixel output on Android.
 */
class DemoVisualContractTest {
    private val root = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }

    private fun source(path: String) = File(root, path).readText()

    @Test fun demoUsesBundledWallpaperThroughTheProductionBackdrop() {
        val demo = source("app/src/main/java/com/kpyruy/takt/app/DemoTaktScreen.kt")
        assertTrue("Demo must render the bundled blue glass wallpaper", demo.contains("TaktGlassBackground("))
        assertTrue("Demo theme switching must update system bars", demo.contains("TaktSystemBars(window)"))
    }

    @Test fun demoOpensWithoutABanner() {
        val demo = source("app/src/main/java/com/kpyruy/takt/app/DemoTaktScreen.kt")
        assertFalse("Demo must open without a banner", demo.contains("R.string.demo_banner"))
    }

    @Test fun studyScreenMustHideUISLoginPromptInDemo() {
        val studies = source("feature/studyplan/src/main/java/com/kpyruy/takt/feature/studyplan/StudiesScreen.kt")
        assertTrue("Study status must be guarded in demo mode",
            studies.contains("if (!demoMode && state.problem in setOf("))
    }
}

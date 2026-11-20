package com.kpyruy.takt.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoPresentationUiContractTest {
    private val root = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }
    private fun read(path: String) = File(root, path).readText()

    @Test fun hideProfileUISDisclaimerOnlyInDemo() {
        val src = read("feature/studyplan/src/main/java/com/kpyruy/takt/feature/studyplan/StudiesScreen.kt")
        assertTrue(src.contains("if (!demoMode) item { Muted(t(UiKey.STUDIES_PROFILE_NOTE)) }"))
    }

    @Test fun removeUkrainianChoiceOnlyInDemo() {
        val src = read("feature/settings/src/main/java/com/kpyruy/takt/feature/settings/LanguageSettingsPage.kt")
        assertTrue(src.contains("options = if (demoMode) listOf(AppLanguage.ENGLISH"))
        assertTrue(src.contains("if (!demoMode && selected == AppLanguage.UKRAINIAN"))
        val caller = read("feature/settings/src/main/java/com/kpyruy/takt/feature/settings/SettingsScreen.kt")
        assertTrue(caller.contains("demoMode = demoMode,"))
    }

    @Test fun demoMigrationSupportsAlreadyInstalledApks() {
        val src = read("app/src/main/java/com/kpyruy/takt/app/DemoSeed.kt")
        assertTrue(src.contains("seeded_v1"))
        assertTrue(src.contains("seeded_v2"))
        assertTrue(src.contains("withDemoIsicFee(current)"))
        assertTrue(src.contains("setSemesterPeriods("))
    }
}

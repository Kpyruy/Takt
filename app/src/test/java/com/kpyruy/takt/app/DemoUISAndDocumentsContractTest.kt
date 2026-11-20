package com.kpyruy.takt.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoUISAndDocumentsContractTest {
    private val root = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() }
    private fun source(path: String) = File(root, path).readText()

    @Test fun demoSeparatesUniversityTeachingAndDocumentsFromLiveUIS() {
        val detail = source("feature/subjects/src/main/java/com/kpyruy/takt/feature/subjects/SubjectDetailScreen.kt")
        assertTrue(detail.contains("if (demoMode) DemoCourseDocumentsPanel(item.code)"))
        assertTrue(detail.contains("if (demoMode) DemoCourseTeachersPanel()"))
        val panel = source("feature/subjects/src/main/java/com/kpyruy/takt/feature/subjects/DemoCourseDocumentsPanel.kt")
        assertTrue(panel.contains("Prednaska_01_Uvod.pdf"))
        assertTrue(panel.contains("AlertDialog("))
        assertTrue(panel.contains("stringResource(R.string.demo_documents_title)"))
        assertTrue(panel.contains("stringResource(R.string.demo_documents_subtitle)"))
    }

    @Test fun demoHidesDocumentsTaktAndBackupFolderPrompts() {
        val settings = source("feature/settings/src/main/java/com/kpyruy/takt/feature/settings/SettingsScreen.kt")
        assertTrue(settings.contains("if (!demoMode && showDocuments)"))
        assertTrue(settings.contains("if (!demoMode) SettingsGroup(t(UiKey.TEXT_DATA))"))
        val app = source("app/src/main/java/com/kpyruy/takt/app/TaktApp.kt")
        assertTrue(app.contains("if (!demoMode && (documentStatus =="))
        assertTrue(app.contains("if (!demoMode && unmigratedMaterials > 0)"))
        val notes = source("feature/subjects/src/main/java/com/kpyruy/takt/feature/subjects/AddNoteSheet.kt")
        assertTrue(notes.contains("if (!demoMode) GlassSurface("))
        val create = source("app/src/main/java/com/kpyruy/takt/app/CreateItemScreen.kt")
        assertTrue(create.contains("demoMode = demoMode,"))
    }
}

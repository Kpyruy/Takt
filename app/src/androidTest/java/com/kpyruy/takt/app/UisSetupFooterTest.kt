package com.kpyruy.takt.app

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.data.UisImportProgress
import com.kpyruy.takt.core.data.UisStudySummary
import com.kpyruy.takt.core.ui.i18n.t
import kotlinx.coroutines.flow.MutableStateFlow
import com.kpyruy.takt.core.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Exercise the saved-account UIS branch without real credentials, device authentication or network. */
class UisSetupFooterTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun uisInputKeyboardDoesNotLeaveAnInsetOrWallpaperGapOnTheTourInvitation() {
        val context = compose.activity
        val sandbox = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) =
                context.getSharedPreferences("tour_ui_fixture_$name", mode)
        }
        sandbox.getSharedPreferences("takt_university_account", 0).edit().clear()
            .putString("credentials", "noncredential-ui-fixture")
            .putBoolean("uis_initial_import_done", false).commit()
        val account = UniversityAccountRepository(sandbox)
        assertTrue(account.hasAccount.value)
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                FirstRunScreen(AppSettings(language = AppLanguage.SLOVAK, themeMode = AppThemeMode.DARK,
                    themeFamily = ThemeFamily.BLUE), account,
                    authenticateDevice = { _, reply -> reply(DeviceAuthenticationResult.CANCELLED) },
                    onFinish = { _, _ -> }, onRestore = { null })
            }
        }
        try {
            compose.onNodeWithTag("welcome-uis").performScrollTo().performClick()
            compose.onNodeWithTag("onboarding-primary").performClick()
            compose.onNodeWithTag("uis-password").performScrollTo().performClick().performTextInput("example-only")
            compose.waitUntil(5_000) { imeVisible() }
            @Suppress("UNCHECKED_CAST")
            val progress = account.javaClass.getDeclaredField("mutableImportProgress").apply { isAccessible = true }
                .get(account) as MutableStateFlow<UisImportProgress>
            @Suppress("UNCHECKED_CAST")
            val complete = account.javaClass.getDeclaredField("mutableInitialImportComplete").apply { isAccessible = true }
                .get(account) as MutableStateFlow<Boolean>
            progress.value = UisImportProgress(running = true)
            compose.waitUntil(5_000) { !imeVisible() }
            compose.onAllNodesWithText(t(UiKey.TEXT_LOADING_UIS_DATA)).assertCountEquals(1)
            val ring = compose.onNodeWithTag("uis-loading-ring").fetchSemanticsNode().boundsInWindow
            val label = compose.onNodeWithText(t(UiKey.TEXT_LOADING_UIS_DATA)).fetchSemanticsNode().boundsInWindow
            assertEquals(ring.center.x, label.center.x, 1f)
            compose.onNodeWithTag("onboarding-primary").assertDoesNotExist()
            complete.value = true
            compose.onNodeWithTag("onboarding-primary").assertDoesNotExist()
            val courses = List(53) { index ->
                val grade = listOf(GradeLetter.A, GradeLetter.B, GradeLetter.A, GradeLetter.C, GradeLetter.D)
                Course("uis:1:$index", "C$index", "Course $index", 5, index / 9 + 1,
                    when {
                        index < 10 -> CourseStatus.FULFILLED
                        index < 17 -> CourseStatus.ENROLLED
                        else -> CourseStatus.PLANNED
                    }, officialGrade = if (index < 10) grade[index % grade.size] else null)
            }
            progress.value = UisImportProgress(importedCourses = 53, summary = UisStudySummary(courses),
                earnedCredits = 50, requiredCredits = 180)
            compose.onNodeWithTag("uis-import-summary").assertIsDisplayed()
            compose.onNodeWithText("10").assertIsDisplayed()
            compose.onNodeWithText("1,60").assertIsDisplayed()
            compose.onNodeWithText("1,5", useUnmergedTree = true).assertExists()
            compose.onNodeWithText("2,5", useUnmergedTree = true).assertExists()
            compose.onNodeWithText("50 / 180").assertIsDisplayed()
            compose.onNodeWithTag("uis-sign-in").assertDoesNotExist()
            compose.onNodeWithTag("onboarding-primary").performSemanticsAction(SemanticsActions.OnClick) { it() }
            compose.waitUntil(5_000) { !imeVisible() }
            compose.onNodeWithText("Ukázať, čo je kde?").assertIsDisplayed()
            compose.onAllNodesWithTag("glass-wallpaper").assertCountEquals(1)
            val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
            val footer = compose.onNodeWithTag("onboarding-footer").fetchSemanticsNode().boundsInRoot
            assertEquals("Footer reaches the window bottom", root.bottom, footer.bottom, 1f)
            compose.onNodeWithText("Začnite bez prehliadky").assertIsDisplayed()
            compose.waitForIdle()
            android.os.SystemClock.sleep(100)
            val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            compose.activity.openFileOutput("correction-sk-uis-footer.png", 0).use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val skip = compose.onNodeWithText("Začnite bez prehliadky").fetchSemanticsNode().boundsInRoot
            // Inspect rendered rows below the secondary action, including the navigation inset.
            // Skip the gesture handle in the center; a material cutoff is a full-width edge.
            var largestJump = 0.0
            for (y in (skip.bottom.toInt() + 4).coerceAtLeast(1) until screenshot.height - 2) {
                var delta = 0L; var samples = 0
                for (x in 12 until screenshot.width - 12 step 6) {
                    if (x in screenshot.width * 3 / 10..screenshot.width * 7 / 10) continue
                    val a = screenshot.getPixel(x, y - 1); val b = screenshot.getPixel(x, y)
                    for (shift in listOf(0, 8, 16)) { delta += kotlin.math.abs(((a ushr shift) and 255) - ((b ushr shift) and 255)); samples++ }
                }
                largestJump = maxOf(largestJump, delta.toDouble() / samples)
            }
            android.util.Log.i("TaktFooterPixels", "Largest rendered row jump below actions: $largestJump")
            assertTrue("No horizontal material cutoff below the actions: $largestJump", largestJump < 2.5)
            screenshot.recycle()
        } finally { sandbox.getSharedPreferences("takt_university_account", 0).edit().clear().commit() }
    }

    private fun imeVisible() = ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
        ?.isVisible(WindowInsetsCompat.Type.ime()) == true
}

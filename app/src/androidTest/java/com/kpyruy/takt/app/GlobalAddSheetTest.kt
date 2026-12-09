package com.kpyruy.takt.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GlobalAddSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun reminderSpansTheAddMenuWidthWithUis() {
        compose.setContent {
            TaktI18n.use(AppLanguage.SLOVAK)
            MaterialTheme {
                GlobalAddSheet(allowCourseCreation = false, onDismiss = {}, onCreate = {})
            }
        }

        val lesson = compose.onNodeWithTag("global-add-CLASS").performScrollTo().getUnclippedBoundsInRoot()
        val task = compose.onNodeWithTag("global-add-TASK").performScrollTo().getUnclippedBoundsInRoot()
        val reminder = compose.onNodeWithTag("global-add-REMINDER").performScrollTo().getUnclippedBoundsInRoot()
        assertEquals(lesson.left, reminder.left)
        assertEquals(task.right, reminder.right)
        compose.onNodeWithTag("global-add-EXAM").performScrollTo().assertTextContains("Termíny v UIS")
    }

    @Test fun allAddActionsAreVisibleAndTestOpensItsForm() {
        var selected: CreateItemType? = null
        compose.setContent {
            TaktI18n.use(AppLanguage.UKRAINIAN)
            MaterialTheme {
                GlobalAddSheet(onDismiss = {}, onCreate = { selected = it })
            }
        }

        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("glassCapture") == "true") {
            compose.waitForIdle()
            val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            android.os.SystemClock.sleep(350)
            val image = instrumentation.uiAutomation.takeScreenshot()
            instrumentation.targetContext.openFileOutput("glass-add-menu.png", 0).use {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            image.recycle()
        }
        val descriptions = mapOf(
            "COURSE" to "Назва й кредити", "CLASS" to "Пара в розкладі", "TASK" to "Робота до здачі",
            "TEST" to "Оцінювання протягом семестру", "EXAM" to "Дата й результат",
            "NOTE" to "Матеріали й власні ідеї", "EVENT" to "Разовий запис у календарі",
            "REMINDER" to "Сповіщення у вибраний час",
        )
        descriptions.forEach { (type, description) ->
            compose.onNodeWithTag("global-add-$type").performScrollTo().assertTextContains(description).assertIsDisplayed()
        }
        compose.onNodeWithTag("global-add-TEST").performScrollTo().performClick()
        compose.onNodeWithText("Швидке додавання").assertDoesNotExist()
        compose.onNodeWithContentDescription("Закрити").assertDoesNotExist()
        compose.runOnIdle { assertEquals(CreateItemType.TEST, selected) }
    }
}

package com.kpyruy.takt.app

import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.motion.TaktMotion
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PermissionGuideTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @After fun resetReview() {
        PermissionReview(compose.activity).acknowledge(missingAccess(compose.activity, false))
    }

    @Test fun batteryCheckIncludesAndroidOptimizationAndUnusedAppPolicy() {
        val app = compose.activity
        val power = app.getSystemService(android.os.PowerManager::class.java)
        val restricted = android.os.Build.VERSION.SDK_INT >= 28 &&
            app.getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted
        val missing = missingAccess(app, false)
        if (!needsXiaomiPowerCheck(android.os.Build.MANUFACTURER, android.os.Build.BRAND)) {
            assertEquals(restricted || !power.isIgnoringBatteryOptimizations(app.packageName), UiKey.ACCESS_BATTERY in missing)
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            assertEquals(!app.packageManager.isAutoRevokeWhitelisted, UiKey.ACCESS_UNUSED in missing)
        }
        assertTrue(needsXiaomiPowerCheck("Xiaomi", "Redmi"))
        assertTrue(needsXiaomiPowerCheck("unknown", "POCO"))
        assertFalse(needsXiaomiPowerCheck("Google", "google"))
    }

    @Test fun batteryCheckUsesExactPackageAndFallsBackOnlyWhenUnavailable() {
        val pkg = "com.kpyruy.takt"
        assertTrue(batteryAllowed(false, false, pkg, "other, $pkg ,more"))
        assertFalse(batteryAllowed(false, true, pkg, "$pkg.dev"))
        assertFalse(batteryAllowed(false, true, pkg, ""))
        assertFalse(batteryAllowed(true, true, pkg, pkg))
        assertTrue(batteryAllowed(false, true, pkg, null))
        assertFalse(batteryAllowed(false, false, pkg, null))
    }

    @Test fun skippedItemsStayQuietUntilUpdateOrNewRevocation() {
        val review = PermissionReview(compose.activity)
        val alerts = setOf(UiKey.TEXT_NOTIFICATIONS)
        review.acknowledge(alerts)
        assertFalse(review.needsReview(alerts))
        assertTrue(review.needsReview(alerts + UiKey.ACCESS_TIMING))
        assertFalse(review.needsReview(emptySet()))
        assertTrue(review.needsReview(alerts))
        review.acknowledge(alerts)
        compose.activity.getSharedPreferences("takt_onboarding", 0).edit().putLong("access_version", 0).apply()
        assertTrue(review.needsReview(alerts))
        assertFalse(review.needsReview(emptySet()))
    }

    @Test fun updateWithMissingAccessOffersAllTabsAndCanBeSkippedWithoutGranting() {
        val missing = missingAccess(compose.activity, false)
        compose.activity.getSharedPreferences("takt_onboarding", 0).edit().remove("access_version").apply()
        compose.activityRule.scenario.recreate()
        val guide = compose.onNodeWithTag("access-guide")
        if (missing.isEmpty()) {
            guide.assertDoesNotExist()
            return
        }
        guide.assertIsDisplayed()
        fun select(index: Int) {
            val tab = compose.onNodeWithTag("access-tab-$index")
            tab.performClick().assertIsSelected()
            val selectedAt = SystemClock.elapsedRealtime()
            compose.waitUntil { SystemClock.elapsedRealtime() - selectedAt >= TaktMotion.NavigationTapCooldownMs }
        }
        select(0)
        compose.onNodeWithText(t(UiKey.ACCESS_TIMING)).assertExists()
        if (UiKey.ACCESS_TIMING in missing) {
            compose.onNodeWithTag("help-${UiKey.ACCESS_TIMING}").performScrollTo().performClick()
            compose.onNodeWithText(t(UiKey.ACCESS_HELP_TIMING)).assertIsDisplayed()
            compose.onNodeWithText(t(UiKey.ACTION_CLOSE)).performClick()
            assertEquals(missing, missingAccess(compose.activity, false))
        }
        val button = compose.onNodeWithTag("access-continue")
        val top = button.fetchSemanticsNode().boundsInWindow.top
        select(1)
        compose.onNodeWithText(t(UiKey.ACCESS_DATA)).assertExists()
        compose.onNodeWithTag("uis-background-session").assertDoesNotExist()
        select(2)
        compose.onNodeWithText(t(UiKey.ACCESS_NETWORK)).assertExists()
        assertEquals(top, button.fetchSemanticsNode().boundsInWindow.top, 1f)
        button.performClick()
        guide.assertDoesNotExist()
        compose.activityRule.scenario.recreate()
        guide.assertDoesNotExist()
        assertEquals(missing, missingAccess(compose.activity, false))
    }
}

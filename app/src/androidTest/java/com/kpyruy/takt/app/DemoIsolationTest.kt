package com.kpyruy.takt.app

import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Build with :app:assembleDemoAndroidTest to run against the demo app variant. */
class DemoIsolationTest {
    @Test fun demoBuildHasNoInternetPermission() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        if (!com.kpyruy.takt.BuildConfig.DEMO_MODE) return
        assertFalse(context.packageManager.getPackageInfo(context.packageName,
            PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
            .contains(android.Manifest.permission.INTERNET))
        assertEquals("com.kpyruy.takt.demo", context.packageName)
    }
}

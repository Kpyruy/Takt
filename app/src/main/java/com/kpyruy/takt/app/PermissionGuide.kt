package com.kpyruy.takt.app

import android.Manifest
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.os.PowerManager
import android.os.UserManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kpyruy.takt.core.data.AndroidReminderPermissions
import com.kpyruy.takt.core.data.ReminderChannels
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.data.uis.UisBackgroundState
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.*
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.i18n.tf
import com.kpyruy.takt.feature.settings.BackgroundSessionCard

internal class PermissionReview(context: Context) {
    private val preferences = context.getSharedPreferences("takt_onboarding", Context.MODE_PRIVATE)
    private val version = PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    fun needsReview(missing: Set<String>): Boolean {
        val previous = preferences.getStringSet("access_missing", emptySet()).orEmpty()
        if (missing.isNotEmpty() && (preferences.getLong("access_version", -1) != version ||
                !previous.containsAll(missing))) return true
        // Forget resolved items so a later revocation is visible again.
        if (previous != missing) acknowledge(missing)
        return false
    }

    fun acknowledge(missing: Set<String>) {
        preferences.edit {
            putLong("access_version", version)
            putStringSet("access_missing", missing)
        }
    }
}

internal fun needsXiaomiPowerCheck(manufacturer: String, brand: String): Boolean =
    listOf(manufacturer, brand).any { it.lowercase() in setOf("xiaomi", "redmi", "poco") }

internal fun batteryAllowed(restricted: Boolean, androidExempt: Boolean, packageName: String, powerKeeper: String?): Boolean {
    if (restricted) return false
    return powerKeeper?.splitToSequence(',')?.any { it.trim() == packageName } ?: androidExempt
}

private fun isXiaomi() = needsXiaomiPowerCheck(Build.MANUFACTURER, Build.BRAND)

// HyperOS exposes this optional per-app policy only for the primary user.
private fun powerKeeperApps(context: Context): String? {
    if (!isXiaomi() || !context.getSystemService(UserManager::class.java).isSystemUser) return null
    return try {
        Settings.System.getString(context.contentResolver, "MILLET_NO_RESTRICT_APP")
    } catch (_: SecurityException) {
        null
    }
}

internal fun missingAccess(context: Context, hasAccount: Boolean): Set<String> = buildSet {
    val permissions = AndroidReminderPermissions.read(context)
    if (!permissions.notificationsAllowed) add(UiKey.TEXT_NOTIFICATIONS)
    addAll(permissions.blockedChannels)
    if (hasAccount && AndroidReminderPermissions.uisChannelBlocked(context)) {
        add(AndroidReminderPermissions.UIS_CHANNEL)
    }
    if (!permissions.exactAlarmsAllowed) add(UiKey.ACCESS_TIMING)
    val restricted = Build.VERSION.SDK_INT >= 28 && context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
    val exempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    if (!batteryAllowed(restricted, exempt, context.packageName, powerKeeperApps(context))) add(UiKey.ACCESS_BATTERY)
    if (Build.VERSION.SDK_INT >= 30 && !context.packageManager.isAutoRevokeWhitelisted) add(UiKey.ACCESS_UNUSED)
    if (context.getSystemService(ConnectivityManager::class.java).restrictBackgroundStatus ==
        ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED) add(UiKey.ACCESS_DATA)
}

@Composable
internal fun PermissionGuide(
    account: UniversityAccountRepository,
    hasAccount: Boolean,
    missing: Set<String>,
    refresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val background by account.backgroundState.collectAsStateWithLifecycle()
    val saves = rememberSaveAction()
    SaveErrorDialog(saves)
    val channelsBlocked = missing.any { it == AndroidReminderPermissions.UIS_CHANNEL ||
        it in ReminderChannels.ids }
    val notificationsOff = UiKey.TEXT_NOTIFICATIONS in missing
    val alertsReady = !notificationsOff && !channelsBlocked
    val exact = UiKey.ACCESS_TIMING !in missing
    val battery = UiKey.ACCESS_BATTERY !in missing
    val unused = if (Build.VERSION.SDK_INT >= 30) UiKey.ACCESS_UNUSED !in missing else null
    val data = UiKey.ACCESS_DATA !in missing
    var tab by rememberSaveable { mutableIntStateOf(if (alertsReady && exact) 1 else 0) }
    var settingsError by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences("takt_onboarding", Context.MODE_PRIVATE) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
    fun open(intent: Intent) {
        settingsError = false
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            if (intent != details) open(details) else settingsError = true
        } catch (_: SecurityException) {
            if (intent != details) open(details) else settingsError = true
        }
    }
    TaktFullSheet(onDismissRequest = { if (!saves.saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 744.dp).padding(horizontal = 20.dp)
            .testTag("access-guide"), horizontalAlignment = Alignment.CenterHorizontally) {
            val density = LocalDensity.current
            val height = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
            val compact = height < 570.dp || density.fontScale > 1.5f
            val roomy = height >= 750.dp && density.fontScale <= 1.15f
            Box(Modifier.testTag("access-shield")) {
                if (compact) Icon(Icons.Outlined.Shield, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                else TaktOrbit(Icons.Outlined.Shield)
            }
            if (!compact) Text(t(UiKey.TEXT_ANDROID_PERMISSIONS), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (roomy) Text(t(UiKey.ACCESS_INTRO), Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center)
            TaktSegmentedTabs(listOf(t(UiKey.ACCESS_BASICS), t(UiKey.ACCESS_EXTRAS), t(UiKey.ACCESS_INCLUDED)),
                tab, { tab = it; settingsError = false }, Modifier.padding(vertical = 6.dp),
                tabTag = { "access-tab-$it" })
            val states = when (tab) {
                0 -> listOf(alertsReady, exact)
                1 -> listOfNotNull(battery, data, unused, if (hasAccount) background == UisBackgroundState.ACTIVE else null)
                else -> listOf(true, true)
            }
            val ready = states.count { it }
            if (!compact) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LinearProgressIndicator(progress = { ready.toFloat() / states.size }, modifier = Modifier.weight(1f))
                Text(tf(UiKey.ACCESS_COUNT, ready, states.size), Modifier.background(
                    MaterialTheme.colorScheme.primary.copy(.12f), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f).verticalScroll(key(tab) { rememberScrollState() })
                .testTag("access-content"), horizontalAlignment = Alignment.CenterHorizontally) {
                if (compact) {
                    Text(t(UiKey.TEXT_ANDROID_PERMISSIONS), style = MaterialTheme.typography.titleMedium)
                    Text(tf(UiKey.ACCESS_COUNT, ready, states.size), style = MaterialTheme.typography.labelMedium)
                }
                if (!roomy) Text(t(UiKey.ACCESS_INTRO), style = MaterialTheme.typography.bodySmall)
                if (settingsError) Text(t(UiKey.ACCESS_ERROR), color = MaterialTheme.colorScheme.error)
                when (tab) {
                    0 -> {
                        AccessRow(Icons.Outlined.Notifications, UiKey.TEXT_NOTIFICATIONS,
                            if (channelsBlocked && !notificationsOff) UiKey.TEXT_SOME_CHANNELS_ARE_DISABLED_IN_ANDROID
                            else UiKey.ACCESS_ALERTS, alertsReady,
                            if (channelsBlocked && !notificationsOff) UiKey.TEXT_OPEN_SETTINGS else UiKey.ACCESS_ALLOW, UiKey.ACCESS_HELP_NOTIFICATIONS) {
                            if (Build.VERSION.SDK_INT >= 33 && notificationsOff && !prefs.getBoolean("asked_notifications", false)) {
                                prefs.edit { putBoolean("asked_notifications", true) }
                                request.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else open(AndroidReminderPermissions.notificationSettingsIntent(context))
                        }
                        AccessRow(Icons.Outlined.Schedule, UiKey.ACCESS_TIMING, UiKey.ACCESS_TIMING_INFO, exact,
                            UiKey.ACCESS_ALLOW, UiKey.ACCESS_HELP_TIMING) {
                            if (Build.VERSION.SDK_INT >= 31) open(AndroidReminderPermissions.exactAlarmSettingsIntent(context))
                        }
                    }
                    1 -> {
                        if (hasAccount) BackgroundSessionCard(account, saves, help = {
                            PermissionHelp(UiKey.UIS_BACKGROUND_TITLE, UiKey.ACCESS_HELP_UIS)
                        })
                        AccessRow(Icons.Outlined.BatteryChargingFull, UiKey.ACCESS_BATTERY,
                            UiKey.ACCESS_BATTERY_INFO, battery, UiKey.ACCESS_RESTRICTED, UiKey.ACCESS_HELP_BATTERY) {
                            if (isXiaomi()) open(Intent()
                                .setClassName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                                .putExtra("package_name", context.packageName)
                                .putExtra("package_label", context.applicationInfo.loadLabel(context.packageManager).toString()))
                            else open(details)
                        }
                        if (unused != null) AccessRow(Icons.Outlined.PauseCircle, UiKey.ACCESS_UNUSED,
                            UiKey.ACCESS_UNUSED_INFO, unused, UiKey.TEXT_OPEN_SETTINGS, UiKey.ACCESS_HELP_UNUSED) {
                            open(details)
                        }
                        AccessRow(Icons.Outlined.DataUsage, UiKey.ACCESS_DATA, UiKey.ACCESS_DATA_INFO,
                            data, UiKey.ACCESS_RESTRICTED, UiKey.ACCESS_HELP_DATA) {
                            open(Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS, details.data))
                        }
                    }
                    else -> {
                        AccessRow(Icons.Outlined.Language, UiKey.ACCESS_NETWORK, UiKey.ACCESS_NETWORK_INFO)
                        AccessRow(Icons.Outlined.RestartAlt, UiKey.ACCESS_BOOT, UiKey.ACCESS_BOOT_INFO)
                    }
                }
            }
            TaktPrimaryButton(onClick = onDismiss, enabled = !saves.saving,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp).testTag("access-continue")) {
                Text(t(UiKey.ACCESS_CONTINUE), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(10.dp))
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun AccessRow(icon: ImageVector, title: String, detail: String, ready: Boolean = true,
    action: String = UiKey.TEXT_OPEN_SETTINGS, help: String? = null, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().clip(shape).semantics(mergeDescendants = true) {}
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = t(
            if (ready) UiKey.TEXT_OPEN_SETTINGS else action), onClick = onClick) else Modifier)
        .padding(vertical = 12.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, Modifier.size(44.dp).background(colors.primary.copy(.12f), shape).padding(10.dp), tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(t(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(t(detail), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ready) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = colors.primary)
                Text(t(if (ready) UiKey.ACCESS_READY else action), style = MaterialTheme.typography.labelLarge,
                    color = colors.primary)
                if (!ready) Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = colors.primary)
            }
        }
        if (!ready && help != null) PermissionHelp(title, help)
    }
}

@Composable
private fun PermissionHelp(title: String, instructions: String) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = Modifier.testTag("help-$title")) {
        Icon(Icons.Outlined.HelpOutline, t(UiKey.TEXT_HELP) + " · " + t(title), tint = MaterialTheme.colorScheme.primary)
    }
    if (open) Dialog(onDismissRequest = { open = false }) {
        Column(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(24.dp), extendBackdrop = true)
            .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(t(title), style = MaterialTheme.typography.titleLarge)
            Text(t(instructions), style = MaterialTheme.typography.bodyLarge)
            TextButton(onClick = { open = false }, modifier = Modifier.fillMaxWidth().glassSurface(CircleShape)) {
                Text(t(UiKey.ACTION_CLOSE))
            }
        }
    }
}

package com.kpyruy.takt.app

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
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

internal fun missingAccess(context: Context, hasAccount: Boolean): Set<String> = buildSet {
    val permissions = AndroidReminderPermissions.read(context)
    if (!permissions.notificationsAllowed) add(UiKey.TEXT_NOTIFICATIONS)
    addAll(permissions.blockedChannels)
    if (hasAccount && context.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(UisChangeCheckService.CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) {
        add(UisChangeCheckService.CHANNEL_ID)
    }
    if (!permissions.exactAlarmsAllowed) add(UiKey.ACCESS_TIMING)
    if (Build.VERSION.SDK_INT >= 28 && context.getSystemService(ActivityManager::class.java).isBackgroundRestricted) {
        add(UiKey.ACCESS_BATTERY)
    }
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
    val channelsBlocked = missing.any { it == UisChangeCheckService.CHANNEL_ID ||
        it in ReminderChannels.ids }
    val notificationsOff = UiKey.TEXT_NOTIFICATIONS in missing
    val alertsReady = !notificationsOff && !channelsBlocked
    val exact = UiKey.ACCESS_TIMING !in missing
    val battery = UiKey.ACCESS_BATTERY !in missing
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
            settingsError = true
        }
    }
    TaktFullSheet(onDismissRequest = { if (!saves.saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).padding(horizontal = 20.dp)
            .testTag("access-guide"), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally) {
                TaktOrbit(Icons.Outlined.Shield)
                Text(t(UiKey.TEXT_ANDROID_PERMISSIONS), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(t(UiKey.ACCESS_INTRO), Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center)
                TaktSegmentedTabs(listOf(t(UiKey.ACCESS_BASICS), t(UiKey.ACCESS_EXTRAS), t(UiKey.ACCESS_INCLUDED)),
                    tab, { tab = it; settingsError = false }, Modifier.padding(vertical = 10.dp),
                    tabTag = { "access-tab-$it" })
                val states = when (tab) {
                    0 -> listOf(alertsReady, exact)
                    1 -> listOfNotNull(battery, data, if (hasAccount) background == UisBackgroundState.ACTIVE else null)
                    else -> listOf(true, true)
                }
                val ready = states.count { it }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    LinearProgressIndicator(progress = { ready.toFloat() / states.size }, modifier = Modifier.weight(1f))
                    Text(tf(UiKey.ACCESS_COUNT, ready, states.size), Modifier.background(
                        MaterialTheme.colorScheme.primary.copy(.12f), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (settingsError) Text(t(UiKey.ACCESS_ERROR), color = MaterialTheme.colorScheme.error)
                when (tab) {
                    0 -> {
                        AccessRow(Icons.Outlined.Notifications, UiKey.TEXT_NOTIFICATIONS,
                            if (channelsBlocked && !notificationsOff) UiKey.TEXT_SOME_CHANNELS_ARE_DISABLED_IN_ANDROID
                            else UiKey.ACCESS_ALERTS, alertsReady,
                            if (channelsBlocked && !notificationsOff) UiKey.TEXT_OPEN_SETTINGS else UiKey.ACCESS_ALLOW) {
                            if (Build.VERSION.SDK_INT >= 33 && notificationsOff && !prefs.getBoolean("asked_notifications", false)) {
                                prefs.edit { putBoolean("asked_notifications", true) }
                                request.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else open(AndroidReminderPermissions.notificationSettingsIntent(context))
                        }
                        AccessRow(Icons.Outlined.Schedule, UiKey.ACCESS_TIMING, UiKey.ACCESS_TIMING_INFO, exact,
                            UiKey.ACCESS_ALLOW) {
                            if (Build.VERSION.SDK_INT >= 31) open(AndroidReminderPermissions.exactAlarmSettingsIntent(context))
                        }
                    }
                    1 -> {
                        if (hasAccount) BackgroundSessionCard(account) { enabled ->
                            saves.queue { account.setBackgroundSession(enabled) }
                        }
                        AccessRow(Icons.Outlined.BatteryChargingFull, UiKey.ACCESS_BATTERY,
                            UiKey.ACCESS_BATTERY_INFO, battery, UiKey.ACCESS_RESTRICTED) { open(details) }
                        AccessRow(Icons.Outlined.DataUsage, UiKey.ACCESS_DATA, UiKey.ACCESS_DATA_INFO,
                            data, UiKey.ACCESS_RESTRICTED) {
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
    action: String = UiKey.TEXT_OPEN_SETTINGS, onClick: (() -> Unit)? = null) {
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
    }
}

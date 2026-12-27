package com.kpyruy.takt.feature.settings

import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.TaktChoiceMenu
import com.kpyruy.takt.core.ui.components.TaktChoiceMenuItem
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kpyruy.takt.core.ui.components.SaveAction
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.ui.graphics.vector.ImageVector
import com.kpyruy.takt.core.ui.components.GlassSurface
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.kpyruy.takt.core.ui.components.TaktIconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kpyruy.takt.core.data.AndroidReminderPermissions
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.data.uis.UisBackgroundState
import com.kpyruy.takt.core.data.uis.UisResult
import com.kpyruy.takt.core.model.UisAutoSyncSettings
import com.kpyruy.takt.core.model.UisRefreshFrequency
import com.kpyruy.takt.core.ui.components.ScreenHeader
import com.kpyruy.takt.core.ui.components.SectionCard
import com.kpyruy.takt.core.ui.i18n.t

@Composable
internal fun UisAutoSyncSettingsPage(
    settings: UisAutoSyncSettings,
    onOpenPermissions: (() -> Unit)?,
    account: UniversityAccountRepository,
    saves: SaveAction,
    onChange: (UisAutoSyncSettings) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ScreenHeader(title = t(UiKey.TEXT_AUTOMATIC_UIS_UPDATES), navigation = {
            TaktIconButton(Icons.AutoMirrored.Outlined.ArrowBack, t(UiKey.ACTION_BACK), onBack)
        })
        val hasAccount by account.hasAccount.collectAsStateWithLifecycle()
        if (hasAccount) {
            BackgroundSessionCard(account, saves)
            if (onOpenPermissions != null) SettingsNavigationTile(
                title = t(UiKey.TEXT_ANDROID_PERMISSIONS),
                icon = Icons.Outlined.Shield,
                onClick = onOpenPermissions,
            )
        }
        SectionCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSyncIcon(Icons.Outlined.AutoMode)
                Text(t(UiKey.TEXT_APPLY_PROGRESS_AUTOMATICALLY), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(checked = settings.applyProgressAutomatically,
                    onCheckedChange = { onChange(settings.copy(applyProgressAutomatically = it)) })
            }
        }
        FrequencyChoice(t(UiKey.TEXT_PROGRESS), Icons.Outlined.BarChart, settings.progress,
            UisRefreshFrequency.entries.toList()) { onChange(settings.copy(progress = it)) }
        FrequencyChoice(t(UiKey.TEXT_SUBJECTS), Icons.Outlined.MenuBook, settings.subjects,
            UisRefreshFrequency.entries.toList()) { onChange(settings.copy(subjects = it)) }
        FrequencyChoice(t(UiKey.TEXT_STUDY_PERIODS), Icons.Outlined.CalendarMonth, settings.periods,
            UisRefreshFrequency.entries.toList()) { onChange(settings.copy(periods = it)) }
        FrequencyChoice(t(UiKey.TEXT_TIMETABLE), Icons.Outlined.Schedule, settings.timetable,
            listOf(UisRefreshFrequency.MANUAL, UisRefreshFrequency.TEACHING_START)) {
            onChange(settings.copy(timetable = it))
        }
    }
}

@Composable
fun BackgroundSessionCard(account: UniversityAccountRepository, saves: SaveAction, help: (@Composable () -> Unit)? = null) {
    val state by account.backgroundState.collectAsStateWithLifecycle()
    val session by account.session.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    fun alertsAllowed() = AndroidReminderPermissions.read(context).notificationsAllowed &&
        !AndroidReminderPermissions.uisChannelBlocked(context)
    var alerts by remember { mutableStateOf(alertsAllowed()) }
    var requesting by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        alerts = alertsAllowed()
        requesting = false
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { alerts = alertsAllowed() }
    val enabled = state != UisBackgroundState.OFF
    val canChange = enabled || session == UisResult.CONNECTED
    val busy = saves.saving || requesting
    SectionCard {
        Row(Modifier.fillMaxWidth().testTag("uis-background-session")
            .toggleable(value = enabled, enabled = canChange && !busy, role = Role.Switch) { checked ->
                saves.launch { account.setBackgroundSession(checked) }
                if (checked) {
                    alerts = alertsAllowed()
                    if (android.os.Build.VERSION.SDK_INT >= 33 && !AndroidReminderPermissions.read(context).notificationsAllowed) {
                        requesting = true
                        request.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (help != null && state != UisBackgroundState.ACTIVE) help() else SettingsSyncIcon(Icons.Outlined.Schedule)
            Text(t(UiKey.UIS_BACKGROUND_TITLE), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(checked = enabled, enabled = canChange && !busy, onCheckedChange = null)
        }
        if (busy || state == UisBackgroundState.ACTIVE) {
            val color = if (!busy && !alerts) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            Row(Modifier.testTag("uis-background-status").semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
                else Icon(if (alerts) Icons.Outlined.CheckCircle else Icons.Outlined.NotificationsOff,
                    null, Modifier.size(19.dp), tint = color)
                Text(t(when {
                    requesting -> UiKey.UIS_SESSION_PERMISSION
                    saves.saving -> UiKey.TEXT_SAVING
                    alerts -> UiKey.UIS_SESSION_READY
                    else -> UiKey.UIS_SESSION_MUTED
                }), style = MaterialTheme.typography.labelLarge, color = color)
            }
        }
        Text(t(UiKey.UIS_BACKGROUND_DETAIL), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state == UisBackgroundState.SIGN_IN_REQUIRED || (!enabled && session != UisResult.CONNECTED)) {
            Text(t(UiKey.UIS_BACKGROUND_SIGN_IN), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun FrequencyChoice(title: String, icon: ImageVector, selected: UisRefreshFrequency,
    options: List<UisRefreshFrequency>, onSelected: (UisRefreshFrequency) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    SectionCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsSyncIcon(icon)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        }
            Box(Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(t(selected.label()), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp))
                }
                TaktChoiceMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    options.forEach { value ->
                        TaktChoiceMenuItem(text = { Text(t(value.label())) }, onClick = {
                            expanded = false
                            onSelected(value)
                        })
                    }
                }
            }
    }
}

@Composable
private fun SettingsSyncIcon(icon: ImageVector) {
    GlassSurface(Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primaryContainer) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

internal fun UisRefreshFrequency.label(): String = when (this) {
    UisRefreshFrequency.MANUAL -> UiKey.TEXT_MANUAL_B0B9FE24
    UisRefreshFrequency.EVERY_ENTRY -> UiKey.TEXT_EVERY_APP_ENTRY
    UisRefreshFrequency.DAILY -> UiKey.TEXT_DAILY
    UisRefreshFrequency.WEEKLY -> UiKey.TEXT_EVERY_WEEK
    UisRefreshFrequency.MONTHLY -> UiKey.TEXT_MONTHLY
    UisRefreshFrequency.TEACHING_START -> UiKey.TEXT_AT_THE_START_OF_TEACHING
}

package com.kpyruy.takt.app

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.model.DeviceAuthenticationResult
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.*
import com.kpyruy.takt.core.ui.components.TaktSurface as Surface
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.i18n.tf
import com.kpyruy.takt.core.ui.theme.TaktTheme
import com.kpyruy.takt.feature.settings.*
import kotlinx.coroutines.launch

private data class TourPage(val title: String, val body: String, val icon: ImageVector)

private fun localizedTourPages() = listOf(
    TourPage(t(UiKey.TEXT_TODAY), t(UiKey.TEXT_CLASSES_AND_TASKS_FOR_THE_SELECTED_DAY_TAP_A_CLASS_TO_OPEN_ITS_SUBJECT), Icons.Outlined.Today),
    TourPage(t(UiKey.TEXT_CALENDAR), t(UiKey.TEXT_VIEW_YOUR_SCHEDULE_BY_DAY_WEEK_OR_MONTH_LONG_PRESS_WEEK_TO_SWI_1FF5CEB8), Icons.Outlined.CalendarMonth),
    TourPage(t(UiKey.TEXT_SUBJECTS), t(UiKey.TEXT_ACTIVE_SUBJECTS_TASKS_AND_NOTES_IN_ONE_PLACE), Icons.Outlined.MenuBook),
    TourPage(t(UiKey.TEXT_PROGRESS), t(UiKey.TEXT_MARK_ACTIVE_AND_PASSED_SUBJECTS_CHOOSE_THE_CURRENT_SEMESTER_AN_DBEE6EB5), Icons.Outlined.School),
    TourPage(t(UiKey.TEXT_SETTINGS), t(UiKey.TEXT_HERE_YOU_CAN_CHANGE_THE_VIEW_SCHEDULE_AND_TASKS_AND_CONNECT_A_4A6A5418), Icons.Outlined.Settings),
)

@Composable
internal fun FirstRunScreen(
    settings: AppSettings,
    universityAccountRepository: UniversityAccountRepository,
    authenticateDevice: DeviceAuthenticationRequest,
    onFinish: (AppSettings, Boolean) -> Unit,
    onRestore: suspend (Uri) -> String?,
    onSystemBarBackground: (Color) -> Unit = {},
) {
    var draft by remember { mutableStateOf(settings) }
    SideEffect { TaktI18n.use(draft.language) }
    val tourPages = remember(TaktI18n.language) { localizedTourPages() }
    var step by rememberSaveable { mutableIntStateOf(-1) }
    var finishing by remember { mutableStateOf(false) }
    var restoreMessage by remember { mutableStateOf<String?>(null) }
    val hasUniversityAccount by universityAccountRepository.hasAccount.collectAsStateWithLifecycle()
    val initialImportComplete by universityAccountRepository.initialImportComplete.collectAsStateWithLifecycle()
    val importProgress by universityAccountRepository.importProgress.collectAsStateWithLifecycle()
    var useUIS by rememberSaveable { mutableStateOf(universityAccountRepository.hasAccount.value) }
    var confirmLocal by rememberSaveable { mutableStateOf(false) }
    val removal = rememberSaveAction()
    val imported = hasUniversityAccount && initialImportComplete && !importProgress.running
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(step, imported) {
        if (step != 1 || imported) { focusManager.clearFocus(force = true); keyboard?.hide() }
    }
    val pageScroll = key(step) { rememberScrollState() }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch { restoreMessage = onRestore(uri) }
    }
    fun back() {
        step = if (step == 2 && !useUIS) 0 else step - 1
    }
    BackHandler(step > -1) { if (!finishing) back() }

    TaktTheme(draft) {
        val barBackground = MaterialTheme.colorScheme.background
        SideEffect { onSystemBarBackground(barBackground) }
        if (step == -1) {
            fun startLocal() { useUIS = false; step = 0 }
            TaktWelcomeScreen(
                onConnect = { if (!removal.saving) { useUIS = true; step = 0 } },
                onLocal = {
                    if (hasUniversityAccount) confirmLocal = true else startLocal()
                },
            )
            SaveErrorDialog(removal)
            if (confirmLocal) Dialog(onDismissRequest = { confirmLocal = false }) {
                Column(Modifier.glassSurface(RoundedCornerShape(26.dp)).verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(t(UiKey.TEXT_START_LOCALLY), style = MaterialTheme.typography.titleLarge)
                    Text(t(UiKey.LOCAL_REMOVES_UIS))
                    TextButton(onClick = {
                        confirmLocal = false
                        authenticateDevice(t(UiKey.TEXT_REMOVE_UIS_CREDENTIALS)) { result ->
                            if (result == DeviceAuthenticationResult.SUCCESS) removal.launch {
                                universityAccountRepository.remove()
                                startLocal()
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth().testTag("onboarding-remove-uis")) {
                        Text(t(UiKey.TEXT_REMOVE_UIS_CREDENTIALS), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { confirmLocal = false }, modifier = Modifier.fillMaxWidth()) {
                        Text(t(UiKey.ACTION_CANCEL))
                    }
                }
            }
            return@TaktTheme
        }
        TaktGlassBackground {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (step != 1 || imported) {
                        Column(Modifier.fillMaxWidth().clipToBounds().glassSurface(TaktSheetMaterialShape, extendBackdrop = step == 2)
                            .testTag("onboarding-footer").navigationBarsPadding()
                            .padding(horizontal = 20.dp).padding(top = if (step == 2) 16.dp else 12.dp,
                                bottom = if (step == 2) 28.dp else 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TaktPrimaryButton(
                                onClick = {
                                    focusManager.clearFocus(force = true)
                                    keyboard?.hide()
                                    when (step) {
                                        0 -> step = if (useUIS) 1 else 2
                                        1 -> step = 2
                                        else -> { finishing = true; onFinish(draft, true) }
                                    }
                                },
                                enabled = !finishing,
                                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("onboarding-primary"),
                            ) {
                                Text(if (step < 2) t(UiKey.TEXT_NEXT) else t(UiKey.TEXT_START_THE_TOUR))
                            }
                            if (step == 2) {
                                TextButton(onClick = { finishing = true; onFinish(draft, false) }, enabled = !finishing,
                                    modifier = Modifier.fillMaxWidth()) {
                                    Text(t(UiKey.TEXT_START_WITHOUT_A_TOUR))
                                }
                            }
                        }
                    }
                },
            ) { insets ->
                Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).verticalScroll(pageScroll)
                    .padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    val total = if (useUIS) 3 else 2
                    val current = if (step == 2) total else step + 1
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        TaktIconButton(Icons.AutoMirrored.Outlined.ArrowBack, t(UiKey.ACTION_BACK), ::back,
                            Modifier.testTag("onboarding-back"), enabled = !finishing)
                        LinearProgressIndicator(progress = { current.toFloat() / total }, modifier = Modifier.weight(1f))
                        Text(tf(UiKey.FORMAT_ONBOARDING_STEP, current, total), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                    when (step) {
                        0 -> {
                            SetupTitle(Icons.Outlined.Palette, UiKey.TEXT_YOUR_TAKT, UiKey.SETUP_APPEARANCE)
                            Column(Modifier.widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(t(UiKey.TEXT_LANGUAGE), style = MaterialTheme.typography.titleMedium)
                                AppLanguageChoices(draft.language) { draft = draft.copy(language = it) }
                                Text(t(UiKey.TEXT_APPEARANCE), Modifier.padding(top = 6.dp),
                                    style = MaterialTheme.typography.titleMedium)
                                AppearanceLightingChoices(draft, { draft = it }, tagPrefix = "onboarding-theme")
                                AppearanceThemeChoices(draft, { draft = it }, tagPrefix = "onboarding-color")
                            }
                            TextButton(onClick = { folderPicker.launch(null) }) {
                                Icon(Icons.Outlined.Restore, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(t(UiKey.TEXT_RESTORE_FROM_DOCUMENTS_TAKT))
                            }
                            restoreMessage?.let { Text(t(it), color = MaterialTheme.colorScheme.error) }
                        }
                        1 -> if (imported) {
                            SetupTitle(Icons.Outlined.Check, UiKey.SETUP_IMPORTED, UiKey.TEXT_UIS_CREDENTIALS_SAVED_ON_THIS_PHONE)
                            importProgress.importedCourses?.let { Text(tf(UiKey.FORMAT_IMPORTED_VALUE_COURSES, it)) }
                            UisSyncReview(universityAccountRepository)
                        } else {
                            SetupTitle(Icons.Outlined.School, UiKey.TEXT_CONNECT_UIS_STU, UiKey.SETUP_UIS)
                            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                UniversityAccountForm(universityAccountRepository, authenticateDevice)
                                Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Outlined.Lock, null, Modifier.size(17.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(t(UiKey.TEXT_AFTER_SAVING_UIS_CREDENTIALS_TAKT_REQUIRES_PHONE_BIOMETRICS_OR_D1338C30),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        2 -> {
                            Text(t(UiKey.TEXT_SHOW_ME_AROUND), Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                            Text(t(UiKey.TEXT_THE_TOUR_OPENS_TAKT_S_SCREENS_AND_HIGHLIGHTS_WHAT_MATTERS_YOU_3A0E1416),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (!useUIS) Surface(shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.primaryContainer) {
                                Row(Modifier.fillMaxWidth().padding(16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top) {
                                    Icon(Icons.Outlined.DateRange, null, tint = MaterialTheme.colorScheme.primary)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(t(UiKey.TEXT_BEFORE_THE_START_OF_THE_SCHEDULE), style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold)
                                        Text(t(UiKey.TEXT_ADD_SUBJECTS_SELECT_THE_CURRENT_SEMESTER_IN_PROGRESS_AND_SET_T_073AC112),
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            tourPages.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    pair.forEach { page -> TourTeaser(page, Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupTitle(icon: ImageVector, title: String, description: String) {
    Column(Modifier.widthIn(max = 440.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TaktOrbit(icon)
        Text(t(title), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center)
        Text(t(description), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TourTeaser(page: TourPage, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(page.icon, null, modifier = Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            Text(page.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

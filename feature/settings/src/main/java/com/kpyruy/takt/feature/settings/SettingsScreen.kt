package com.kpyruy.takt.feature.settings

import com.kpyruy.takt.core.model.uiArg
import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.tourTarget
import com.kpyruy.takt.core.ui.i18n.t

import androidx.compose.runtime.saveable.rememberSaveable
import com.kpyruy.takt.core.ui.components.rememberSaveAction
import com.kpyruy.takt.core.ui.components.SaveErrorDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Notifications
import com.kpyruy.takt.core.ui.components.TaktIconButton
import com.kpyruy.takt.core.ui.components.TaktPrimaryButton as Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kpyruy.takt.core.data.AppReleaseRepository
import com.kpyruy.takt.core.data.AppSettingsRepository
import com.kpyruy.takt.core.data.BackupRepository
import com.kpyruy.takt.core.data.BackupSection
import com.kpyruy.takt.core.data.prepareBackupRestoreReview
import com.kpyruy.takt.core.data.DocumentSyncStatus
import com.kpyruy.takt.core.data.TaktDocumentStore
import com.kpyruy.takt.core.data.StudyPlanRepository
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.model.SemesterPeriod
import com.kpyruy.takt.core.ui.components.ScreenHeader
import com.kpyruy.takt.core.ui.components.SectionCard
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SettingsRoute {
    ROOT, APPEARANCE, LANGUAGE, CALENDAR, TASKS, NOTIFICATIONS, PERIODS,
    UNIVERSITY_ACCOUNT, UIS_AUTO_SYNC, DOCUMENTS, APP_UPDATES,
    REVIEW_DOCUMENTS, REVIEW_PERIODS;

    val reviewOrigin: SettingsRoute?
        get() = when (this) {
            REVIEW_DOCUMENTS -> DOCUMENTS
            REVIEW_PERIODS -> PERIODS
            else -> null
        }
}

const val DOCUMENT_REVIEW_ENTRY = "review-documents"

@Composable
fun SettingsScreen(
    settingsRepository: AppSettingsRepository,
    backupRepository: BackupRepository,
    documentStore: TaktDocumentStore,
    studyPlanRepository: StudyPlanRepository,
    universityAccountRepository: UniversityAccountRepository,
    authenticateDevice: DeviceAuthenticationRequest,
    appReleaseRepository: AppReleaseRepository,
    onBack: () -> Unit,
    onStartTour: () -> Unit = {},
    guidedPage: String? = null,
    onOpenPermissions: (() -> Unit)? = null,
) {
    val settings by settingsRepository.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val saves = rememberSaveAction()
    SaveErrorDialog(saves)
    val context = LocalContext.current
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var backupReview by remember { mutableStateOf<BackupReviewState?>(null) }
    var retryingMirror by remember { mutableStateOf(false) }
    var route by rememberSaveable {
        mutableStateOf(when (guidedPage) {
            "appearance" -> SettingsRoute.APPEARANCE
            "filters" -> SettingsRoute.TASKS
            "reminders" -> SettingsRoute.NOTIFICATIONS
            "periods" -> SettingsRoute.PERIODS
            "documents", DOCUMENT_REVIEW_ENTRY -> SettingsRoute.DOCUMENTS
            else -> SettingsRoute.ROOT
        })
    }
    val page = if (backupReview == null) route.reviewOrigin ?: route else route
    var routeChanges by remember { mutableStateOf(0) }
    val editablePeriods = remember(settings.semesterPeriods) {
        settings.semesterPeriods.mapValues { (_, period) ->
            period.copy(daysOff = emptyList(), timetableDaysOff = emptySet())
        }
            .filterValues { !it.isEmpty }
    }
    var periodDrafts by remember(editablePeriods) { mutableStateOf(editablePeriods) }
    fun navigate(next: SettingsRoute) {
        routeChanges++
        route = next
    }
    fun openReview(review: BackupReviewState, origin: SettingsRoute) {
        backupReview = review
        navigate(if (origin == SettingsRoute.PERIODS) SettingsRoute.REVIEW_PERIODS else SettingsRoute.REVIEW_DOCUMENTS)
    }
    val releaseState by appReleaseRepository.state.collectAsStateWithLifecycle()
    val hasUniversityAccount by universityAccountRepository.hasAccount.collectAsStateWithLifecycle()
    val uisPreview by universityAccountRepository.syncPreview.collectAsStateWithLifecycle()
    val uisSession by universityAccountRepository.session.state.collectAsStateWithLifecycle()
    val uisImport by universityAccountRepository.importProgress.collectAsStateWithLifecycle()
    val courses by remember(studyPlanRepository) { studyPlanRepository.observeCourses() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val documentStatus by documentStore.status.collectAsStateWithLifecycle()
    val unmigratedMaterials by documentStore.unmigratedMaterials.collectAsStateWithLifecycle()

    var openingReview by rememberSaveable { mutableStateOf(guidedPage == DOCUMENT_REVIEW_ENTRY) }
    fun reviewDocuments(initialSelection: Set<BackupSection> = emptySet()) {
        val origin = page
        val requestRoute = routeChanges
        scope.launch {
            try {
                val review = BackupReviewState(documentStore.readBackupForReview(),
                    BackupReviewSource.DOCUMENTS, initialSelection)
                if (requestRoute == routeChanges) openReview(review, origin)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (requestRoute == routeChanges) {
                    backupMessage = uiMessage(UiKey.FORMAT_RECOVERY_ERROR_VALUE, uiArg(failure.message.orEmpty()))
                }
            } finally {
                openingReview = false
            }
        }
    }

    if (openingReview) {
        LaunchedEffect(Unit) { reviewDocuments() }
        DocumentsSettingsPage(onBack = { openingReview = false; navigate(SettingsRoute.DOCUMENTS) }) {
            SectionCard {
                Text(t(UiKey.TEXT_CHECKING), style = MaterialTheme.typography.titleMedium)
                androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        return
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = runCatching {
                    val json = backupRepository.exportJson()
                    withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openOutputStream(uri)
                            ?: error(UiKey.TEXT_FAILED_TO_OPEN_FILE)
                        stream.bufferedWriter().use { it.write(json) }
                    }
                }
                backupMessage = if (result.isSuccess) {
                    uiMessage(UiKey.TEXT_BACKUP_SAVED)
                } else {
                    uiMessage(UiKey.FORMAT_EXPORT_ERROR, uiArg(result.exceptionOrNull()?.message ?: UiKey.TEXT_UNKNOWN_ERROR))
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val requestRoute = routeChanges
            scope.launch {
                val result = runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openInputStream(uri)
                            ?: error(UiKey.TEXT_FAILED_TO_OPEN_FILE)
                        stream.bufferedReader().use { it.readText() }
                    }
                    val localRaw = backupRepository.exportJson()
                    withContext(Dispatchers.Default) {
                        BackupReviewState(prepareBackupRestoreReview(localRaw, raw), BackupReviewSource.JSON_FILE)
                    }
                }
                result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                if (requestRoute != routeChanges) return@launch
                result.getOrNull()?.let { openReview(it, SettingsRoute.DOCUMENTS) }
                backupMessage = if (result.isSuccess) {
                    null
                } else {
                    uiMessage(UiKey.FORMAT_IMPORT_ERROR, uiArg(result.exceptionOrNull()?.message ?: UiKey.TEXT_UNKNOWN_ERROR))
                }
            }
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            val result = runCatching { documentStore.connect(uri) }
            backupMessage = when (result.getOrNull()) {
                DocumentSyncStatus.READY -> uiMessage(UiKey.TEXT_DOCUMENTS_TAKT_IS_CONNECTED_DATA_IS_SYNCHRONIZED_AUTOMATICALLY)
                DocumentSyncStatus.CONFLICT -> uiMessage(UiKey.TEXT_DIFFERENT_DATA_FOUND_CHOOSE_WHICH_VERSION_TO_KEEP)
                DocumentSyncStatus.MIRROR_PENDING -> null
                else -> uiMessage(UiKey.FORMAT_CONNECTION_ERROR_VALUE, uiArg(result.exceptionOrNull()?.message ?: UiKey.TEXT_UNKNOWN_ERROR))
            }
        }
    }

    if (page == SettingsRoute.APP_UPDATES) {
        AppUpdatesPage(appReleaseRepository, onBack = { navigate(SettingsRoute.ROOT) })
        return
    }
    if (page == SettingsRoute.APPEARANCE) {
        AppearanceSettingsPage(
            settings = settings,
            onBack = { navigate(SettingsRoute.ROOT) },
            onApply = { preview ->
                saves.launch {
                    settingsRepository.setAppearance(preview)
                    navigate(SettingsRoute.ROOT)
                }
            },
        )
        return
    }
    val reviewOrigin = page.reviewOrigin
    val review = backupReview
    if (reviewOrigin != null && review != null) {
        BackupReviewPage(review = review, onBack = {
            backupReview = null
            if (route.reviewOrigin != null) navigate(reviewOrigin)
        }, onApply = { selection ->
            val mirror = when {
                review.source == BackupReviewSource.DOCUMENTS -> documentStore.importSelectedFromDocuments(selection)
                documentStore.isConnected -> documentStore.importSelectedFromFile(selection)
                else -> {
                    backupRepository.importSelection(selection)
                    null
                }
            }
            backupMessage = when (mirror) {
                DocumentSyncStatus.READY -> uiMessage(UiKey.TEXT_SELECTED_DATA_APPLIED_AND_SAVED)
                DocumentSyncStatus.MIRROR_PENDING -> null
                else -> uiMessage(UiKey.TEXT_SELECTED_DATA_APPLIED)
            }
            if (mirror == DocumentSyncStatus.MIRROR_PENDING || mirror == DocumentSyncStatus.CONFLICT) {
                navigate(SettingsRoute.DOCUMENTS)
            }
        })
        return
    }
    if (page == SettingsRoute.LANGUAGE) {
        LanguageSettingsPage(
            selected = settings.language,
            courseNameLanguage = settings.courseNameLanguage,
            ukrainianFallback = settings.ukrainianCourseNameFallback,
            onBack = { navigate(SettingsRoute.ROOT) },
            onSelected = { language ->
                saves.queue { settingsRepository.setLanguage(language) }
            },
            onCourseNameSelected = { saves.queue { settingsRepository.setCourseNameLanguage(it) } },
            onUkrainianFallbackSelected = { saves.queue { settingsRepository.setUkrainianCourseNameFallback(it) } },
        )
        return
    }
    if (page == SettingsRoute.CALENDAR) {
        CalendarSettingsPage(
            settings = settings,
            onBack = { navigate(SettingsRoute.ROOT) },
            onCancellationStyle = { saves.queue { settingsRepository.setCancellationStyle(it) } },
            onShowHiddenLessons = { saves.queue { settingsRepository.setShowHiddenLessons(it) } },
            onParityOverride = { saves.queue { settingsRepository.setParityOverride(it) } },
            onWeekLayout = { saves.queue { settingsRepository.setWeekLayout(it) } },
            onExamLayout = { saves.queue { settingsRepository.setExamLayout(it) } },
        )
        return
    }

    if (page == SettingsRoute.NOTIFICATIONS) {
        NotificationsSettingsPage(settings.reminders,
            onChange = { saves.queue { settingsRepository.updateReminders(it) } },
            onBack = { navigate(SettingsRoute.ROOT) })
        return
    }
    if (page == SettingsRoute.TASKS) {
        TaskSettingsPage(
            filter = settings.homeWorkFilter,
            onBack = { navigate(SettingsRoute.ROOT) },
            onChange = { saves.queue { settingsRepository.setHomeWorkFilter(it) } },
        )
        return
    }
    if (page == SettingsRoute.PERIODS) {
        val currentSemester = settings.effectiveCurrentSemester(courses)
        SemesterPeriodsPage(
            semesters = (courses.map { it.semester } + settings.semesterPeriods.keys + listOfNotNull(currentSemester)).distinct().sorted(),
            currentSemester = currentSemester,
            savedPeriods = editablePeriods,
            drafts = periodDrafts,
            onDraftChange = { periodDrafts = it },
            onBack = {
                periodDrafts = editablePeriods
                navigate(SettingsRoute.ROOT)
            },
            message = backupMessage,
            onSave = { periods -> settingsRepository.updateSemesterPeriods { current ->
                (current.keys + periods.keys).associateWith { semester ->
                    (periods[semester] ?: SemesterPeriod()).copy(
                        daysOff = current[semester]?.daysOff.orEmpty(),
                        timetableDaysOff = current[semester]?.timetableDaysOff.orEmpty(),
                    )
                }
            } },
            onReviewDocuments = if (documentStore.isConnected) {
                { reviewDocuments(setOf(BackupSection.PERIODS)) }
            } else null,
        )
        return
    }
    if (page == SettingsRoute.UNIVERSITY_ACCOUNT) {
        UniversityAccountPage(
            repository = universityAccountRepository,
            authenticate = authenticateDevice,
            onBack = { navigate(SettingsRoute.ROOT) },
        )
        return
    }
    if (page == SettingsRoute.UIS_AUTO_SYNC) {
        val sessionSave = rememberSaveAction()
        SaveErrorDialog(sessionSave)
        UisAutoSyncSettingsPage(settings.uisAutoSync,
            onOpenPermissions = onOpenPermissions,
            account = universityAccountRepository,
            saves = sessionSave,
            onChange = { saves.queue { settingsRepository.setUisAutoSync(it) } },
            onBack = { navigate(SettingsRoute.ROOT) })
        return
    }

    if (page == SettingsRoute.DOCUMENTS) {
        DocumentsSettingsPage(onBack = { navigate(SettingsRoute.ROOT) }) {
            backupMessage?.let { reference ->
                val message = t(reference)
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (message.startsWith(t(UiKey.TEXT_ERROR))) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        SectionCard(modifier = Modifier.tourTarget("settings-documents")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(9.dp).background(
                    if (documentStatus == DocumentSyncStatus.READY) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error, CircleShape))
                Text(t(UiKey.DOCUMENTS_FOLDER), style = MaterialTheme.typography.titleMedium)
            }
            Text(
                when (documentStatus) {
                    DocumentSyncStatus.READY -> t(UiKey.TEXT_CONNECTED_SYNCHRONIZATION_IS_ACTIVE)
                    DocumentSyncStatus.CONFLICT -> t(UiKey.TEXT_THE_LOCAL_DATA_AND_THE_COPY_IN_DOCUMENTS_TAKT_ARE_DIFFERENT)
                    DocumentSyncStatus.ERROR -> t(UiKey.TEXT_SYNCHRONIZATION_ERROR_CHECK_FOLDER_ACCESS)
                    DocumentSyncStatus.MIRROR_PENDING -> t(UiKey.TEXT_BACKUP_APPLIED_MIRROR_PENDING)
                    DocumentSyncStatus.DISCONNECTED -> t(UiKey.TEXT_NOT_CONNECTED)
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (unmigratedMaterials > 0) {
                Text(
                    t(uiMessage(UiKey.FORMAT_COULD_NOT_COPY_VALUE_OLDER_MATERIALS_ADD_THEM_AGAIN_WHILE_THE_F1C08342, unmigratedMaterials)),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            OutlinedButton(onClick = { folderLauncher.launch(android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (documentStatus == DocumentSyncStatus.DISCONNECTED) t(UiKey.TEXT_CONNECT_DOCUMENTS) else t(UiKey.TEXT_CHANGE_FOLDER))
            }
            if (documentStatus == DocumentSyncStatus.MIRROR_PENDING) {
                Button(onClick = {
                    retryingMirror = true
                    scope.launch {
                        try {
                            when (documentStore.retryBackupMirror()) {
                                DocumentSyncStatus.READY -> backupMessage = uiMessage(UiKey.TEXT_SELECTED_DATA_APPLIED_AND_SAVED)
                                DocumentSyncStatus.CONFLICT -> backupMessage = uiMessage(UiKey.TEXT_SELECTED_DATA_APPLIED)
                                else -> Unit
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            backupMessage = uiMessage(UiKey.FORMAT_SAVE_ERROR_VALUE, uiArg(failure.message.orEmpty()))
                        } finally {
                            retryingMirror = false
                        }
                    }
                }, enabled = !retryingMirror, modifier = Modifier.fillMaxWidth()) {
                    Text(t(UiKey.TEXT_RETRY_BACKUP_MIRROR))
                }
            }
            if (documentStatus == DocumentSyncStatus.CONFLICT) {
                Button(onClick = { reviewDocuments() }, modifier = Modifier.fillMaxWidth()) {
                    Text(t(UiKey.TEXT_REVIEW_DIFFERENCES_WITH_DOCUMENTS_TAKT))
                }
                OutlinedButton(onClick = {
                    scope.launch {
                        backupMessage = runCatching { documentStore.saveCurrentToDocuments() }
                            .fold({ uiMessage(UiKey.TEXT_CURRENT_DATA_IS_RECORDED_IN_DOCUMENTS_TAKT) }, { uiMessage(UiKey.FORMAT_SAVE_ERROR_VALUE, uiArg(it.message.orEmpty())) })
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(t(UiKey.TEXT_REPLACE_THE_COPY_WITH_PHONE_DATA)) }
            }
        }
        SectionCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                Icon(Icons.Outlined.CloudUpload, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(t(UiKey.TEXT_BACKUP), style = MaterialTheme.typography.titleLarge)
            }
            Button(
                onClick = {
                    exportLauncher.launch("takt-backup-" + LocalDate.now() + ".json")
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Icon(Icons.Outlined.FileUpload, null)
                Spacer(Modifier.width(10.dp))
                Text(t(UiKey.TEXT_EXPORT_JSON), style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(
                onClick = {
                    importLauncher.launch(arrayOf("application/json", "text/plain"))
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Icon(Icons.Outlined.Restore, null)
                Spacer(Modifier.width(10.dp))
                Text(t(UiKey.TEXT_RESTORE_FROM_JSON), style = MaterialTheme.typography.titleMedium)
            }

        }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(
            title = t(UiKey.TEXT_SETTINGS),
            navigation = {
                TaktIconButton(Icons.AutoMirrored.Filled.ArrowBack, t(UiKey.ACTION_BACK), onBack)
            },
        )

        SettingsGroup(t(UiKey.TEXT_HELP)) {
            SettingsNavigationTile(title = t(UiKey.TEXT_TOUR_OF_TAKT),
                icon = Icons.Outlined.School, onClick = onStartTour)
        }
        SettingsGroup(t(UiKey.TEXT_FOR_YOURSELF)) {
        if (onOpenPermissions != null) SettingsNavigationTile(
            title = t(UiKey.TEXT_ANDROID_PERMISSIONS),
            icon = Icons.Outlined.Shield,
            onClick = onOpenPermissions,
        )
        SettingsNavigationTile(
            title = t(UiKey.TEXT_NOTIFICATIONS),
            icon = Icons.Outlined.Notifications,
            onClick = { navigate(SettingsRoute.NOTIFICATIONS) },
        )
        SettingsNavigationTile(
            title = t(UiKey.TEXT_APPEARANCE),
            icon = Icons.Outlined.Palette,
            onClick = { navigate(SettingsRoute.APPEARANCE) },
        )
        SettingsNavigationTile(
            title = t(UiKey.TEXT_LANGUAGE),
            icon = Icons.Outlined.Language,
            onClick = { navigate(SettingsRoute.LANGUAGE) },
        )
        SettingsNavigationTile(
            title = t(UiKey.TEXT_CALENDAR_AND_SCHEDULE),
            icon = Icons.Outlined.CalendarMonth,
            onClick = { navigate(SettingsRoute.CALENDAR) },
        )
        SettingsNavigationTile(
            title = t(UiKey.TEXT_STUDY_PERIODS),
            icon = Icons.Outlined.DateRange,
            onClick = { backupMessage = null; navigate(SettingsRoute.PERIODS) },
        )

        SettingsNavigationTile(
            title = t(UiKey.TEXT_TASKS),
            icon = Icons.Outlined.Checklist,
            onClick = { navigate(SettingsRoute.TASKS) },
        )

        }
        SettingsGroup(t(UiKey.TEXT_ACCOUNT)) {
        SettingsNavigationTile(
            title = t(UiKey.TEXT_UNIVERSITY_SYSTEM),
            subtitle = when {
                uisPreview != null -> t(UiKey.TEXT_UIS_CHANGES_TO_REVIEW)
                uisSession == com.kpyruy.takt.core.data.uis.UisResult.SECOND_FACTOR -> t(UiKey.TEXT_UIS_VERIFICATION_CODE_NEEDED)
                uisSession in setOf(com.kpyruy.takt.core.data.uis.UisResult.INVALID_CREDENTIALS,
                    com.kpyruy.takt.core.data.uis.UisResult.UNAVAILABLE,
                    com.kpyruy.takt.core.data.uis.UisResult.UNEXPECTED_RESPONSE) -> t(UiKey.TEXT_UIS_CHECK_FAILED)
                uisImport.error != null -> t(UiKey.TEXT_UIS_CHECK_FAILED)
                hasUniversityAccount -> t(UiKey.TEXT_UIS_CREDENTIALS_SAVED)
                else -> t(UiKey.TEXT_LOCAL_MODE)
            },
            icon = Icons.Outlined.AccountCircle,
            onClick = { navigate(SettingsRoute.UNIVERSITY_ACCOUNT) },
        )
        SettingsNavigationTile(
            title = t(UiKey.TEXT_AUTOMATIC_UIS_UPDATES),
            subtitle = t(UiKey.TEXT_PROGRESS) + ": " + t(settings.uisAutoSync.progress.label()) + " · " +
                t(UiKey.TEXT_TIMETABLE) + ": " + t(settings.uisAutoSync.timetable.label()),
            icon = Icons.Outlined.DateRange,
            onClick = { navigate(SettingsRoute.UIS_AUTO_SYNC) },
        )

        }
        SettingsSectionTitle(t(UiKey.TEXT_ASSESSMENT_7808EEEB))
        SectionCard {
            Text(t(UiKey.TEXT_STANDARD_SCALE), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("A" to "92+", "B" to "83+", "C" to "74+", "D" to "65+", "E" to "56+").forEach { (grade, threshold) ->
                    Column(Modifier.weight(1f).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(grade, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        Text(threshold, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(t(UiKey.FORMAT_FX_BELOW_56), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SettingsGroup(t(UiKey.TEXT_APP)) {
        SettingsNavigationTile(
            title = t(UiKey.TEXT_APP_UPDATES),
            subtitle = if (releaseState.availableUpdate != null) t(UiKey.TEXT_UPDATE_AVAILABLE) else "Takt " + releaseState.installedVersion,
            icon = Icons.Outlined.SystemUpdate,
            onClick = { navigate(SettingsRoute.APP_UPDATES) },
        )

        }
        SettingsGroup(t(UiKey.TEXT_DATA)) {
            SettingsNavigationTile("Documents/Takt", Icons.Outlined.Folder,
                onClick = { backupMessage = null; navigate(SettingsRoute.DOCUMENTS) },
                subtitle = t(when (documentStatus) {
                    DocumentSyncStatus.READY -> UiKey.TEXT_CONNECTED
                    DocumentSyncStatus.MIRROR_PENDING -> UiKey.TEXT_RETRY_BACKUP_MIRROR
                    else -> UiKey.TEXT_NOT_CONNECTED
                }))
        }
    }
}

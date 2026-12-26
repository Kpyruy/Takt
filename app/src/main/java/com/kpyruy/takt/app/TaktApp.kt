package com.kpyruy.takt.app

import com.kpyruy.takt.core.model.uiArg
import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.SideEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import com.kpyruy.takt.core.ui.motion.TaktMotion
import com.kpyruy.takt.core.model.ResolvedScheduleEvent
import com.kpyruy.takt.core.model.HomeWorkEntry
import com.kpyruy.takt.feature.calendar.ScheduleEventEditor
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Snackbar
import com.kpyruy.takt.feature.settings.DOCUMENT_REVIEW_ENTRY
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.CompositionLocalProvider
import com.kpyruy.takt.core.ui.components.LocalCourseIconKeys
import com.kpyruy.takt.core.ui.components.LocalCourseCodeKeys
import androidx.compose.runtime.Composable
import com.kpyruy.takt.core.ui.components.TaktContentBackdropHost
import com.kpyruy.takt.core.ui.components.captureTaktContentBackdrop
import androidx.compose.runtime.saveable.rememberSaveable
import com.kpyruy.takt.core.ui.components.ResolvedEventStateSaver
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.kpyruy.takt.core.data.AppReleaseRepository
import com.kpyruy.takt.feature.settings.AppUpdatePrompt
import com.kpyruy.takt.feature.settings.WhatsNewSheet
import com.kpyruy.takt.core.data.AppSettingsRepository
import com.kpyruy.takt.core.data.BackupRepository
import com.kpyruy.takt.core.data.TaktDocumentStore
import com.kpyruy.takt.core.data.DocumentSyncStatus
import com.kpyruy.takt.core.data.ExamRepository
import com.kpyruy.takt.core.data.supportsUisExams
import com.kpyruy.takt.core.data.findCourse
import com.kpyruy.takt.core.data.GradeRepository
import com.kpyruy.takt.core.data.PlanningSnapshot
import com.kpyruy.takt.core.data.ScheduleRepository
import com.kpyruy.takt.core.data.StudyContentRepository
import com.kpyruy.takt.core.data.StudyPlanRepository
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.data.uis.UisBackgroundState
import com.kpyruy.takt.core.data.TeachingAuthenticationRequired
import com.kpyruy.takt.core.data.TeachingSessionUnavailable
import com.kpyruy.takt.feature.settings.DeviceAuthenticationRequest
import com.kpyruy.takt.core.ui.components.LocalCourseColorKeys
import com.kpyruy.takt.core.ui.components.TaktFloatingAddFab
import com.kpyruy.takt.core.ui.components.TaktAddFab
import com.kpyruy.takt.core.ui.components.TaktBottomNavigation
import com.kpyruy.takt.core.ui.components.TaktNavItem
import com.kpyruy.takt.core.ui.components.TaktIcons
import com.kpyruy.takt.core.ui.components.SaveErrorDialog
import com.kpyruy.takt.core.ui.components.rememberSaveAction
import com.kpyruy.takt.core.ui.motion.rememberTaktHaptics
import com.kpyruy.takt.feature.calendar.CalendarScreen
import com.kpyruy.takt.feature.home.HomeScreen
import com.kpyruy.takt.feature.settings.SettingsScreen
import com.kpyruy.takt.feature.studyplan.StudiesScreen
import androidx.compose.ui.platform.LocalContext
import com.kpyruy.takt.feature.subjects.SubjectDetailScreen
import com.kpyruy.takt.feature.subjects.SubjectsScreen
import com.kpyruy.takt.feature.subjects.AddGradeItemSheet
import com.kpyruy.takt.feature.subjects.AddTaskSheet
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

private enum class Destination(val route: String, private val sourceLabel: String) {
    HOME("home", UiKey.TEXT_TODAY),
    CALENDAR("calendar", UiKey.TEXT_CALENDAR),
    SUBJECTS("subjects", UiKey.TEXT_SUBJECTS),
    PLAN("plan", UiKey.STUDIES_TITLE),

    ;
    val label: String get() = t(sourceLabel)
}

private const val SETTINGS_ROUTE = "settings"
private const val SUBJECT_ROUTE = "subject/{courseId}?tab={tab}"
private const val CREATE_ROUTE = "create/{type}?courseId={courseId}"

@Composable
fun TaktApp(
    planningSnapshot: StateFlow<PlanningSnapshot?>,
    repository: StudyPlanRepository,
    scheduleRepository: ScheduleRepository,
    gradeRepository: GradeRepository,
    studyContentRepository: StudyContentRepository,
    examRepository: ExamRepository,
    settingsRepository: AppSettingsRepository,
    backupRepository: BackupRepository,
    documentStore: TaktDocumentStore,
    universityAccountRepository: UniversityAccountRepository,
    authenticateDevice: DeviceAuthenticationRequest,
    appReleaseRepository: AppReleaseRepository,
    canShowReleaseNotes: Boolean,
    onStartTour: () -> Unit = {},
    onFirstContent: () -> Unit,
) {
    val releaseState by appReleaseRepository.state.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    var settingsEntryPage by remember { mutableStateOf<String?>(null) }
    val snapshotState = planningSnapshot.collectAsStateWithLifecycle()
    val availableCourses by remember(snapshotState) {
        derivedStateOf(structuralEqualityPolicy()) { snapshotState.value?.courses }
    }
    val courses = availableCourses
    if (courses == null) {
        TaktLaunchScreen()
        return
    }
    SideEffect(onFirstContent)
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: Destination.HOME.route
    var studiesDetailVisible by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val showRootNavigation = Destination.entries.any { it.route == currentRoute } && !(currentRoute == Destination.PLAN.route && studiesDetailVisible)
    val courseIconKeys = remember(courses) { courses.associate { it.id to it.iconKey } }
    val courseCodeKeys = remember(courses) { courses.associate { it.id to it.code } }
    val courseColorKeys = remember(courses) { courses.associate { it.id to it.colorKey } }
    val scope = rememberCoroutineScope()
    val uisAccount by universityAccountRepository.hasAccount.collectAsStateWithLifecycle()
    val accessReview = remember(context) { PermissionReview(context) }
    var missing by remember { mutableStateOf(emptySet<String>()) }
    var showAccess by rememberSaveable { mutableStateOf(false) }
    fun refreshAccess() {
        val system = missingAccess(context, uisAccount)
        missing = if (uisAccount && universityAccountRepository.backgroundState.value == UisBackgroundState.OFF)
            system + UiKey.UIS_BACKGROUND_TITLE else system
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refreshAccess()
        if (!showAccess && showRootNavigation && accessReview.needsReview(missing)) {
            showAccess = true
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val documentStatus by documentStore.status.collectAsStateWithLifecycle()
    val uisPreview by universityAccountRepository.syncPreview.collectAsStateWithLifecycle()
    val unmigratedMaterials by documentStore.unmigratedMaterials.collectAsStateWithLifecycle()
    fun openDocuments(conflict: Boolean) {
        settingsEntryPage = if (conflict) DOCUMENT_REVIEW_ENTRY else "documents"
        navController.navigate(SETTINGS_ROUTE)
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            runCatching { documentStore.connect(uri) }
                .onSuccess { status ->
                    if (status == DocumentSyncStatus.CONFLICT) openDocuments(conflict = true)
                }
                .onFailure { error ->
                    snackbarHostState.showSnackbar(t(uiMessage(UiKey.FORMAT_COULD_NOT_CONNECT_DOCUMENTS_VALUE, uiArg(error.message.orEmpty()))))
                }
        }
    }

    LaunchedEffect(documentStore, documentStatus, showAccess, releaseState.showWhatsNew) {
        if (showAccess || releaseState.showWhatsNew) return@LaunchedEffect
        delay(1500)
        if (!documentStore.isConnected) {
            val result = snackbarHostState.showSnackbar(DocumentNotice.CONNECT)
            if (result == SnackbarResult.ActionPerformed) folderPicker.launch(null)
        }
    }
    LaunchedEffect(documentStatus) {
        if (documentStatus == DocumentSyncStatus.CONFLICT || documentStatus == DocumentSyncStatus.ERROR) {
            val conflict = documentStatus == DocumentSyncStatus.CONFLICT
            val result = snackbarHostState.showSnackbar(
                if (conflict) DocumentNotice.CONFLICT else DocumentNotice.ERROR
            )
            if (result == SnackbarResult.ActionPerformed) openDocuments(conflict)
        }
    }
    LaunchedEffect(unmigratedMaterials) {
        if (unmigratedMaterials > 0) {
            val result = snackbarHostState.showSnackbar(
                message = t(uiMessage(UiKey.FORMAT_COULD_NOT_COPY_VALUE_OLDER_MATERIALS, unmigratedMaterials)),
                actionLabel = t(UiKey.WORK_DETAILS),
                duration = SnackbarDuration.Indefinite,
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) navController.navigate(SETTINGS_ROUTE)
        }
    }
    LaunchedEffect(uisPreview) {
        if (uisPreview != null && currentRoute != SETTINGS_ROUTE) {
            val result = snackbarHostState.showSnackbar(
                message = t(UiKey.TEXT_UIS_FOUND_CHANGES_TO_REVIEW),
                actionLabel = t(UiKey.TEXT_REVIEW),
                duration = SnackbarDuration.Indefinite,
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) navController.navigate(SETTINGS_ROUTE)
        }
    }

    var showGlobalAdd by remember { mutableStateOf(false) }
    val addSelected = com.kpyruy.takt.core.ui.components.rememberAddSelection(showGlobalAdd)
    var courseSelectionFor by remember { mutableStateOf<CreateItemType?>(null) }

    fun openCourse(courseId: String) {
        navController.navigate("subject/$courseId")
    }

    fun startCreate(
        type: CreateItemType,
        courseId: String? = null,
    ) {
        if (type == CreateItemType.COURSE && uisAccount) return
        showGlobalAdd = false
        if (type.requiresCourse && courseId == null) {
            courseSelectionFor = type
            return
        }

        val route = buildString {
            append("create/")
            append(type.name)
            if (courseId != null) {
                append("?courseId=")
                append(Uri.encode(courseId))
            }
        }
        navController.navigate(route)
    }

    var actionEvent by rememberSaveable(stateSaver = ResolvedEventStateSaver) { mutableStateOf<ResolvedScheduleEvent?>(null) }

    fun navigateRoot(destination: Destination) {
        // Read the live destination: a stale composition must not push the same root twice.
        if (destination.route == navController.currentBackStackEntry?.destination?.route) return
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val navItems = Destination.entries.map { destination ->
        val icon = when (destination) {
            Destination.HOME -> TaktIcons.Home
            Destination.CALENDAR -> TaktIcons.Calendar
            Destination.SUBJECTS -> TaktIcons.Book
            Destination.PLAN -> TaktIcons.Progress
        }
        TaktNavItem(
            label = destination.label,
            icon = icon,
            selected = currentRoute == destination.route,
            onClick = {
                showGlobalAdd = false
                navigateRoot(destination)
            },
        )
    }

    val notesVersion = releaseState.whatsNewVersion
    if (notesVersion != null && releaseState.showWhatsNew) {
        if (canShowReleaseNotes) WhatsNewSheet(notesVersion, onDismiss = appReleaseRepository::dismissWhatsNew)
    } else if (showAccess) {
        if (canShowReleaseNotes) PermissionGuide(universityAccountRepository, uisAccount, missing, ::refreshAccess) {
            refreshAccess()
            accessReview.acknowledge(missing)
            showAccess = false
        }
    } else if (currentRoute != SETTINGS_ROUTE) {
        releaseState.promptUpdate?.let { release ->
            AppUpdatePrompt(release = release, onDismiss = appReleaseRepository::dismissUpdate)
        }
    }

    CompositionLocalProvider(LocalCourseIconKeys provides courseIconKeys, LocalCourseCodeKeys provides courseCodeKeys, LocalCourseColorKeys provides courseColorKeys) {
    actionEvent?.let { event ->
        ScheduleEventEditor(event, scheduleRepository, courses, onDismiss = { actionEvent = null })
    }
    TaktContentBackdropHost {
    Scaffold(
        snackbarHost = {
            if (currentRoute != SETTINGS_ROUTE) SnackbarHost(snackbarHostState) { data ->
                val notice = data.visuals
                if (notice is DocumentNotice) DocumentNoticeCard(data, notice) else Snackbar(data)
            }
        },
        floatingActionButton = {
            if (showRootNavigation && snapshotState.value!!.settings.addButtonPlacement == com.kpyruy.takt.core.model.AddButtonPlacement.FLOATING)
                TaktFloatingAddFab(selected = addSelected) { showGlobalAdd = true }
        },
        containerColor = Color.Transparent,
        bottomBar = {
            if (showRootNavigation) {
                TaktBottomNavigation(
                    items = navItems,
                    centerSelected = addSelected,
                    centerContent = if (snapshotState.value!!.settings.addButtonPlacement == com.kpyruy.takt.core.model.AddButtonPlacement.CENTER)
                        ({ TaktAddFab(selected = addSelected) { showGlobalAdd = true } }) else null,
                )
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Destination.HOME.route,
            enterTransition = {
                val from = Destination.entries.indexOfFirst { it.route == initialState.destination.route }
                val to = Destination.entries.indexOfFirst { it.route == targetState.destination.route }
                if (from >= 0 && to >= 0) slideInHorizontally(TaktMotion.menu()) { if (to > from) it else -it }
                else fadeIn(TaktMotion.fast())
            },
            exitTransition = {
                val from = Destination.entries.indexOfFirst { it.route == initialState.destination.route }
                val to = Destination.entries.indexOfFirst { it.route == targetState.destination.route }
                if (from >= 0 && to >= 0) slideOutHorizontally(TaktMotion.menu()) { if (to > from) -it else it }
                else fadeOut(TaktMotion.fast())
            },
            modifier = Modifier.padding(if (showRootNavigation) androidx.compose.foundation.layout.PaddingValues(
                top = padding.calculateTopPadding(), bottom = 0.dp) else padding)
                .consumeWindowInsets(padding).captureTaktContentBackdrop(enabled = showRootNavigation).testTag("root-content"),
        ) {
            composable(Destination.HOME.route) {
                val examRegistrations by universityAccountRepository.examRegistrations.collectAsStateWithLifecycle()
                val examAttempts by universityAccountRepository.examAttempts.collectAsStateWithLifecycle()
                val examAccountGeneration by universityAccountRepository.examAccountGeneration.collectAsStateWithLifecycle()
                var cancelExamId by remember(examAccountGeneration) { mutableStateOf<String?>(null) }
                var cancellingExam by remember { mutableStateOf(false) }
                var editingTaskId by rememberSaveable { mutableStateOf<String?>(null) }
                var editingAssessmentId by rememberSaveable { mutableStateOf<String?>(null) }
                val saves = rememberSaveAction()
                val haptics = rememberTaktHaptics()
                HomeScreen(
                    reportGrades = gradeRepository,
                    allowReportInvite = canShowReleaseNotes && !showAccess && !releaseState.showWhatsNew &&
                        releaseState.promptUpdate == null && !showGlobalAdd && actionEvent == null &&
                        editingTaskId == null && editingAssessmentId == null && cancelExamId == null,
                    planningSnapshot = planningSnapshot,
                    studyContentRepository = studyContentRepository,
                    settingsRepository = settingsRepository,
                    onOpenSettings = { navController.navigate(SETTINGS_ROUTE) },
                    onAddCourse = { startCreate(CreateItemType.COURSE) },
                    allowCourseCreation = !uisAccount,
                    onOpenCourse = ::openCourse,
                    onOpenAssessment = { editingAssessmentId = it.id },
                    onEventLongClick = { actionEvent = it },
                    onEditTask = { editingTaskId = it.id },
                    registeredExams = if (uisAccount) examRegistrations else emptyList(),
                    examAttempts = if (uisAccount) examAttempts else emptyList(),
                    onOpenExamTerms = { course -> startCreate(CreateItemType.EXAM, course.id) },
                    onCancelExam = { term -> if (!cancellingExam) cancelExamId = term.id },
                    onDeleteWork = { entry -> saves.queue {
                        when (entry) {
                            is HomeWorkEntry.Task -> studyContentRepository.deleteTask(entry.value.id)
                            is HomeWorkEntry.Graded -> gradeRepository.deleteItem(entry.value.id)
                        }
                    } },
                )
                val cancelTerm = examRegistrations.firstOrNull { it.id == cancelExamId && it.registered && it.canCancel }
                val cancelCourse = cancelTerm?.findCourse(courses)
                if (uisAccount && cancelTerm != null && cancelCourse != null) {
                    UisExamCancellationDialog(cancelCourse, cancelTerm, onDismiss = { cancelExamId = null }, onConfirm = {
                        cancelExamId = null
                        cancellingExam = true
                        scope.launch {
                            val message = try {
                                val result = withExamDeviceAuthentication(authenticateDevice) {
                                    universityAccountRepository.setExamRegistration(cancelCourse, cancelTerm, register = false)
                                }
                                result.errorLabel().also { if (it == null) haptics.confirm() }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: TeachingAuthenticationRequired) {
                                UiKey.TEXT_SIGN_IN_TO_UIS_OR_ENTER_THE_VERIFICATION_CODE_IN_SETTINGS
                            } catch (_: TeachingSessionUnavailable) {
                                UiKey.TEXT_SIGN_IN_TO_UIS_OR_ENTER_THE_VERIFICATION_CODE_IN_SETTINGS
                            } catch (_: Exception) {
                                UiKey.UIS_EXAM_NOT_CONFIRMED
                            } finally {
                                cancellingExam = false
                            }
                            if (message != null) snackbarHostState.showSnackbar(t(message), withDismissAction = true)
                        }
                    })
                }
                SaveErrorDialog(saves)
                if (editingTaskId != null) {
                    snapshotState.value?.tasks?.firstOrNull { it.id == editingTaskId }?.let { task ->
                        AddTaskSheet(task.courseId, task,
                            onDismiss = { editingTaskId = null },
                            onSave = { updated -> saves.launch {
                                studyContentRepository.upsertTask(updated)
                                haptics.confirm()
                                editingTaskId = null
                            } },
                        )
                    }
                }
                if (editingAssessmentId != null) {
                    val planning = snapshotState.value
                    val assessment = planning?.assessments?.firstOrNull { it.id == editingAssessmentId }
                    val course = assessment?.let { item -> courses.firstOrNull { it.id == item.courseId } }
                    if (assessment != null && course != null) {
                        val settings = planning.settings
                        AddGradeItemSheet(
                            courseId = course.id,
                            academicSemester = settings.academicSemester(course, settings.effectiveCurrentSemester(courses)),
                            scheduleRepository = scheduleRepository,
                            settingsRepository = settingsRepository,
                            initialItem = assessment,
                            onDismiss = { editingAssessmentId = null },
                            onSave = { updated -> saves.launch {
                                gradeRepository.upsertItem(updated)
                                haptics.confirm()
                                editingAssessmentId = null
                            } },
                        )
                    }
                }
            }
            composable(Destination.CALENDAR.route) {
                val examRegistrations by universityAccountRepository.examRegistrations.collectAsStateWithLifecycle()
                val examAttempts by universityAccountRepository.examAttempts.collectAsStateWithLifecycle()
                val calendarExams = remember(examRegistrations, examAttempts) {
                    (examRegistrations + examAttempts.map { it.term }).distinctBy { it.id }
                }
                CalendarScreen(
                    planningSnapshot = planningSnapshot,
                    registeredExams = calendarExams,
                    onOpenExam = { courseId -> navController.navigate("subject/${Uri.encode(courseId)}?tab=exam") },
                    studyContentRepository = studyContentRepository,
                    onOpenCourse = ::openCourse,
                    onOpenAssessment = { item ->
                        navController.navigate("subject/${Uri.encode(item.courseId)}?tab=tasks")
                    },
                    onEventLongClick = { actionEvent = it },
                    settingsRepository = settingsRepository,
                )
            }
            composable(Destination.SUBJECTS.route) {
                SubjectsScreen(
                    showAddButton = false,
                    planning = snapshotState.value,
                    repository = repository,
                    gradeRepository = gradeRepository,
                    studyContentRepository = studyContentRepository,
                    onCourseClick = ::openCourse,
                    onAddCourse = { startCreate(CreateItemType.COURSE) },
                    allowCourseCreation = !uisAccount,
                    settingsRepository = settingsRepository,
                    onOpenSettings = { navController.navigate(SETTINGS_ROUTE) },
                )
            }
            composable(Destination.PLAN.route) {
                StudiesScreen(
                    repository = repository,
                    gradeRepository = gradeRepository,
                    settingsRepository = settingsRepository,
                    universityAccountRepository = universityAccountRepository,
                    studentHubRepository = universityAccountRepository.studentHubRepository,
                    planning = snapshotState.value,
                    onCourseClick = ::openCourse,
                    onAddCourse = { startCreate(CreateItemType.COURSE) },
                    onOpenSettings = { navController.navigate(SETTINGS_ROUTE) },
                    onDetailChanged = { studiesDetailVisible = it },
                    onOpenPaymentRecord = { url ->
                        val target = Uri.parse(url)
                        if (target.scheme == "https" && target.host == "is.stuba.sk" && target.path == "/auth/student/financovani.pl")
                            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, target)) }
                                .onFailure { scope.launch { snackbarHostState.showSnackbar(t(UiKey.TEXT_COULD_NOT_OPEN_THE_LINK)) } }
                    },
                )
            }
            composable(SETTINGS_ROUTE) {
                val requestedPage = remember { settingsEntryPage }
                LaunchedEffect(Unit) { settingsEntryPage = null }
                SettingsScreen(
                    settingsRepository = settingsRepository,
                    backupRepository = backupRepository,
                    documentStore = documentStore,
                    studyPlanRepository = repository,
                    universityAccountRepository = universityAccountRepository,
                    authenticateDevice = authenticateDevice,
                    appReleaseRepository = appReleaseRepository,
                    onBack = { navController.popBackStack() },
                    onStartTour = onStartTour,
                    guidedPage = requestedPage,
                    onOpenPermissions = { refreshAccess(); showAccess = true },
                )
            }
            composable(
                route = SUBJECT_ROUTE,
                arguments = listOf(navArgument("courseId") { type = NavType.StringType }, navArgument("tab") { type = NavType.StringType; defaultValue = "overview" }),
            ) { entry ->
                val courseId = entry.arguments?.getString("courseId").orEmpty()
                val resolvedCourse by remember(repository, courseId) { repository.observeCourse(courseId) }
                    .collectAsStateWithLifecycle(initialValue = null)
                val resolvedId = resolvedCourse?.id ?: courseId
                val examRegistrations by universityAccountRepository.examRegistrations.collectAsStateWithLifecycle()
                val examAttempts by universityAccountRepository.examAttempts.collectAsStateWithLifecycle()
                val subjectExams = remember(examRegistrations, courses, resolvedId) {
                    examRegistrations.filter { it.findCourse(courses)?.id == resolvedId }
                }
                val subjectAttempts = remember(examAttempts, courses, resolvedId) {
                    examAttempts.filter { it.term.findCourse(courses)?.id == resolvedId }
                }
                // Keep this entry's saved tab and open draft; old route arguments resolve through durable aliases.
                SubjectDetailScreen(
                    repository = repository,
                    gradeRepository = gradeRepository,
                    scheduleRepository = scheduleRepository,
                    settingsRepository = settingsRepository,
                    studyContentRepository = studyContentRepository,
                    examRepository = examRepository,
                    documentStore = documentStore,
                    uisManaged = uisAccount,
                    courseId = resolvedId,
                    registeredExams = subjectExams,
                    examAttempts = subjectAttempts,
                    planning = snapshotState.value,
                    onOpenExamTerms = if (uisAccount && resolvedCourse?.supportsUisExams() == true) {
                        { startCreate(CreateItemType.EXAM, resolvedId) }
                    } else null,
                    teachingRepository = universityAccountRepository.teachingRepository,
                    courseDocumentsRepository = universityAccountRepository.courseDocumentsRepository,
                    authenticateTeaching = authenticateDevice,
                    onOpenUisSettings = { settingsEntryPage = null; navController.navigate(SETTINGS_ROUTE) },
                    onOpenDocumentSettings = { settingsEntryPage = "documents"; navController.navigate(SETTINGS_ROUTE) },
                    initialTab = when (entry.arguments?.getString("tab")) {
                        "tasks", "grades" -> "tasks"
                        "exam" -> "exam"
                        else -> "overview"
                    },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = CREATE_ROUTE,
                arguments = listOf(
                    navArgument("type") { type = NavType.StringType },
                    navArgument("courseId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val type = runCatching {
                    CreateItemType.valueOf(entry.arguments?.getString("type").orEmpty())
                }.getOrNull()
                val requestedCourseId = entry.arguments?.getString("courseId")
                val resolvedCourse by remember(repository, requestedCourseId) {
                    requestedCourseId?.let(repository::observeCourse) ?: kotlinx.coroutines.flow.flowOf(null)
                }.collectAsStateWithLifecycle(initialValue = null)
                val courseId = resolvedCourse?.id ?: requestedCourseId

                if (type != null) {
                    CreateItemScreen(
                        courses = courses,
                        type = type,
                        studyPlanRepository = repository,
                        courseId = courseId,
                        scheduleRepository = scheduleRepository,
                        settingsRepository = settingsRepository,
                        gradeRepository = gradeRepository,
                        studyContentRepository = studyContentRepository,
                        documentStore = documentStore,
                        universityAccountRepository = universityAccountRepository,
                        authenticateDevice = authenticateDevice,
                        onOpenUisSettings = { settingsEntryPage = null; navController.navigate(SETTINGS_ROUTE) },
                        onBack = { navController.popBackStack() },
                        onSaved = { navController.popBackStack() },
                    )
                }
            }
        }
    }

    }

    }
    if (showGlobalAdd) {
        GlobalAddSheet(
            allowCourseCreation = !uisAccount,
            onDismiss = { showGlobalAdd = false },
            onCreate = { type -> startCreate(type) },
        )
    }

    courseSelectionFor?.let { type ->
        SelectCourseSheet(
            courses = courses,
            onDismiss = { courseSelectionFor = null },
            onSelected = { course ->
                courseSelectionFor = null
                startCreate(type, course.id)
            },
        )
    }

}

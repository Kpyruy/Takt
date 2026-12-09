package com.kpyruy.takt.app

import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.TeachingAuthenticationRequired
import com.kpyruy.takt.core.data.TeachingSessionUnavailable
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.UisExamAttempt
import com.kpyruy.takt.core.data.UisAutoExamPlan
import com.kpyruy.takt.core.data.AndroidReminderPermissions
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.data.attemptNumber
import com.kpyruy.takt.core.data.findCourse
import com.kpyruy.takt.core.data.uisExamNow
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.ExamLayout
import com.kpyruy.takt.core.model.GradeLetter
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.ui.components.ScreenHeader
import com.kpyruy.takt.core.ui.components.SectionCard
import com.kpyruy.takt.core.ui.components.ExamDateCard
import com.kpyruy.takt.core.ui.components.ExamDateHeading
import com.kpyruy.takt.core.ui.components.ExamAttemptResult
import com.kpyruy.takt.core.ui.components.ExamRegistrationStatus
import com.kpyruy.takt.core.ui.components.TaktIconButton
import com.kpyruy.takt.core.ui.components.glassSurface
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.motion.rememberTaktHaptics
import com.kpyruy.takt.feature.settings.DeviceAuthenticationRequest
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun UisExamTermsScreen(
    course: Course,
    courses: List<Course>,
    account: UniversityAccountRepository,
    layout: ExamLayout,
    authenticateDevice: DeviceAuthenticationRequest?,
    onBack: () -> Unit,
    onOpenUisSettings: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberTaktHaptics()
    val examAttempts by account.examAttempts.collectAsStateWithLifecycle()
    val autoPlans by account.autoExamPlans.collectAsStateWithLifecycle()
    val planned = autoPlans.firstOrNull { it.courseId == course.id }
    val context = LocalContext.current
    var terms by remember(course.id, account) { mutableStateOf(emptyList<UisExamTerm>()) }
    var fresh by remember(course.id, account) { mutableStateOf(false) }
    var error by remember(course.id) { mutableStateOf<String?>(null) }
    var requiresSignIn by remember(course.id, account) { mutableStateOf(false) }
    var busy by remember(course.id) { mutableStateOf(false) }
    var applying by remember(course.id) { mutableStateOf(false) }
    var confirm by remember(course.id) { mutableStateOf<UisExamTerm?>(null) }
    var permissions by remember(context) { mutableStateOf(AndroidReminderPermissions.read(context)) }
    LifecycleResumeEffect(context) {
        permissions = AndroidReminderPermissions.read(context)
        onPauseOrDispose {}
    }

    fun changePlan(term: UisExamTerm, cancel: Boolean) {
        scope.launch {
            try {
                if (cancel) account.cancelAutoExam(term.id) else account.scheduleAutoExam(course, term)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = UiKey.UIS_AUTO_EXAM_SAVE_FAILED
            }
        }
    }

    suspend fun load(refreshDurations: Boolean = false) {
        if (busy) return
        busy = true
        fresh = false
        error = null
        requiresSignIn = false
        try {
            terms = account.cachedExamTerms(course, courses)
            val result = withExamDeviceAuthentication(authenticateDevice) { account.loadExamTerms(course, refreshDurations) }
            terms = result.terms
            requiresSignIn = result.requiresSignIn
            fresh = !requiresSignIn
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: TeachingAuthenticationRequired) {
            requiresSignIn = true
        } catch (_: TeachingSessionUnavailable) {
            requiresSignIn = true
        } catch (_: Exception) {
            error = UiKey.UIS_EXAM_LOAD_FAILED
        } finally {
            busy = false
        }
    }

    fun changeRegistration(term: UisExamTerm) {
        if (busy || !fresh) return
        busy = true
        applying = true
        fresh = false
        error = null
        scope.launch {
            try {
                val result = withExamDeviceAuthentication(authenticateDevice) { account.setExamRegistration(course, term, !term.registered) }
                terms = result.terms
                requiresSignIn = result.requiresSignIn
                fresh = !requiresSignIn
                error = result.errorLabel()
                if (error == null) haptics.confirm()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                terms = account.cachedExamTerms(course, courses)
                requiresSignIn = failure is TeachingAuthenticationRequired || failure is TeachingSessionUnavailable
                error = UiKey.UIS_EXAM_NOT_CONFIRMED
            } finally {
                applying = false
                busy = false
            }
        }
    }

    BackHandler(enabled = applying) {}
    LaunchedEffect(course.id, account) { load() }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenHeader(title = t(UiKey.UIS_EXAM_TERMS), subtitle = course.title,
            navigation = { TaktIconButton(Icons.AutoMirrored.Filled.ArrowBack, t(UiKey.ACTION_BACK), onBack, enabled = !applying) },
            action = { TaktIconButton(Icons.Outlined.Refresh, t(UiKey.UIS_EXAM_REFRESH),
                onClick = { scope.launch { load(refreshDurations = true) } }, enabled = !busy) })
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (planned != null && (!permissions.exactAlarmsAllowed || !permissions.notificationsAllowed)) {
            SectionCard {
                if (!permissions.exactAlarmsAllowed) {
                    TextButton(onClick = { context.startActivity(AndroidReminderPermissions.exactAlarmSettingsIntent(context)) }) {
                        Text(t(UiKey.UIS_AUTO_EXAM_EXACT))
                    }
                }
                if (!permissions.notificationsAllowed) {
                    TextButton(onClick = { context.startActivity(AndroidReminderPermissions.notificationSettingsIntent(context)) }) {
                        Text(t(UiKey.TEXT_ALLOW_NOTIFICATIONS))
                    }
                }
            }
        }
        if (error != null || requiresSignIn) {
            SectionCard {
                error?.let { Text(t(it), color = MaterialTheme.colorScheme.error) }
                if (requiresSignIn) {
                    Text(t(UiKey.TEXT_SIGN_IN_TO_UIS_OR_ENTER_THE_VERIFICATION_CODE_IN_SETTINGS), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onOpenUisSettings) { Text(t(UiKey.TEXT_SIGN_IN_TO_UIS)) }
                } else {
                    TextButton(onClick = { scope.launch { load(refreshDurations = true) } }) { Text(t(UiKey.UIS_EXAM_REFRESH)) }
                }
            }
        }
        val now = uisExamNow()
        val ended = terms.filter { it.registered && it.isExam && it.hasEnded(now) }.map { UisExamAttempt(it) }
        val pastAttempts = examAttempts.filter { it.grade != null || it.term.hasEnded(now) }
        val history = remember(pastAttempts, ended, courses, course.id) {
            val saved = pastAttempts.filter { it.term.findCourse(courses)?.id == course.id }
            (saved + ended).distinctBy { it.term.id }.sortedByDescending { it.term.start }
        }
        val ordered = remember(terms, history, planned) {
            val pastIds = history.mapTo(mutableSetOf()) { it.term.id }
            (terms + listOfNotNull(planned?.term)).distinctBy { it.id }
                .filterNot { it.id in pastIds }.sortedBy { it.start }
        }
        val enabled = fresh && !busy
        val termContent: @Composable (UisExamTerm) -> Unit = { term ->
            val plan = planned?.takeIf { it.term.id == term.id }
            val canPlan = enabled && planned == null && term.isExam && !term.conflictsWithRegistration &&
                !term.registered && term.registrationOpens?.isAfter(now) == true
            ExamTermCard(term, layout, enabled && terms.any { it.id == term.id },
                plan = plan, onPlan = if (plan != null || canPlan) ({ changePlan(term, cancel = plan != null) }) else null,
                onAction = { if (term.registered) confirm = term else changeRegistration(term) })
        }
        LazyColumn(Modifier.weight(1f).testTag("uis-exam-terms"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (fresh && ordered.isEmpty() && history.isEmpty()) item { Text(t(UiKey.UIS_EXAM_NO_TERMS)) }
            if (layout == ExamLayout.AGENDA) {
                ordered.groupBy { it.start.toLocalDate() }.forEach { (date, group) ->
                    item(key = "date-$date") { ExamDateHeading(date) }
                    items(group, key = { it.id }) { termContent(it) }
                }
            } else {
                items(ordered, key = { it.id }) { termContent(it) }
            }
            if (history.isNotEmpty()) {
                item(key = "exam-history") {
                    Text(t(UiKey.UIS_EXAM_HISTORY), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.testTag("uis-exam-history"))
                }
                items(history, key = { "past-${it.term.id}" }) { attempt ->
                    if (layout == ExamLayout.AGENDA) ExamDateHeading(attempt.term.start.toLocalDate())
                    ExamTermCard(attempt.term, layout, enabled = false,
                        number = history.attemptNumber(attempt.term), grade = attempt.grade)
                }
            }
        }
    }
    confirm?.let { term ->
        UisExamCancellationDialog(course, term, onDismiss = { confirm = null }, onConfirm = {
            confirm = null
            changeRegistration(term)
        })
    }

}

@Composable
private fun ExamTermCard(term: UisExamTerm, layout: ExamLayout, enabled: Boolean,
    number: Int? = null, grade: GradeLetter? = null, plan: UisAutoExamPlan? = null,
    onPlan: (() -> Unit)? = null, onAction: () -> Unit = {}) {
    val form = when (term.form?.lowercase()) {
        "written" -> t(UiKey.UIS_EXAM_WRITTEN)
        "oral" -> t(UiKey.UIS_EXAM_ORAL)
        "practical" -> t(UiKey.UIS_EXAM_PRACTICAL)
        "e-test" -> t(UiKey.UIS_EXAM_E_TEST)
        else -> term.form
    }
    val label = when {
        term.kind.startsWith("exam precondition", ignoreCase = true) -> t(UiKey.UIS_EXAM_PRECONDITION)
        term.isExam -> form ?: t(UiKey.TEXT_EXAM)
        else -> form ?: term.kind
    }
    val cancelAction: (@Composable () -> Unit)? = if (number == null && term.registered && term.canCancel) {
        {
            TaktIconButton(Icons.AutoMirrored.Outlined.ExitToApp, t(UiKey.UIS_EXAM_UNREGISTER), onAction,
                modifier = Modifier.testTag("uis-exam-cancel-${term.id}"), enabled = enabled,
                shape = MaterialTheme.shapes.small)
        }
    } else null
    ExamDateCard(term.start, term.end, term.displayRoom, label, layout,
        Modifier.testTag("uis-exam-term-${term.id}"), registered = term.registered && number == null, registrationAction = cancelAction,
        places = term.places) {
        when {
            number != null -> {
                Text(t(uiMessage(UiKey.UIS_EXAM_ATTEMPT_NUMBER, number)), style = MaterialTheme.typography.titleSmall)
                ExamAttemptResult(grade)
            }
            term.registered -> Unit
            term.canRegister -> {
                val shape = RoundedCornerShape(percent = 50)
                TextButton(onClick = onAction, enabled = enabled, shape = shape,
                    modifier = Modifier.fillMaxWidth().testTag("uis-exam-register-${term.id}"),
                    contentPadding = PaddingValues(0.dp)) {
                    Row(Modifier.fillMaxWidth().glassSurface(shape).padding(horizontal = 13.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(16.dp))
                        Text(t(UiKey.UIS_EXAM_REGISTER))
                    }
                }
            }
            else -> {
                val now = LocalDateTime.now(ZoneId.of("Europe/Bratislava"))
                val opens = term.registrationOpens?.takeIf { it.isAfter(now) }
                ExamRegistrationStatus(registered = false, detail = opens?.let {
                    t(uiMessage(UiKey.UIS_EXAM_OPENS_SHORT, it.format(DateTimeFormatter.ofPattern("d MMM · HH:mm", TaktI18n.locale))))
                })
                if (term.conflictsWithRegistration || opens == null) {
                    Text(t(if (term.conflictsWithRegistration) UiKey.UIS_EXAM_CONFLICT else UiKey.UIS_EXAM_UNAVAILABLE),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (onPlan != null) {
            if (plan != null) {
                val date = requireNotNull(plan.term.registrationOpens)
                    .format(DateTimeFormatter.ofPattern("d MMM · HH:mm", TaktI18n.locale))
                Text(if (plan.needsSignIn) t(UiKey.UIS_AUTO_EXAM_SIGN_IN) else t(uiMessage(UiKey.UIS_AUTO_EXAM_PLANNED, date)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onPlan, modifier = Modifier.fillMaxWidth().testTag("uis-auto-exam-${term.id}")) {
                Text(t(if (plan == null) UiKey.UIS_AUTO_EXAM_SCHEDULE else UiKey.UIS_AUTO_EXAM_CANCEL))
            }
        }
    }
}

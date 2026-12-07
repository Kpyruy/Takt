package com.kpyruy.takt.app

import android.security.keystore.UserNotAuthenticatedException
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.TeachingAuthenticationRequired
import com.kpyruy.takt.core.data.TeachingSessionUnavailable
import com.kpyruy.takt.core.data.UisExamRegistrationOutcome.*
import com.kpyruy.takt.core.data.UisExamRefusal
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.DeviceAuthenticationResult
import com.kpyruy.takt.core.model.ExamLayout
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.ui.components.ScreenHeader
import com.kpyruy.takt.core.ui.components.SectionCard
import com.kpyruy.takt.core.ui.components.ExamDateCard
import com.kpyruy.takt.core.ui.components.ExamDateHeading
import com.kpyruy.takt.core.ui.components.ExamRegistrationStatus
import com.kpyruy.takt.core.ui.components.TaktIconButton
import com.kpyruy.takt.core.ui.components.TaktPrimaryButton
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.motion.rememberTaktHaptics
import com.kpyruy.takt.feature.settings.DeviceAuthenticationRequest
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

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
    var terms by remember(course.id, account) { mutableStateOf(emptyList<UisExamTerm>()) }
    var fresh by remember(course.id, account) { mutableStateOf(false) }
    var error by remember(course.id) { mutableStateOf<String?>(null) }
    var requiresSignIn by remember(course.id, account) { mutableStateOf(false) }
    var busy by remember(course.id) { mutableStateOf(false) }
    var applying by remember(course.id) { mutableStateOf(false) }
    var confirm by remember(course.id) { mutableStateOf<UisExamTerm?>(null) }

    suspend fun <T> withDeviceAuthentication(action: suspend () -> T): T = try {
        action()
    } catch (locked: UserNotAuthenticatedException) {
        val authenticate = authenticateDevice ?: throw locked
        val result = suspendCancellableCoroutine<DeviceAuthenticationResult> { continuation ->
            authenticate(t(UiKey.UIS_EXAM_TERMS)) { if (continuation.isActive) continuation.resume(it) }
        }
        if (result != DeviceAuthenticationResult.SUCCESS) throw locked
        action()
    }

    suspend fun load(refreshDurations: Boolean = false) {
        if (busy) return
        busy = true
        fresh = false
        error = null
        requiresSignIn = false
        try {
            terms = account.cachedExamTerms(course, courses)
            val result = withDeviceAuthentication { account.loadExamTerms(course, refreshDurations) }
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
                val result = withDeviceAuthentication { account.setExamRegistration(course, term, !term.registered) }
                terms = result.terms
                requiresSignIn = result.requiresSignIn
                fresh = !requiresSignIn
                when (result.outcome) {
                    CONFIRMED -> haptics.confirm()
                    TERM_CHANGED -> error = UiKey.UIS_EXAM_TERM_CHANGED
                    ACTION_UNAVAILABLE -> error = result.refusal?.label ?: UiKey.UIS_EXAM_ACTION_UNAVAILABLE
                    NOT_CONFIRMED -> error = result.refusal?.label ?: UiKey.UIS_EXAM_NOT_CONFIRMED
                }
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
        val ordered = remember(terms) { terms.sortedBy { it.start } }
        val enabled = fresh && !busy
        val termContent: @Composable (UisExamTerm) -> Unit = { term ->
            ExamTermCard(term, layout, enabled, onAction = {
                if (term.registered) confirm = term else changeRegistration(term)
            })
        }
        LazyColumn(Modifier.weight(1f).testTag("uis-exam-terms"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (fresh && terms.isEmpty()) item { Text(t(UiKey.UIS_EXAM_NO_TERMS)) }
            if (layout == ExamLayout.AGENDA) {
                ordered.groupBy { it.start.toLocalDate() }.forEach { (date, group) ->
                    item(key = "date-$date") { ExamDateHeading(date) }
                    items(group, key = { it.id }) { termContent(it) }
                }
            } else {
                items(ordered, key = { it.id }) { termContent(it) }
            }
        }
    }
    confirm?.let { term ->
        val label = t(UiKey.UIS_EXAM_UNREGISTER)
        AlertDialog(
            onDismissRequest = { confirm = null },
            modifier = Modifier.testTag("uis-exam-cancel-confirmation"),
            title = { Text(t(UiKey.UIS_EXAM_CONFIRM_UNREGISTER)) },
            text = { Text("${course.title}\n${examDate(term.start)}") },
            confirmButton = { TextButton(onClick = { confirm = null; changeRegistration(term) },
                modifier = Modifier.testTag("uis-exam-confirm-cancel")) { Text(label, color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(t(UiKey.UIS_EXAM_KEEP_REGISTRATION)) } },
        )
    }
}

@Composable
private fun ExamTermCard(term: UisExamTerm, layout: ExamLayout, enabled: Boolean, onAction: () -> Unit) {
    val form = when (term.form?.lowercase()) {
        "written" -> t(UiKey.UIS_EXAM_WRITTEN)
        "oral" -> t(UiKey.UIS_EXAM_ORAL)
        "practical" -> t(UiKey.UIS_EXAM_PRACTICAL)
        "e-test" -> t(UiKey.UIS_EXAM_E_TEST)
        else -> term.form
    }
    val label = when {
        term.kind.startsWith("exam precondition", ignoreCase = true) -> t(UiKey.UIS_EXAM_PRECONDITION)
        term.kind.substringBefore('(').trim().equals("examination", ignoreCase = true) -> form ?: t(UiKey.TEXT_EXAM)
        else -> form ?: term.kind
    }
    ExamDateCard(term.start, term.end, term.displayRoom, label, layout,
        Modifier.testTag("uis-exam-term-${term.id}"), registered = term.registered) {
        when {
            term.registered -> {
                if (term.canCancel) TextButton(onClick = onAction, enabled = enabled,
                    modifier = Modifier.testTag("uis-exam-cancel-${term.id}")) {
                    Text(t(UiKey.UIS_EXAM_UNREGISTER))
                }
            }
            term.canRegister -> TaktPrimaryButton(onAction, Modifier.fillMaxWidth()
                .testTag("uis-exam-register-${term.id}"), enabled = enabled) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null)
                Spacer(Modifier.width(8.dp))
                Text(t(UiKey.UIS_EXAM_REGISTER))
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
    }
}

private val UisExamRefusal.label: String get() = when (this) {
    UisExamRefusal.FULL -> UiKey.UIS_EXAM_REFUSAL_FULL
    UisExamRefusal.WINDOW_CLOSED -> UiKey.UIS_EXAM_REFUSAL_WINDOW
    UisExamRefusal.NOT_ELIGIBLE -> UiKey.UIS_EXAM_REFUSAL_ELIGIBILITY
    UisExamRefusal.REFUSED -> UiKey.UIS_EXAM_REFUSED
}

private fun examDate(value: LocalDateTime): String =
    value.format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", TaktI18n.locale))

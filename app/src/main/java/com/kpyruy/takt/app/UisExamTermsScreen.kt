package com.kpyruy.takt.app

import android.security.keystore.UserNotAuthenticatedException
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kpyruy.takt.core.data.TeachingAuthenticationRequired
import com.kpyruy.takt.core.data.TeachingSessionUnavailable
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.UniversityAccountRepository
import com.kpyruy.takt.core.data.findCourse
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.DeviceAuthenticationResult
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.ui.components.ScreenHeader
import com.kpyruy.takt.core.ui.components.SectionCard
import com.kpyruy.takt.core.ui.components.StatusPill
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
    authenticateDevice: DeviceAuthenticationRequest?,
    onBack: () -> Unit,
    onOpenUisSettings: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberTaktHaptics()
    val cached by account.examRegistrations.collectAsStateWithLifecycle()
    var terms by remember(course.id) { mutableStateOf<List<UisExamTerm>?>(null) }
    var error by remember(course.id) { mutableStateOf<String?>(null) }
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

    suspend fun load() {
        if (busy) return
        busy = true
        error = null
        try {
            terms = withDeviceAuthentication { account.loadExamTerms(course) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: TeachingAuthenticationRequired) {
            terms = null
            error = UiKey.TEXT_SIGN_IN_TO_UIS_OR_ENTER_THE_VERIFICATION_CODE_IN_SETTINGS
        } catch (_: TeachingSessionUnavailable) {
            terms = null
            error = UiKey.TEXT_SIGN_IN_TO_UIS_OR_ENTER_THE_VERIFICATION_CODE_IN_SETTINGS
        } catch (_: Exception) {
            terms = null
            error = UiKey.UIS_EXAM_LOAD_FAILED
        } finally {
            busy = false
        }
    }

    fun changeRegistration(term: UisExamTerm) {
        if (busy) return
        busy = true
        applying = true
        error = null
        scope.launch {
            try {
                val result = withDeviceAuthentication { account.setExamRegistration(course, term, !term.registered) }
                terms = result.terms
                if (result.confirmed) haptics.confirm() else error = UiKey.UIS_EXAM_NOT_CONFIRMED
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                terms = null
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
                onClick = { scope.launch { load() } }, enabled = !busy) })
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { key ->
            SectionCard {
                Text(t(key), color = MaterialTheme.colorScheme.error)
                if (key == UiKey.TEXT_SIGN_IN_TO_UIS_OR_ENTER_THE_VERIFICATION_CODE_IN_SETTINGS) {
                    TextButton(onClick = onOpenUisSettings) { Text(t(UiKey.TEXT_SIGN_IN_TO_UIS)) }
                } else {
                    TextButton(onClick = { scope.launch { load() } }) { Text(t(UiKey.UIS_EXAM_REFRESH)) }
                }
            }
        }
        val visible = terms ?: cached.filter { it.findCourse(courses)?.id == course.id }
        LazyColumn(Modifier.weight(1f).testTag("uis-exam-terms"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (terms?.isEmpty() == true) item { Text(t(UiKey.UIS_EXAM_NO_TERMS)) }
            items(visible.sortedByDescending { it.registered }, key = { it.id }) { term ->
                ExamTermCard(term, enabled = terms != null && !busy, onAction = { confirm = term })
            }
        }
    }
    confirm?.let { term ->
        val label = t(if (term.registered) UiKey.UIS_EXAM_UNREGISTER else UiKey.UIS_EXAM_REGISTER)
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(label) },
            text = { Text("${course.title}\n${examDate(term.start)}") },
            confirmButton = { TextButton(onClick = { confirm = null; changeRegistration(term) }) { Text(label) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(t(UiKey.ACTION_CANCEL)) } },
        )
    }
}

@Composable
private fun ExamTermCard(term: UisExamTerm, enabled: Boolean, onAction: () -> Unit) {
    SectionCard(Modifier.testTag("uis-exam-term-${term.id}")) {
        Text(examDate(term.start) + term.end?.let { " – ${it.toLocalTime()}" }.orEmpty(),
            style = MaterialTheme.typography.titleMedium)
        val kind = when {
            term.kind.equals("examination", ignoreCase = true) -> t(UiKey.TEXT_EXAM)
            term.kind.startsWith("exam precondition", ignoreCase = true) -> t(UiKey.UIS_EXAM_PRECONDITION)
            else -> term.kind
        }
        Text(listOfNotNull(kind, term.form, term.room, term.places).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when {
            term.registered -> {
                StatusPill(t(UiKey.UIS_EXAM_REGISTERED))
                if (term.canCancel) TextButton(onClick = onAction, enabled = enabled) {
                    Text(t(UiKey.UIS_EXAM_UNREGISTER))
                }
            }
            term.canRegister -> TaktPrimaryButton(onAction, enabled = enabled) { Text(t(UiKey.UIS_EXAM_REGISTER)) }
            else -> {
                val now = LocalDateTime.now(ZoneId.of("Europe/Bratislava"))
                val opens = term.registrationOpens?.takeIf { it.isAfter(now) }
                if (term.conflictsWithRegistration) Text(t(UiKey.UIS_EXAM_CONFLICT), style = MaterialTheme.typography.bodySmall)
                if (opens != null) Text(t(uiMessage(UiKey.UIS_EXAM_OPENS, examDate(opens))), style = MaterialTheme.typography.bodySmall)
                if (opens == null && !term.conflictsWithRegistration) Text(t(UiKey.UIS_EXAM_UNAVAILABLE), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun examDate(value: LocalDateTime): String =
    value.format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", TaktI18n.locale))

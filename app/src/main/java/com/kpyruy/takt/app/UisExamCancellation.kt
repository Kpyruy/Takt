package com.kpyruy.takt.app

import android.security.keystore.UserNotAuthenticatedException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kpyruy.takt.core.data.UisExamRefusal
import com.kpyruy.takt.core.data.UisExamRegistrationOutcome
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.data.UisExamUpdate
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.DeviceAuthenticationResult
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.glassSurface
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.feature.settings.DeviceAuthenticationRequest
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

@Composable
internal fun UisExamCancellationDialog(course: Course, term: UisExamTerm, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val locale = TaktI18n.locale
    val date = term.start.format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", locale))
    val end = term.end?.let {
        val pattern = if (term.start.toLocalDate() == it.toLocalDate()) "HH:mm" else "d MMM · HH:mm"
        it.format(DateTimeFormatter.ofPattern(pattern, locale))
    }
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().testTag("uis-exam-cancel-confirmation")
            .glassSurface(RoundedCornerShape(25.dp), extendBackdrop = true)
            .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t(UiKey.UIS_EXAM_CONFIRM_UNREGISTER), style = MaterialTheme.typography.headlineSmall)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(course.title, style = MaterialTheme.typography.titleMedium)
                Text(listOfNotNull(date + (end?.let { "–$it" } ?: ""), term.displayRoom).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .glassSurface(RoundedCornerShape(50))) {
                Text(t(UiKey.UIS_EXAM_KEEP_REGISTRATION))
            }
            TextButton(onClick = onConfirm, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .glassSurface(RoundedCornerShape(50), colors.errorContainer).testTag("uis-exam-confirm-cancel")) {
                Text(t(UiKey.UIS_EXAM_UNREGISTER), color = colors.onErrorContainer)
            }
        }
    }
}

internal suspend fun <T> withExamDeviceAuthentication(
    authenticateDevice: DeviceAuthenticationRequest?,
    action: suspend () -> T,
): T = try {
    action()
} catch (locked: UserNotAuthenticatedException) {
    val authenticate = authenticateDevice ?: throw locked
    val result = suspendCancellableCoroutine<DeviceAuthenticationResult> { continuation ->
        authenticate(t(UiKey.UIS_EXAM_TERMS)) { if (continuation.isActive) continuation.resume(it) }
    }
    if (result != DeviceAuthenticationResult.SUCCESS) throw locked
    action()
}

internal fun UisExamUpdate.errorLabel(): String? = when (outcome) {
    UisExamRegistrationOutcome.CONFIRMED -> null
    UisExamRegistrationOutcome.TERM_CHANGED -> UiKey.UIS_EXAM_TERM_CHANGED
    UisExamRegistrationOutcome.ACTION_UNAVAILABLE -> refusal?.label ?: UiKey.UIS_EXAM_ACTION_UNAVAILABLE
    UisExamRegistrationOutcome.NOT_CONFIRMED -> refusal?.label ?: UiKey.UIS_EXAM_NOT_CONFIRMED
}

private val UisExamRefusal.label: String get() = when (this) {
    UisExamRefusal.FULL -> UiKey.UIS_EXAM_REFUSAL_FULL
    UisExamRefusal.WINDOW_CLOSED -> UiKey.UIS_EXAM_REFUSAL_WINDOW
    UisExamRefusal.NOT_ELIGIBLE -> UiKey.UIS_EXAM_REFUSAL_ELIGIBILITY
    UisExamRefusal.REFUSED -> UiKey.UIS_EXAM_REFUSED
}

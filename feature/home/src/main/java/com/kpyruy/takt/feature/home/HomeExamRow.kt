package com.kpyruy.takt.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.UisExamTerm
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.EntityIconTile
import com.kpyruy.takt.core.ui.components.ExamAttemptResult
import com.kpyruy.takt.core.ui.components.TaktSurface
import com.kpyruy.takt.core.ui.components.TaktChoiceMenu
import com.kpyruy.takt.core.ui.components.TaktChoiceMenuItem
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.theme.taktSubjectColor
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeExamRow(term: UisExamTerm, course: Course, onOpenTerms: () -> Unit, onCancel: (() -> Unit)?,
    awaitingResult: Boolean = false) {
    var menuOpen by remember { mutableStateOf(false) }
    val openTerms = t(UiKey.UIS_EXAM_OPEN_TERMS)
    val locale = TaktI18n.locale
    val date = remember(locale) { DateTimeFormatter.ofPattern("d MMM · HH:mm", locale) }
    Box {
        TaktSurface(Modifier.fillMaxWidth().testTag("home-exam-${term.id}").combinedClickable(
            onClickLabel = openTerms,
            onClick = onOpenTerms,
            onLongClick = { menuOpen = true },
        )) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                EntityIconTile(taktSubjectColor(course.id), Modifier.size(46.dp)) { foreground ->
                    Icon(Icons.Outlined.School, null, Modifier.size(25.dp), tint = foreground)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    HomeWorkTitle(course.title, course.code, startInset = 0.dp)
                    if (awaitingResult) ExamAttemptResult(null)
                    else Text(t(UiKey.UIS_EXAM_REGISTERED_DATE), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(term.start.format(date), style = MaterialTheme.typography.labelMedium)
                    term.displayRoom?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        TaktChoiceMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
            TaktChoiceMenuItem(text = { Text(openTerms) }, onClick = { menuOpen = false; onOpenTerms() })
            if (onCancel != null) {
                TaktChoiceMenuItem(text = { Text(t(UiKey.UIS_EXAM_UNREGISTER)) },
                    onClick = { menuOpen = false; onCancel() })
            }
        }
    }
}

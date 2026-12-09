package com.kpyruy.takt.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.AcademicDayOffKind
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.motion.TaktMotion

val AcademicDayOffKind.label: String
    get() = when (this) {
        AcademicDayOffKind.RECTOR -> UiKey.ACADEMIC_DAY_OFF_RECTOR
        AcademicDayOffKind.DEAN -> UiKey.ACADEMIC_DAY_OFF_DEAN
        AcademicDayOffKind.PUBLIC_HOLIDAY -> UiKey.ACADEMIC_DAY_OFF_HOLIDAY
        AcademicDayOffKind.CHRISTMAS_BREAK -> UiKey.ACADEMIC_DAY_OFF_CHRISTMAS
        AcademicDayOffKind.TEACHING_FREE -> UiKey.ACADEMIC_DAY_OFF
    }

@Composable
fun AcademicDayOffCard(kind: AcademicDayOffKind, today: Boolean = false,
    expanded: Boolean = false, onToggle: (() -> Unit)? = null) {
    val iconProgress = remember { Animatable(if (today) 0f else 1f) }
    if (today) LaunchedEffect(Unit) { iconProgress.animateTo(1f, TaktMotion.standard()) }
    val interaction = if (onToggle == null) Modifier else Modifier.clickable(
        role = Role.Button,
        onClickLabel = t(if (expanded) UiKey.ACADEMIC_DAY_OFF_HIDE_CLASSES else UiKey.ACADEMIC_DAY_OFF_SHOW_CLASSES),
        onClick = onToggle,
    )
    TaktSurface(Modifier.fillMaxWidth().testTag("academic-day-off").then(interaction),
        color = MaterialTheme.colorScheme.tertiaryContainer) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            EntityIconTile(MaterialTheme.colorScheme.tertiary, Modifier.size(44.dp)) { foreground ->
                Icon(Icons.Outlined.Coffee, null, tint = foreground, modifier = Modifier.size(24.dp).graphicsLayer {
                    if (today) {
                        alpha = .6f + .4f * iconProgress.value
                        scaleX = .92f + .08f * iconProgress.value
                        scaleY = scaleX
                    }
                })
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(t(if (today) UiKey.ACADEMIC_DAY_OFF_TODAY else kind.label), style = MaterialTheme.typography.titleMedium)
                Text(t(if (today) kind.label else UiKey.ACADEMIC_DAY_OFF_NO_REGULAR_CLASSES), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onToggle != null) {
                val rotation = animateFloatAsState(if (expanded) 180f else 0f, TaktMotion.fast(), label = "day-off-chevron")
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(24.dp).graphicsLayer {
                    rotationZ = rotation.value
                }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

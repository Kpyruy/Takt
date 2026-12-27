package com.kpyruy.takt.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.GradeLetter
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.GlassSurface
import com.kpyruy.takt.core.ui.components.SemesterArt
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.i18n.tf

@Composable
internal fun SemesterReleaseVisual() {
    val accent = MaterialTheme.colorScheme.primary
    GlassSurface(Modifier.fillMaxSize(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SemesterArt(false, Modifier.fillMaxWidth().weight(1f), accent)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.AutoAwesome, null, tint = accent)
                Text(t(UiKey.REPORT_TITLE), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                listOf(.55f, .8f, .68f, .95f, .72f, 1f, .84f).forEach {
                    Box(Modifier.width(6.dp).height(32.dp * it).background(accent, CircleShape))
                }
            }
        }
    }
}

@Composable
internal fun CardReleaseVisual() {
    val accent = lerp(MaterialTheme.colorScheme.primary, Color.White, .42f)
    val frame = CutCornerShape(14.dp)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxHeight().fillMaxWidth(.77f).clip(frame).background(Color(0xFF0F1829))
            .border(2.dp, Brush.linearGradient(listOf(accent, Color.White, accent)), frame).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tf(UiKey.FORMAT_SEMESTER_VALUE, 3), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    color = Color.White)
                Text("✦ ✦ ✦", color = accent)
            }
            SemesterArt(true, Modifier.fillMaxWidth().weight(1f), accent)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t(UiKey.REPORT_SAVE_CARD), Modifier.weight(1f), color = accent, style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Outlined.Download, null, tint = accent)
            }
        }
    }
}

@Composable
internal fun SessionReleaseVisual() {
    val colors = MaterialTheme.colorScheme
    GlassSurface(Modifier.fillMaxSize(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.School, null, tint = colors.primary)
                HorizontalDivider(Modifier.width(32.dp), color = colors.primary.copy(.45f))
                Icon(Icons.Outlined.Lock, null, Modifier.size(60.dp).background(colors.primary, CircleShape).padding(14.dp),
                    tint = colors.onPrimary)
                HorizontalDivider(Modifier.width(32.dp), color = colors.primary.copy(.45f))
                Icon(Icons.Outlined.Notifications, null, tint = colors.primary)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(t(UiKey.UIS_BACKGROUND_TITLE), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(checked = true, onCheckedChange = null)
            }
        }
    }
}

@Composable
internal fun ImportReleaseVisual() {
    val colors = MaterialTheme.colorScheme
    GlassSurface(Modifier.fillMaxSize(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator({ .8f }, Modifier.fillMaxSize(), strokeWidth = 5.dp, gapSize = 0.dp)
                    Text("24", color = colors.primary, style = MaterialTheme.typography.titleLarge)
                }
                Column {
                    Text(t(UiKey.UIS_PLAN_PASSED), style = MaterialTheme.typography.titleMedium)
                    Text(t(UiKey.BACKUP_STUDY_EARNED_CREDITS) + " · 120", style = MaterialTheme.typography.bodyMedium)
                }
            }
            val counts = listOf(6, 8, 5, 3, 2, 1)
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.Bottom) {
                GradeLetter.entries.forEachIndexed { index, grade ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.width(18.dp).weight(1f, fill = false).fillMaxHeight(counts[index] / 8f)
                            .background(if (grade == GradeLetter.FX) colors.error else colors.primary, CircleShape))
                        Text(grade.name, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

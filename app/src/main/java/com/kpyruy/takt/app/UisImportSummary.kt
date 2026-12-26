package com.kpyruy.takt.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import com.kpyruy.takt.core.data.UisImportProgress
import com.kpyruy.takt.core.model.GradeLetter
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.glassSurface
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.i18n.t

@Composable
internal fun UisImportSummary(progress: UisImportProgress) {
    val summary = progress.summary
    val earned = progress.earnedCredits
    val required = progress.requiredCredits?.takeIf { it > 0 }
    if (summary == null && earned == null) return
    val colors = MaterialTheme.colorScheme
    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().testTag("uis-import-summary")
        .glassSurface(RoundedCornerShape(26.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (summary != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(progress = { summary.passed.toFloat() / summary.total.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxSize(), strokeWidth = 7.dp,
                        trackColor = colors.primary.copy(.13f), gapSize = 0.dp)
                    Text(summary.passed.toString(), style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold, color = colors.primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(t(UiKey.UIS_PLAN_PASSED), style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp))
                    SummaryLine(UiKey.TEXT_STUDY_PLAN, summary.total.toString())
                    SummaryLine(UiKey.TEXT_ACTIVE, summary.enrolled.toString())
                }
            }
        }
        if (earned != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryLine(UiKey.BACKUP_STUDY_EARNED_CREDITS, if (required == null) "$earned" else "$earned / $required", compact = true)
                if (required != null) LinearProgressIndicator(progress = { (earned.toFloat() / required).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(7.dp), gapSize = 0.dp, drawStopIndicator = {},
                    trackColor = colors.primary.copy(.12f))
            }
        }
        if (summary != null) {
            HorizontalDivider(color = colors.outlineVariant.copy(.55f))
            val average = summary.average
            if (average == null) {
                Text(t(UiKey.UIS_PLAN_NO_GRADES), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(t(UiKey.UIS_PLAN_GRADES), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Column(horizontalAlignment = Alignment.End) {
                        Text(String.format(TaktI18n.locale, "%.2f", average), color = colors.primary,
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(t(UiKey.UIS_PLAN_AVERAGE), style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant)
                    }
                }
                val highest = summary.grades.values.max()
                val scale = NumberFormat.getNumberInstance(TaktI18n.locale)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GradeLetter.entries.forEach { grade ->
                        val count = summary.grades[grade] ?: 0
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {},
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(count.toString(), style = MaterialTheme.typography.labelMedium)
                            Box(Modifier.width(20.dp).height(if (count == 0) 2.dp else 68.dp * count / highest)
                                .background(when {
                                    count == 0 -> colors.outlineVariant
                                    grade == GradeLetter.FX -> colors.error
                                    else -> colors.primary
                                }, CircleShape))
                            Text(grade.name, style = MaterialTheme.typography.labelLarge)
                            Text(scale.format(grade.numericValue), style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant)
                        }
                    }
                }
                Text(t(UiKey.UIS_PLAN_SCALE), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SummaryLine(label: String, value: String, compact: Boolean = false) {
    val type = MaterialTheme.typography
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(t(label), Modifier.weight(1f), style = if (compact) type.bodyMedium else type.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = if (compact) type.titleSmall else type.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}

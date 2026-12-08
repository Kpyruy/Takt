package com.kpyruy.takt.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.ExamLayout
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.model.uiMessage
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.theme.readableAccentColor
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val ExamTileShape = RoundedCornerShape(8.dp)

@Composable
fun TeachingWeekBadge(number: Int, layout: ExamLayout, modifier: Modifier = Modifier) {
    val tiles = layout == ExamLayout.DATE_TILES
    GlassSurface(modifier, shape = if (tiles) ExamTileShape else MaterialTheme.shapes.medium) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = if (tiles) 4.dp else 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tiles) {
                GlassSurface(shape = ExamTileShape, tint = MaterialTheme.colorScheme.primaryContainer) {
                    Box(Modifier.sizeIn(minWidth = 24.dp, minHeight = 24.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                        Text(number.toString(), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                    }
                }
                Text(t(UiKey.TEXT_TEACHING_WEEK), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            } else {
                Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                VerticalDivider(Modifier.height(16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Text(t(uiMessage(UiKey.FORMAT_HOME_WEEK_NUMBER, number)),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun ExamDateHeading(date: LocalDate, modifier: Modifier = Modifier) {
    val rail = MaterialTheme.colorScheme.outlineVariant
    Row(modifier.fillMaxWidth().drawBehind {
        val x = 4.dp.toPx()
        drawLine(rail, Offset(x, size.height / 2), Offset(x, size.height + 10.dp.toPx()), 1.dp.toPx())
    }.semantics { heading() }, horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Text(date.format(DateTimeFormatter.ofPattern("d MMM yyyy", TaktI18n.locale)),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
fun ExamDateCard(
    start: LocalDateTime,
    end: LocalDateTime?,
    room: String?,
    form: String?,
    layout: ExamLayout,
    modifier: Modifier = Modifier,
    registered: Boolean = false,
    registrationAction: (@Composable () -> Unit)? = null,
    places: String? = null,
    footer: @Composable () -> Unit = {},
) {
    val tiles = layout == ExamLayout.DATE_TILES
    val railColor = MaterialTheme.colorScheme.outlineVariant
    val cardModifier = if (tiles) modifier else modifier.drawBehind {
        drawLine(railColor, Offset(4.dp.toPx(), -10.dp.toPx()), Offset(4.dp.toPx(), size.height), 1.dp.toPx())
    }.padding(start = 18.dp)
    SectionCard(cardModifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tiles) {
                GlassSurface(shape = ExamTileShape, tint = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.sizeIn(minWidth = 68.dp, minHeight = 82.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        val tint = MaterialTheme.colorScheme.onPrimaryContainer
                        Text(start.year.toString(), style = MaterialTheme.typography.labelSmall, color = tint)
                        Text(start.dayOfMonth.toString(), style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold, color = tint)
                        Text(start.format(DateTimeFormatter.ofPattern("MMM", TaktI18n.locale)).uppercase(TaktI18n.locale),
                            style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = tint)
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val time = DateTimeFormatter.ofPattern("HH:mm", TaktI18n.locale)
                val endText = end?.let {
                    if (start.toLocalDate() == it.toLocalDate()) it.format(time)
                    else it.format(DateTimeFormatter.ofPattern("d MMM HH:mm", TaktI18n.locale))
                }
                val unknown = t(UiKey.UIS_EXAM_END_UNKNOWN)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Schedule, null, Modifier.size(21.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("${start.format(time)}–${endText ?: "…"}",
                            modifier = if (endText == null) Modifier.semantics { stateDescription = unknown } else Modifier,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    places?.let {
                        ExamIconLabel(Icons.Outlined.Groups, it, iconDescription = t(UiKey.UIS_EXAM_REGISTERED_PLACES))
                    }
                }
                if (tiles) {
                    room?.let { ExamIconLabel(Icons.Outlined.LocationOn, it) }
                    form?.let { ExamIconLabel(Icons.Outlined.Edit, it) }
                    if (registered && registrationAction == null) ExamRegistrationStatus(registered = true, compact = true)
                } else {
                    val metadata: @Composable () -> Unit = {
                        FlowRow(Modifier.testTag("exam-agenda-metadata"),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            room?.let { ExamIconLabel(Icons.Outlined.LocationOn, it) }
                            form?.let { ExamIconLabel(Icons.Outlined.Edit, it) }
                        }
                    }
                    if (registered) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom) {
                            Column(Modifier.weight(1f, fill = false).width(IntrinsicSize.Max),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                metadata()
                                Box(Modifier.fillMaxWidth().heightIn(min = if (registrationAction == null) 0.dp else 48.dp),
                                    contentAlignment = Alignment.CenterStart) {
                                    ExamRegistrationStatus(registered = true, compact = true, modifier = Modifier.fillMaxWidth())
                                }
                            }
                            registrationAction?.invoke()
                        }
                    } else {
                        metadata()
                    }
                }
            }
        }
        if (tiles && registered && registrationAction != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.weight(1f, fill = false)) { ExamRegistrationStatus(registered = true, compact = true) }
                registrationAction()
            }
        }
        footer()
    }
}

@Composable
fun ExamRegistrationStatus(registered: Boolean, detail: String? = null, compact: Boolean = false,
    modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val green = Color(0xFF38A985)
    val background = if (registered) lerp(colors.surfaceVariant, green, .22f) else colors.surfaceVariant
    val shape = MaterialTheme.shapes.small
    val textColor = if (registered) readableAccentColor(green, background) else colors.onSurfaceVariant
    val style = if (compact) Modifier.border(1.dp, textColor, shape) else Modifier.fillMaxWidth()
    GlassSurface(modifier.then(style).testTag("exam-registration-status"), shape = shape, tint = background) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            val label = t(if (registered) UiKey.UIS_EXAM_REGISTERED else UiKey.UIS_EXAM_REGISTER)
            ExamIconLabel(
                if (registered) Icons.Outlined.Check else Icons.Outlined.Lock,
                if (detail == null) label else "$label $detail",
                textColor,
            )
        }
    }
}

@Composable
private fun ExamIconLabel(
    icon: ImageVector, text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    iconDescription: String? = null,
) {
    Row(Modifier.semantics(mergeDescendants = iconDescription != null) {},
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, iconDescription, Modifier.size(16.dp), tint = color)
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

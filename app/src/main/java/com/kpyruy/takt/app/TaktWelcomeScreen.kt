package com.kpyruy.takt.app

import androidx.compose.animation.core.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kpyruy.takt.R
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.*
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.motion.TaktMotion

@Composable
internal fun TaktWelcomeScreen(onConnect: () -> Unit, onLocal: () -> Unit) {
    TaktGlassBackground {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TaktOrbit()
                Text(t(UiKey.TEXT_TAKT), style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Bold, letterSpacing = (-2).sp)
                Text(t(UiKey.TEXT_STUDY_AT_YOUR_OWN_PACE), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            Column(Modifier.widthIn(max = 480.dp).padding(vertical = 24.dp)
                .glassSurface(RoundedCornerShape(28.dp)).padding(horizontal = 18.dp, vertical = 8.dp)) {
                WelcomeFeature(Icons.Outlined.CalendarMonth, UiKey.TEXT_YOUR_DAILY_TIMETABLE,
                    UiKey.TEXT_CLASSES_ROOMS_AND_CHANGES_IN_ONE_PLACE)
                WelcomeFeature(Icons.Outlined.Checklist, UiKey.TEXT_TASKS_AND_EXAM_ELIGIBILITY,
                    UiKey.TEXT_TRACK_TASKS_DEADLINES_AND_EXAM_ELIGIBILITY)
                WelcomeFeature(Icons.Outlined.BarChart, UiKey.TEXT_GRADES_AND_PROGRESS,
                    UiKey.TEXT_YOUR_GRADES_AND_ACADEMIC_PROGRESS)
            }
            Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TaktPrimaryButton(onClick = onConnect, modifier = Modifier.fillMaxWidth().testTag("welcome-uis")) {
                    Icon(Icons.Outlined.School, null)
                    Text(t(UiKey.TEXT_CONNECT_UIS_STU), Modifier.weight(1f).padding(horizontal = 8.dp),
                        style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null)
                }
                TextButton(onClick = onLocal, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .glassSurface(CircleShape).testTag("welcome-local")) {
                    Text(t(UiKey.TEXT_START_LOCALLY), style = MaterialTheme.typography.titleMedium)
                }
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Shield, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(t(UiKey.TEXT_YOUR_STUDY_DATA_STAYS_ON_THIS_DEVICE), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun TaktOrbit(symbol: ImageVector? = null) {
    val colors = MaterialTheme.colorScheme
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, TaktMotion.emphasized()) }
    val motion = rememberInfiniteTransition(label = "Takt orbit")
    val phase = motion.animateFloat(0f, (2 * PI).toFloat(),
        infiniteRepeatable(tween(42_000, easing = LinearEasing)), label = "Orbit phase")
    val diameter = if (symbol == null) 96.dp else 64.dp
    Box(Modifier.size(diameter * 3, diameter * 1.6f).testTag("takt-orbit"), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize().graphicsLayer { rotationZ = (entrance.value - 1f) * 16f }) {
            fun point(ellipse: Size, angle: Float) = center + Offset(
                ellipse.width * .5f * cos(angle), ellipse.height * .5f * sin(angle))
            val radius = size.minDimension / 2
            drawCircle(Brush.radialGradient(listOf(colors.primary.copy(.23f), colors.primary.copy(0f)),
                radius = radius), radius)
            rotate(-17f) {
                val orbit = Size(size.width * .94f, radius * 1.23f)
                drawOval(colors.primary.copy(.32f), center - Offset(orbit.width, orbit.height) / 2f, orbit, style = Stroke(1.dp.toPx()))
                drawCircle(colors.primary, radius * .075f, point(orbit, phase.value * 3))
                drawCircle(colors.primary, radius * .045f, point(orbit, phase.value * 3 + PI.toFloat()))
            }
            rotate(15f) {
                val orbit = Size(size.width * .75f, radius * 1.52f)
                drawOval(colors.primary.copy(.2f), center - Offset(orbit.width, orbit.height) / 2f, orbit, style = Stroke(1.dp.toPx()))
                drawCircle(colors.primary.copy(.65f), radius * .064f, point(orbit, 3.785f - phase.value * 2))
            }
        }
        Box(Modifier.size(diameter).shadow(12.dp, CircleShape, spotColor = colors.primary)
            .background(Brush.linearGradient(listOf(colors.primary, colors.primary.copy(.76f))), CircleShape)
            .border(1.dp, colors.onPrimary.copy(.45f), CircleShape), contentAlignment = Alignment.Center) {
            if (symbol == null) Icon(painterResource(R.drawable.ic_launcher_foreground), null,
                Modifier.requiredSize(diameter * 1.62f), tint = colors.onPrimary)
            else Icon(symbol, null, Modifier.size(diameter * .53f), tint = colors.onPrimary)
        }
    }
}

@Composable
private fun WelcomeFeature(icon: ImageVector, title: String, detail: String) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, Modifier.size(44.dp).background(colors.primary.copy(.12f), RoundedCornerShape(15.dp))
            .padding(10.dp), tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(t(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(t(detail), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

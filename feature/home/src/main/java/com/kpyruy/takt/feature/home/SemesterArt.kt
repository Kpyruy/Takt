package com.kpyruy.takt.feature.home

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import kotlin.math.*

@Composable
internal fun SemesterArt(orbit: Boolean, modifier: Modifier, accent: Color = Color(0xFFFFDB93), night: Boolean = false) {
    val clock = rememberInfiniteTransition(label = "semester-sky")
    val phase = clock.animateFloat(0f, 2f * PI.toFloat(), infiniteRepeatable(tween(16000, easing = LinearEasing)),
        label = "sky-drift")
    Canvas(modifier.clip(RoundedCornerShape(16.dp))) {
        val scale = max(size.width / 360f, size.height / 205f)
        translate((size.width - 360 * scale) / 2, (size.height - 205 * scale) / 2) {
            scale(scale, scale, Offset.Zero) {
                val angle = phase.value
                val sky = if (night) listOf(Color(0xFF0F1130), Color(0xFF283474), Color(0xFF579CBA), Color(0xFF151937))
                    else if (orbit) listOf(Color(0xFF080F20), Color(0xFF18253A), Color(0xFF080D1C))
                    else listOf(Color(0xFF312D62), Color(0xFF9B8BD3), Color(0xFFFFC5AC), Color(0xFF292853))
                drawRect(Brush.verticalGradient(sky, 0f, 205f), size = Size(360f, 205f))
                repeat(54) { i ->
                    val pulse = .54f + .38f * sin(angle * 2 + i)
                    drawCircle(Color.White.copy(alpha = pulse), if (i % 7 == 0) 1f else .52f,
                        Offset((i * 137 % 353) + 3f + 2f * cos(angle), (i * 79 % if (orbit) 177 else 93) + 5f))
                }
                when {
                    night -> moonlight(angle)
                    orbit -> planet(angle, accent)
                    else -> horizon(angle, accent)
                }
            }
        }
    }
}

private fun DrawScope.planet(angle: Float, gold: Color) {
    val center = Offset(180f, 94f + 4f * sin(angle))
    drawCircle(Brush.radialGradient(listOf(gold.copy(.42f), Color.Transparent), center, 112f), 112f, center)
    for (r in listOf(76f, 86f, 108f)) {
        drawCircle(gold.copy(.26f), r, center, style = Stroke(.65f))
        val theta = angle + r
        drawCircle(gold, 1.8f, center + Offset(r * cos(theta), r * sin(theta)))
    }
    rotate(-21f + 2f * sin(angle), center) {
        fun rings(start: Float) {
            for (i in 0..10) {
                val r = 109f + 3.5f * i
                val h = r * .17f
                drawArc(gold.copy(alpha = if (i in 3..6) .88f else .46f), start, 180f, false,
                    center - Offset(r, h), Size(r * 2, h * 2), style = Stroke(if (i in 3..6) 2.4f else .8f))
            }
        }
        rings(180f)
        val shade = Color(0xFF10162A)
        drawCircle(Brush.linearGradient(listOf(lerp(gold, Color.White, .46f), gold, lerp(gold, shade, .64f), shade),
            center - Offset(16f, 57f), center + Offset(16f, 40f)), 62f, center)
        clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, 62f)) }) {
            for (i in -21..21) {
                val y = center.y + i * 3f
                drawLine(if (i % 3 == 0) shade.copy(.29f) else gold.copy(.34f), Offset(114f, y), Offset(246f, y),
                    if (i % 4 == 0) 2f else .75f)
            }
        }
        drawCircle(gold.copy(.8f), 62f, center, style = Stroke(.9f))
        rings(0f)
    }
    repeat(9) { row ->
        val y = 179f + row * 3.4f
        val wave = Path().apply {
            moveTo(0f, y)
            cubicTo(107f, y - 25f + 5f * cos(angle), 218f, y + 34f, 360f, y - 11f)
        }
        drawPath(wave, gold.copy(.5f), style = Stroke(.6f))
    }
}

private fun DrawScope.horizon(angle: Float, accent: Color) {
    val sun = Offset(253f, 121f + 3f * sin(angle))
    val glow = lerp(accent, Color.White, .58f)
    drawCircle(Brush.radialGradient(listOf(glow.copy(.8f), Color.Transparent), sun, 120f), 120f, sun)
    repeat(4) { drawCircle(glow.copy(.42f), 52f + 12 * it, sun, style = Stroke(.65f)) }
    drawCircle(glow, 40f, sun)
    val mountains = listOf(Color(0xFF9785AC), Color(0xFF63588D), Color(0xFF342F63), Color(0xFF1F1E44))
    mountains.forEachIndexed { layer, color ->
        val path = Path().apply {
            moveTo(-20f, 210f)
            for (i in -1..39) {
                val x = i * 10f + (layer + 1) * 2f * cos(angle)
                val y = 125f + layer * 17f + sin(i * .49f + layer * 2) * 12f + cos(i * 1.45f) * 4f
                lineTo(x, y)
            }
            lineTo(390f, 210f)
            close()
        }
        drawPath(path, color)
    }
    drawPath(Path().apply {
        moveTo(222f, 159f); cubicTo(135f, 183f, 271f, 174f, 119f, 206f)
        lineTo(185f, 206f); cubicTo(270f, 169f, 151f, 185f, 222f, 159f)
    }, lerp(Color(0xFFF9B998), accent, .62f))
    translate(9f * sin(angle), 5f * cos(2 * angle)) {
        drawPath(Path().apply {
            moveTo(-15f, 100f); cubicTo(94f, 40f, 92f, 136f, 48f, 106f)
            cubicTo(32f, 91f, 81f, 66f, 128f, 81f)
        }, Color.White.copy(.8f), style = Stroke(1.3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 5f), 9f * angle / (2f * PI.toFloat()))))
        fun triangle(a: Offset, b: Offset, c: Offset, color: Color) = drawPath(Path().apply {
            moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); close()
        }, color)
        val nose = Offset(219f, 21f)
        val fold = Offset(137f, 71f)
        val tail = Offset(145f, 103f)
        triangle(nose, Offset(81f, 58f), fold, Color.White)
        triangle(nose, fold, tail, Color(0xFFB4B5FF))
        triangle(nose, tail, Offset(151f, 69f), Color(0xFF696198))
        triangle(nose, Offset(151f, 69f), Offset(185f, 91f), Color(0xFFE9E9FF))
    }
}

private fun DrawScope.moonlight(angle: Float, light: Color = Color(0xFFAEF6F3)) {
    repeat(3) { band ->
        val glow = Path().apply {
            for (x in 0..360 step 4) {
                val y = 52f + 14f * band + sin(angle + x / 62f + band * .42f) * 23f + cos(x / 39f + angle) * 9f
                if (x == 0) moveTo(x.toFloat(), y) else lineTo(x.toFloat(), y)
            }
            lineTo(360f, 0f)
            lineTo(0f, 0f)
            close()
        }
        drawPath(glow, Brush.verticalGradient(listOf(Color.Transparent, light.copy(.23f)), 4f, 92f))
    }
    val moon = Offset(110f, 67f + 3f * sin(angle))
    drawCircle(Brush.radialGradient(listOf(light.copy(.56f), Color.Transparent), moon, 68f), 68f, moon)
    val disk = Path().apply { addOval(androidx.compose.ui.geometry.Rect(moon, 28f)) }
    val shadow = Path().apply { addOval(androidx.compose.ui.geometry.Rect(moon + Offset(10f, -8f), 24f)) }
    drawPath(Path.combine(PathOperation.Difference, disk, shadow), Color(0xFFE0FCFF))
    repeat(3) { i ->
        val ridge = Path().apply {
            moveTo(0f, 140f)
            for (x in 0..360 step 6) {
                val y = 100f + i * 12f + sin(x * .042f + i) * 11f + cos(x / 12f) * 4f + sin(x.toFloat()) * 3f
                lineTo(x.toFloat(), y)
            }
            lineTo(360f, 140f)
        }
        drawPath(ridge, lerp(Color(0xFF475887), Color(0xFF171B3B), i * .5f))
    }
    drawRect(Brush.verticalGradient(listOf(Color(0xFF427A9F), Color(0xFF171C44)), 139f, 205f),
        Offset(0f, 139f), Size(360f, 66f))
    repeat(22) { i ->
        val y = 141f + i * 3
        val x = moon.x + sin(2 * angle + i * 7) * (4 + i)
        val width = 8f + 11f * (1f + cos(angle + i * .74f))
        drawLine(light.copy(.7f - i * .025f), Offset(x - width, y), Offset(x + width, y), 1.4f, StrokeCap.Round)
    }
}

@Composable
internal fun SemesterStoryScene(chapter: Int, orbit: Boolean, accent: Color, ink: Color, drift: State<Float>, modifier: Modifier) {
    Spacer(modifier.drawWithCache {
        val unit = min(size.width / 360f, size.height / 205f)
        val frame = Size(360f, 205f)
        val tint = when {
            chapter == 1 -> Color(0xFF325599)
            orbit -> Color(0xFF54358E)
            else -> Color(0xFFED749F)
        }
        val glow = lerp(tint, accent, if (chapter == 1) .25f else .5f)
        val sky = Brush.verticalGradient(0f to ink, .59f to lerp(ink, glow, if (orbit) .36f else .88f),
            1f to ink, endY = frame.height)
        val fade = Brush.verticalGradient(0f to ink, .13f to ink.copy(0f), .73f to ink.copy(0f), 1f to ink, endY = frame.height)
        val sides = Brush.horizontalGradient(0f to ink, .12f to ink.copy(0f), .88f to ink.copy(0f), 1f to ink, endX = frame.width)
        val light = lerp(accent, Color.White, .62f)
        val halo = Brush.radialGradient(listOf(light, accent.copy(.48f), glow.copy(0f)), Offset(180f, 86f), 93f)
        val eclipse = Brush.radialGradient(listOf(ink, lerp(ink, glow, .26f)), Offset(193f, 74f), 76f)
        val dawn = Brush.verticalGradient(listOf(light, glow, ink), 125f, 163f)
        val trail = Brush.linearGradient(listOf(light.copy(0f), light), Offset(58f, -23f), Offset.Zero)
        val star = Path()
        val facets = Path()
        star.moveTo(0f, -44f)
        fun point(x: Float, y: Float, tipX: Float, tipY: Float) {
            star.lineTo(x, y)
            star.lineTo(tipX, tipY)
            facets.moveTo(0f, 0f)
            facets.lineTo(x, y)
            facets.lineTo(tipX, tipY)
            facets.close()
        }
        point(10f, -10f, 36f, 0f)
        point(10f, 10f, 0f, 44f)
        point(-10f, 10f, -36f, 0f)
        point(-10f, -10f, 0f, -44f)
        star.close()
        val ridge = Path().apply {
            moveTo(0f, 86f)
            lineTo(56f, 128f)
            lineTo(91f, 104f)
            lineTo(143f, 142f)
            lineTo(166f, 137f)
            lineTo(223f, 153f)
            lineTo(310f, 124f)
            lineTo(415f, 161f)
            lineTo(415f, 205f)
            lineTo(0f, 205f)
            close()
        }
        onDrawBehind {
            val time = drift.value
            val angle = time * (2f * PI.toFloat())
            withTransform({
                translate((size.width - frame.width * unit) / 2, (size.height - frame.height * unit) / 2)
                scale(unit, unit, Offset.Zero)
                clipRect(0f, 0f, frame.width, frame.height)
            }) {
                drawRect(sky, size = frame)
                val shift = 4f * cos(angle)
                repeat(78) { i ->
                    val x = (i * 137 % 353) + 3f + shift
                    val y = (i * 79 % 185) + 5f
                    val pulse = .6f + .38f * sin(angle * 2 + i)
                    if (i % 11 == 0) {
                        translate(x, y) {
                            scale(.06f + pulse * .08f, pivot = Offset.Zero) {
                                drawPath(star, light, alpha = pulse)
                            }
                        }
                    } else drawCircle(light, if (i % 5 == 0) 1f else .6f, Offset(x, y), alpha = pulse)
                }
                val flight = (time * 3f) % 1f
                if (flight < .4f) {
                    translate(365f - flight * 1060f, 9f + flight * 420f) {
                        drawLine(trail, Offset(58f, -23f), Offset.Zero, 1.15f)
                        drawCircle(Color.White, 1.6f, Offset.Zero)
                    }
                }
                when {
                    chapter == 0 && orbit -> planet(angle, accent)
                    chapter == 0 -> horizon(angle, accent)
                    chapter == 1 && !orbit -> moonlight(angle, accent)
                    else -> {
                        val center = Offset(180f, 86f)
                        drawCircle(halo, 93f, center)
                        repeat(3) { i ->
                            val radius = 65f + i * 12f
                            val a = angle + i * 4f
                            drawCircle(light.copy(.3f), radius, center, style = Stroke(.6f))
                            drawCircle(light, 1.8f, center + Offset(cos(a), sin(a)) * radius)
                        }
                        if (chapter == 1) {
                            drawCircle(light, 51f, center)
                            drawCircle(eclipse, 50f, center + Offset(5f + 3f * sin(angle), -4f))
                        } else {
                            translate(180f, 79f + 4f * sin(angle)) {
                                rotate(45f, Offset.Zero) {
                                    scale(.78f, pivot = Offset.Zero) { drawPath(star, accent) }
                                }
                                drawPath(star, Color.White)
                                drawPath(facets, accent)
                            }
                        }
                        if (orbit) {
                            val world = Offset(180f, 490f)
                            drawCircle(dawn, 365f, world)
                            drawCircle(light, 365f, world, style = Stroke(1.4f))
                            repeat(4) { drawCircle(accent.copy(.55f), 361f - it * 5, world, style = Stroke(.6f)) }
                        } else {
                            scale(-1f, 1f, center) { drawPath(ridge, lerp(glow, ink, .38f)) }
                            drawPath(ridge, dawn)
                            translate(-45f + 4f * cos(angle), 24f) { drawPath(ridge, ink) }
                        }
                    }
                }
                drawRect(fade, size = frame)
                if (size.width > frame.width * unit + 1f) drawRect(sides, size = frame)
            }
        }
    })
}

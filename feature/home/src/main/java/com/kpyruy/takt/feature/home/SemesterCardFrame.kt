package com.kpyruy.takt.feature.home

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.SemesterRarity

private val ice = Color(0xFF96FFF4)
private val violet = Color(0xFFCA9BFF)

internal fun Modifier.cardFrame(metal: Color, rarity: SemesterRarity?) = drawWithCache {
    val ink = Color(0xFF090F1B)
    val gleam = lerp(metal, Color.White, .78f)
    val shadow = lerp(metal, ink, .6f)
    val background = Brush.linearGradient(listOf(lerp(ink, metal, .16f), ink, Color(0xFF141E32)))
    val finish = Brush.linearGradient(when (rarity) {
        null -> listOf(shadow, metal, shadow)
        SemesterRarity.CLASSIC -> listOf(metal, gleam, shadow, metal, gleam)
        SemesterRarity.RARE -> listOf(gleam, metal, shadow, ice, gleam, shadow, metal)
        SemesterRarity.EPIC -> listOf(metal, gleam, violet, ice, metal, shadow, violet, gleam, metal)
    })
    val outline = semesterCardShape.createOutline(size, layoutDirection, this)
    val inset = 9.dp.toPx()
    val inner = CutCornerShape(15.dp).createOutline(
        Size(size.width - 2 * inset, size.height - 2 * inset), layoutDirection, this)
    val tier = (rarity?.ordinal ?: -1) + 1
    val edge = Stroke((4 + 2 * tier).dp.toPx())
    val star = Path().apply {
        val r = 5.dp.toPx()
        moveTo(0f, -r * 1.7f)
        lineTo(r * .33f, -r * .33f)
        lineTo(r, 0f)
        lineTo(r * .33f, r * .33f)
        lineTo(0f, r * 1.7f)
        lineTo(-r * .33f, r * .33f)
        lineTo(-r, 0f)
        lineTo(-r * .33f, -r * .33f)
        close()
    }
    onDrawBehind {
        drawRect(background)
        drawOutline(outline, finish, style = edge)
        if (tier > 0) translate(inset, inset) {
            drawOutline(inner, finish, alpha = .68f, style = Stroke(1.dp.toPx()))
        }
        if (tier >= 2) {
            for (x in listOf(inset, size.width - inset)) {
                translate(x, center.y) {
                    drawPath(star, gleam)
                    if (rarity == SemesterRarity.EPIC) {
                        for (sign in listOf(-1, 1)) {
                            val y = sign * 18.dp.toPx()
                            drawCircle(metal, 2.dp.toPx(), Offset(0f, y))
                            drawCircle(ice, 1.dp.toPx(), Offset(0f, 1.5f * y))
                        }
                    }
                }
            }
        }
    }
}

internal fun DrawScope.drawCardSheen(rarity: SemesterRarity?, metal: Color, tilt: Offset, light: Float, shine: Float) {
    val width = size.width
    if (shine < 1f) {
        val x = width * (shine * 2.4f - .7f)
        drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(.19f), Color.Transparent),
            Offset(x, 0f), Offset(x + width * .32f, size.height * .086f)))
    }
    if (light <= 0f) return
    val point = Offset(center.x * (1f + tilt.x), center.y * (1f + tilt.y))
    drawRect(Brush.radialGradient(listOf(Color.White.copy(.16f), metal.copy(0f)), point, width * .6f), alpha = light)
    val band = Offset(width * .32f, width * (.12f + tilt.y * .07f))
    val colors = when (rarity) {
        null -> return
        SemesterRarity.CLASSIC -> listOf(metal.copy(0f), metal.copy(.09f), metal.copy(0f))
        SemesterRarity.RARE -> listOf(ice.copy(0f), ice.copy(.14f), Color.White.copy(.07f), metal.copy(0f))
        SemesterRarity.EPIC -> listOf(violet.copy(0f), violet.copy(.18f), ice.copy(.16f),
            Color.White.copy(.12f), metal.copy(.18f), metal.copy(0f))
    }
    drawRect(Brush.linearGradient(colors, point - band, point + band), alpha = light)
}

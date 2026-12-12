package com.minehost.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.minehost.mobile.core.model.ServerSoftware

/**
 * Small drawn badge for each server software, in the same spirit as the
 * loader icons on Modrinth: one recognisable, coloured mark per software.
 * Everything is drawn on a 24 x 24 grid so the mark stays crisp at any size.
 */
@Composable
fun SoftwareGlyph(
    software: ServerSoftware,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val pen = Pen(u)
        when (software) {
            ServerSoftware.VANILLA -> drawCube(tint, pen)
            ServerSoftware.PAPER -> drawPaper(tint, pen)
            ServerSoftware.PURPUR -> drawCrystal(tint, pen)
            ServerSoftware.FOLIA -> drawLayers(tint, pen)
            ServerSoftware.LEAF -> drawLeaf(tint, pen)
            ServerSoftware.PUFFERFISH -> drawPufferfish(tint, pen)
            ServerSoftware.SPIGOT -> drawDroplet(tint, pen)
            ServerSoftware.FABRIC -> drawWeave(tint, pen)
            ServerSoftware.FORGE -> drawAnvil(tint, pen, 1f, 0f, 1f)
            ServerSoftware.NEOFORGE -> {
                drawAnvil(tint, pen, 0.82f, 0.4f, 4.2f)
                drawSpark(tint, pen)
            }
        }
    }
}

/** Maps the 24 x 24 design grid onto pixels, with an optional scale and shift. */
private class Pen(
    private val u: Float,
    private val dx: Float = 0f,
    private val dy: Float = 0f,
    private val s: Float = 1f,
) {
    fun x(v: Float) = (dx + v * s) * u
    fun y(v: Float) = (dy + v * s) * u
    fun at(px: Float, py: Float) = Offset(x(px), y(py))
    fun width(v: Float) = v * s * u

    fun poly(vararg points: Float): Path {
        val path = Path()
        path.moveTo(x(points[0]), y(points[1]))
        var i = 2
        while (i + 1 < points.size) {
            path.lineTo(x(points[i]), y(points[i + 1]))
            i += 2
        }
        path.close()
        return path
    }

    fun roundRect(x0: Float, y0: Float, x1: Float, y1: Float, r: Float): Path {
        val path = Path()
        val left = x(x0)
        val top = y(y0)
        val right = x(x1)
        val bottom = y(y1)
        val radius = width(r)
        path.addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                radiusX = radius,
                radiusY = radius,
            ),
        )
        return path
    }
}

private fun DrawScope.drawCube(tint: Color, pen: Pen) {
    drawPath(pen.poly(12f, 2.5f, 21f, 7.2f, 12f, 12f, 3f, 7.2f), tint.copy(alpha = 0.95f))
    drawPath(pen.poly(3f, 7.2f, 12f, 12f, 12f, 21.4f, 3f, 16.6f), tint.copy(alpha = 0.55f))
    drawPath(pen.poly(21f, 7.2f, 21f, 16.6f, 12f, 21.4f, 12f, 12f), tint.copy(alpha = 0.32f))
}

private fun DrawScope.drawPaper(tint: Color, pen: Pen) {
    val sheet = Path().apply {
        moveTo(pen.x(4.5f), pen.y(2.5f))
        lineTo(pen.x(14f), pen.y(2.5f))
        lineTo(pen.x(20f), pen.y(8.5f))
        lineTo(pen.x(20f), pen.y(21.5f))
        lineTo(pen.x(4.5f), pen.y(21.5f))
        close()
    }
    drawPath(sheet, tint.copy(alpha = 0.22f))
    drawPath(sheet, tint, style = Stroke(width = pen.width(1.7f)))
    drawPath(pen.poly(14f, 2.5f, 20f, 8.5f, 14f, 8.5f), tint)
    listOf(8f, 12f, 16f).forEach { lineY ->
        drawLine(
            color = tint.copy(alpha = 0.85f),
            start = pen.at(8f, lineY),
            end = pen.at(16.5f, lineY),
            strokeWidth = pen.width(1.5f),
        )
    }
}

private fun DrawScope.drawCrystal(tint: Color, pen: Pen) {
    val gem = pen.poly(12f, 2f, 18.5f, 8.5f, 15.5f, 22f, 8.5f, 22f, 5.5f, 8.5f)
    drawPath(gem, tint.copy(alpha = 0.9f))
    drawPath(gem, tint.copy(alpha = 0.55f), style = Stroke(width = pen.width(1.2f)))
    drawLine(tint.copy(alpha = 0.35f), pen.at(12f, 3f), pen.at(12f, 21f), pen.width(1.1f))
    drawLine(tint.copy(alpha = 0.35f), pen.at(6.2f, 9f), pen.at(17.8f, 9f), pen.width(1.1f))
}

private fun DrawScope.drawLayers(tint: Color, pen: Pen) {
    val alphas = listOf(0.9f, 0.6f, 0.35f)
    alphas.forEachIndexed { index, alpha ->
        val y = 5.5f + index * 6.2f
        drawPath(
            pen.roundRect(4.5f, y, 19.5f, y + 4f, 2f),
            tint.copy(alpha = alpha),
        )
    }
}

private fun DrawScope.drawLeaf(tint: Color, pen: Pen) {
    val leaf = Path().apply {
        moveTo(pen.x(5f), pen.y(19.5f))
        quadraticTo(pen.x(4.5f), pen.y(6.5f), pen.x(18f), pen.y(4.5f))
        quadraticTo(pen.x(19.5f), pen.y(17f), pen.x(5f), pen.y(19.5f))
        close()
    }
    drawPath(leaf, tint.copy(alpha = 0.3f))
    drawPath(leaf, tint, style = Stroke(width = pen.width(1.7f)))
    drawLine(tint, pen.at(6.5f, 18.5f), pen.at(16.5f, 6.5f), pen.width(1.5f))
}

private fun DrawScope.drawPufferfish(tint: Color, pen: Pen) {
    drawCircle(tint.copy(alpha = 0.85f), radius = pen.width(6.2f), center = pen.at(12f, 12.5f))
    drawCircle(tint, radius = pen.width(1.9f), center = pen.at(10f, 11f))
    val spikes = listOf(
        12f to 2.5f, 19f to 6f, 21f to 13f, 17f to 20f,
        12f to 22.5f, 6f to 19f, 3f to 12f, 6f to 5.5f,
    )
    spikes.forEach { (sx, sy) ->
        drawLine(
            color = tint,
            start = Offset(pen.x(12f), pen.y(12.5f)),
            end = pen.at(sx, sy),
            strokeWidth = pen.width(1.5f),
        )
    }
}

private fun DrawScope.drawDroplet(tint: Color, pen: Pen) {
    val drop = Path().apply {
        moveTo(pen.x(12f), pen.y(2.5f))
        quadraticTo(pen.x(19.5f), pen.y(11f), pen.x(19.5f), pen.y(15.5f))
        quadraticTo(pen.x(19.5f), pen.y(21.5f), pen.x(12f), pen.y(21.5f))
        quadraticTo(pen.x(4.5f), pen.y(21.5f), pen.x(4.5f), pen.y(15.5f))
        quadraticTo(pen.x(4.5f), pen.y(11f), pen.x(12f), pen.y(2.5f))
        close()
    }
    drawPath(drop, tint.copy(alpha = 0.9f))
    drawCircle(
        color = tint.copy(alpha = 0.35f),
        radius = pen.width(2.1f),
        center = pen.at(9.5f, 16f),
    )
}

private fun DrawScope.drawWeave(tint: Color, pen: Pen) {
    drawPath(pen.roundRect(6.5f, 3.5f, 10.5f, 20.5f, 1.6f), tint.copy(alpha = 0.9f))
    drawPath(pen.roundRect(13.5f, 3.5f, 17.5f, 20.5f, 1.6f), tint.copy(alpha = 0.9f))
    drawPath(pen.roundRect(3.5f, 6.5f, 20.5f, 10.5f, 1.6f), tint.copy(alpha = 0.45f))
    drawPath(pen.roundRect(3.5f, 13.5f, 20.5f, 17.5f, 1.6f), tint.copy(alpha = 0.45f))
}

private fun DrawScope.drawAnvil(tint: Color, pen: Pen, scale: Float, dx: Float, dy: Float) {
    // Shifted and shrunk points, so NeoForge can share the anvil shape.
    fun shape(vararg points: Float): Path {
        val shifted = FloatArray(points.size)
        for (i in points.indices step 2) {
            shifted[i] = dx + points[i] * scale
            shifted[i + 1] = dy + points[i + 1] * scale
        }
        return pen.poly(*shifted)
    }
    drawPath(shape(3.5f, 5.5f, 20.5f, 5.5f, 18f, 9.2f, 6f, 9.2f), tint.copy(alpha = 0.95f))
    drawPath(shape(8.5f, 9.2f, 15.5f, 9.2f, 14f, 14.5f, 10f, 14.5f), tint.copy(alpha = 0.7f))
    drawPath(shape(6.5f, 14.5f, 17.5f, 14.5f, 19f, 18.5f, 5f, 18.5f), tint.copy(alpha = 0.95f))
}

private fun DrawScope.drawSpark(tint: Color, pen: Pen) {
    val center = pen.at(19f, 4.5f)
    listOf(
        Offset(pen.x(19f), pen.y(1.2f)),
        Offset(pen.x(19f), pen.y(7.8f)),
        Offset(pen.x(15.7f), pen.y(4.5f)),
        Offset(pen.x(22.3f), pen.y(4.5f)),
    ).forEach { edge ->
        drawLine(tint, center, edge, pen.width(1.4f))
    }
}

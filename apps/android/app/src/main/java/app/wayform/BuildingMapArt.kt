package app.wayform

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal fun DrawScope.drawBuildingExterior(footprint: List<Offset>, storeys: Int, scale: Float) {
    val floorCount = storeys.coerceIn(1, 40)
    val height = floorCount * 3.2f * scale
    val roof = footprint.map { it - Offset(0f, height) }
    val roofOutline = mapPolygon(roof)
    val roofBounds = roofOutline.getBounds()
    val roofSpan = minOf(roofBounds.width, roofBounds.height)
    val shadowOffset = Offset(height * .66f, height * .49f)
    for (layer in 3 downTo 1) {
        drawPath(mapPolygon(footprint.map { it + shadowOffset * (layer / 3f) }),
            Color(0xFF101912).copy(alpha = .17f))
    }
    drawPath(mapPolygon(footprint), Color(0xFF39463D), style = Stroke((.60f * scale).coerceIn(1f, 3.5.dp.toPx())))

    val clockwise = clockwiseOnMap(roof)
    roof.forEachIndexed { index, from ->
        val to = roof[(index + 1) % roof.size]
        if (if (clockwise) to.x < from.x else to.x > from.x) {
            drawBuildingFacade(from, to, height, floorCount, scale)
        }
    }

    drawPath(
        roofOutline,
        Brush.linearGradient(listOf(Color(0xFFADB5AA), Color(0xFF697D74)), roofBounds.topLeft, roofBounds.bottomRight),
    )
    if (roofSpan > 5.dp.toPx()) {
        val centre = roofBounds.center
        val inset = (2f * scale / roofSpan).coerceIn(.018f, .10f)
        val inside = mapPolygon(roof.map { point -> point + (centre - point) * inset })
        clipPath(roofOutline) {
            drawPath(
                inside,
                Brush.linearGradient(listOf(Color(0xFF5C7067), Color(0xFF82978A)), roofBounds.topLeft, roofBounds.bottomRight),
            )
            drawPath(inside, Color(0xAA3B5149), style = Stroke((.20f * scale).coerceIn(.65f, 2.5.dp.toPx())))
        }
        if (roof.size == 4 && roofSpan > 24.dp.toPx()) {
            drawRoofSeams(roof, inside, scale)
        }
    }
    drawPath(roofOutline, Color(0x88E5E2CD), style = Stroke((.19f * scale).coerceIn(.6f, 2.5.dp.toPx())))
}

private fun DrawScope.drawBuildingFacade(from: Offset, to: Offset, height: Float, floors: Int, scale: Float) {
    val across = to - from
    val length = across.getDistance()
    if (length < 1f) return
    val down = Offset(0f, height)
    val oblique = abs(across.y) > abs(across.x) * .45f
    val upper = if (oblique) Color(0xFF536763) else Color(0xFF8A9689)
    val lower = if (oblique) Color(0xFF324540) else Color(0xFF515F53)
    drawPath(mapPolygon(listOf(from, to, to + down, from + down)),
        Brush.linearGradient(listOf(upper, lower), from, from + down))

    val floorHeight = height / floors
    val bayCount = (length / (scale * 4.1f).coerceAtLeast(5.dp.toPx())).toInt().coerceIn(1, 42)
    val band = (.15f * scale).coerceIn(.65f, 2.dp.toPx())
    if (floorHeight < 2.5.dp.toPx() || length < 7.dp.toPx()) return
    repeat(floors) { row ->
        val zoneTop = floorHeight * row
        val upperWindow = Offset(0f, zoneTop + floorHeight * .24f)
        val lowerWindow = Offset(0f, zoneTop + floorHeight * .75f)
        repeat(bayCount) { bay ->
            val left = from + across * ((bay + .21f) / bayCount)
            val right = from + across * ((bay + .83f) / bayCount)
            val reflection = if ((row + bay * 3) % 7 == 0) Color(0xFF657B72) else Color(0xFF344943)
            drawPath(mapPolygon(listOf(left + upperWindow, right + upperWindow, right + lowerWindow, left + lowerWindow)),
                Brush.linearGradient(listOf(reflection, Color(0xFF293C38)), left + upperWindow, left + lowerWindow))
            drawLine(Color(0x777E9B94), left + upperWindow, right + upperWindow, strokeWidth = band)
        }
        val ledge = Offset(0f, zoneTop + floorHeight * .89f)
        drawLine(Color(0x66617568), from + ledge, to + ledge, strokeWidth = band)
    }
    drawLine(Color(0xCC304337), from + down, to + down, strokeWidth = band * 2)
}

private fun DrawScope.drawRoofSeams(roof: List<Offset>, inside: Path, scale: Float) {
    val count = ((roof[1] - roof[0]).getDistance() / (scale * 5.8f).coerceAtLeast(7.dp.toPx())).toInt().coerceIn(2, 22)
    clipPath(inside) {
        for (i in 1 until count) {
            val position = i.toFloat() / count
            val north = roof[0] + (roof[1] - roof[0]) * position
            val south = roof[3] + (roof[2] - roof[3]) * position
            drawLine(Color(0x55505E56), north, south, strokeWidth = (.12f * scale).coerceAtLeast(.65f))
        }
    }
}

internal fun clockwiseOnMap(points: List<Offset>): Boolean = points.indices.sumOf { index ->
    val a = points[index]
    val b = points[(index + 1) % points.size]
    (a.x * b.y - b.x * a.y).toDouble()
} > 0.0

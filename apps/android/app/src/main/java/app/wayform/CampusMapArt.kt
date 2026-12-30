package app.wayform

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

private val SunlitGrass = Color(0xFF82965B)
private val GroundShade = Color(0xFF152B20)
private val PropShadow = Color(0x70102018)
internal val CampusBackdrop = listOf(Color(0xFF344336), Color(0xFF1D2723), Color(0xFF101116))

internal fun DrawScope.drawCampusGround(kind: String, boundary: List<Offset>, scale: Float, detailed: Boolean) {
    if (boundary.size < 3 || scale <= 0f) return
    val outline = mapPolygon(boundary)
    val area = outline.getBounds()
    if (area.width <= 0 || area.height <= 0 || !area.overlaps(Rect(Offset.Zero, size))) return
    val tones = when (kind) {
        "lawn" -> Color(0xFF62794A) to Color(0xFF3B573A)
        "planting" -> Color(0xFF4B6842) to Color(0xFF2A4435)
        "water" -> Color(0xFF497E78) to Color(0xFF163F49)
        "paving" -> Color(0xFF8A8872) to Color(0xFF5F665B)
        "parking" -> Color(0xFF626A61) to Color(0xFF424E49)
        else -> Color(0xFF515A50) to Color(0xFF38453F)
    }
    if (!detailed) {
        drawPath(outline, tones.second)
        return
    }
    drawPath(outline, Brush.linearGradient(listOf(tones.first, tones.second), area.topLeft, area.bottomRight))
    // Seed from dimensions in map units so texture follows the polygon through zoom and pan.
    val pattern = Random(kind.hashCode() * 31 + (area.width / scale).roundToInt() * 17 + (area.height / scale).roundToInt())
    clipPath(outline) {
        when (kind) {
            "lawn", "planting" -> drawVegetationGrain(area, scale, pattern, kind == "planting")
            "water" -> drawWater(area, scale, pattern)
            "paving" -> drawPaving(boundary, area, scale)
            else -> drawGravel(area, scale, pattern)
        }
    }
}

internal fun DrawScope.fadeCampusBoundary(
    footprint: List<Offset>,
    backdropCenter: Offset,
    backdropRadius: Float,
    scale: Float,
) {
    val clockwise = clockwiseOnMap(footprint)
    val feather = (6f * scale).coerceAtMost(16.dp.toPx())
    if (feather < 1f || backdropRadius <= 0f) return
    clipPath(mapPolygon(footprint)) {
        footprint.forEachIndexed { index, from ->
            val to = footprint[(index + 1) % footprint.size]
            val along = to - from
            val length = along.getDistance()
            if (length == 0f) return@forEachIndexed
            val inside = Offset(-along.y, along.x) * (if (clockwise) feather / length else -feather / length)
            val midpoint = (from + to) / 2f
            val tone = ((midpoint - backdropCenter).getDistance() / backdropRadius).coerceIn(0f, 1f) * 2f
            val stop = tone.toInt().coerceAtMost(1)
            val color = lerp(CampusBackdrop[stop], CampusBackdrop[stop + 1], tone - stop)
            drawPath(
                mapPolygon(listOf(from, to, to + inside, from + inside)),
                Brush.linearGradient(listOf(color, color.copy(alpha = 0f)), from, from + inside),
            )
        }
    }
}

private fun DrawScope.drawVegetationGrain(area: Rect, scale: Float, pattern: Random, dense: Boolean) {
    val worldArea = area.width / scale * (area.height / scale)
    val patches = (worldArea / 220).roundToInt().coerceIn(3, 11)
    repeat(patches) { index ->
        val point = pattern.pointIn(area)
        val radius = (7f + pattern.nextFloat() * 12f) * scale
        val tone = if (index % 2 == 0) SunlitGrass else GroundShade
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tone.copy(alpha = if (dense) .36f else .32f), tone.copy(alpha = 0f)),
                center = point,
                radius = radius
            ),
            radius = radius,
            center = point
        )
    }
    val blades = (worldArea / if (dense) 18f else 38f).roundToInt().coerceIn(12, 86)
    repeat(blades) { index ->
        val point = pattern.pointIn(area)
        val tone = if (index % 3 == 0) GroundShade.copy(alpha = .31f) else SunlitGrass.copy(alpha = .38f)
        val span = (0.4f + pattern.nextFloat() * 1.3f) * scale
        drawCampusEllipse(tone, point, span, span * .44f)
    }
}

private fun DrawScope.drawWater(area: Rect, scale: Float, pattern: Random) {
    val sheen = Offset(area.left + area.width * .28f, area.top + area.height * .36f)
    val radius = maxOf(area.width, area.height) * .65f
    drawCircle(
        brush = Brush.radialGradient(
            listOf(Color(0xB34F9F90), Color(0x004F9F90)),
            center = sheen,
            radius = radius
        ),
        radius = radius,
        center = sheen
    )
    val stroke = (scale * .14f).coerceIn(.35.dp.toPx(), 1.2.dp.toPx())
    repeat(16) { index ->
        val point = pattern.pointIn(area)
        val ripple = (0.7f + pattern.nextFloat() * 2.4f) * scale
        val tint = if (index % 4 == 0) Color(0x606DACA1) else Color(0x3249827E)
        drawLine(tint, point, point + Offset(ripple, ripple * .11f), stroke, StrokeCap.Round)
    }
}

private fun DrawScope.drawPaving(boundary: List<Offset>, area: Rect, scale: Float) {
    val longest = boundary.indices.map { index -> boundary[(index + 1) % boundary.size] - boundary[index] }
        .maxBy { it.getDistanceSquared() }
    val length = longest.getDistance()
    if (length <= 0f) return
    val direction = longest / length
    val normal = Offset(-direction.y, direction.x)
    val local = boundary.map { it - area.center }
    val spans = local.map { it.x * direction.x + it.y * direction.y }
    val depths = local.map { it.x * normal.x + it.y * normal.y }
    val reach = spans.maxOf { kotlin.math.abs(it) }
    val course = maxOf(scale * 1.25f, Offset(area.width, area.height).getDistance() / 44f)
    val firstRow = floor(depths.min() / course).toInt()
    val lastRow = ceil(depths.max() / course).toInt()
    val joint = course * 2.5f
    val seams = ceil(reach / joint / 2).toInt()
    val tint = Color(0x3F2D3A34)
    val stroke = (scale * .08f).coerceIn(.3.dp.toPx(), .75.dp.toPx())
    for (row in firstRow..lastRow) {
        val edge = area.center + normal * (row * course)
        drawLine(tint, edge - direction * reach, edge + direction * reach, stroke)
        for (column in -seams..seams) {
            val seam = edge + direction * ((column + if (row % 2 == 0) 0f else .5f) * joint)
            drawLine(tint, seam, seam + normal * course, stroke)
        }
    }
}

private fun DrawScope.drawGravel(area: Rect, scale: Float, pattern: Random) {
    val grains = (area.width / scale * (area.height / scale) / 32).roundToInt().coerceIn(12, 72)
    repeat(grains) { count ->
        val point = pattern.pointIn(area)
        val tint = if (count % 2 == 0) Color(0x49636E5E) else Color(0x3F293F34)
        drawCampusEllipse(tint, point, scale * .32f, scale * .2f)
    }
}

internal fun DrawScope.drawCampusProp(
    kind: String,
    worldPoint: Offset,
    screenPoint: Offset,
    scale: Float,
    pitched: Boolean
) {
    val unit = scale.coerceAtMost(10.dp.toPx())
    if (unit <= 0f || !Rect(Offset.Zero, size).inflate(unit * 8f).contains(screenPoint)) return
    when (kind) {
        "tree" -> drawTree(worldPoint, screenPoint, unit, pitched)
        "bench" -> drawBench(screenPoint, unit, pitched)
        "lamp" -> drawLamp(screenPoint, unit, pitched)
        "statue" -> drawStatue(screenPoint, unit, pitched)
        "fountain" -> drawFountain(screenPoint, unit, pitched)
    }
}

private fun DrawScope.drawTree(worldPoint: Offset, base: Offset, unit: Float, pitched: Boolean) {
    val variation = Random(worldPoint.x.toBits() * 31 + worldPoint.y.toBits())
    val radius = (1.20f + variation.nextFloat() * 1.05f) * unit
    val high = if (pitched) radius * (1.2f + variation.nextFloat() * .66f) else 0f
    val crown = base - Offset(0f, high * .72f)
    val shadow = base + Offset(radius * .9f, radius * .65f)
    drawCampusEllipse(PropShadow, shadow, radius * 1.62f, radius * .77f)
    if (pitched) {
        drawLine(Color(0xFF514738), base, crown, unit * .17f, StrokeCap.Round)
        drawLine(Color(0xFF9B8C62), base - Offset(unit * .06f, 0f), crown, unit * .053f, StrokeCap.Round)
    }

    val foliage = when (variation.nextInt(3)) {
        0 -> listOf(Color(0xFF324F36), Color(0xFF557748), Color(0xFF88A268))
        1 -> listOf(Color(0xFF254D3C), Color(0xFF416D52), Color(0xFF74966A))
        else -> listOf(Color(0xFF3C5333), Color(0xFF647B45), Color(0xFF9AAB67))
    }
    drawCampusEllipse(foliage[0], crown, radius * 1.16f, radius)
    repeat(6) { cluster ->
        val x = (variation.nextFloat() - .54f) * radius * 1.38f
        val y = (variation.nextFloat() - .58f) * radius * 1.05f
        val spread = (.43f + variation.nextFloat() * .24f) * radius
        val light = if (cluster % 3 == 0 && x + y < 0) foliage[2] else foliage[1]
        drawCampusEllipse(light, crown + Offset(x, y), spread, spread * .74f)
    }
    drawCampusEllipse(foliage[2].copy(alpha = .64f), crown - Offset(radius * .38f, radius * .43f), radius * .35f, radius * .19f)
}

private fun DrawScope.drawBench(base: Offset, unit: Float, pitched: Boolean) {
    val seat = base - Offset(0f, if (pitched) unit * .42f else 0f)
    val left = seat - Offset(unit * .87f, 0f)
    val right = seat + Offset(unit * .87f, unit * .16f)
    drawCampusEllipse(PropShadow, base + Offset(unit * .52f, unit * .34f), unit * 1.1f, unit * .45f)
    if (pitched) {
        val support = Offset(0f, unit * .43f)
        drawLine(Color(0xFF464E47), left, left + support, unit * .17f)
        drawLine(Color(0xFF464E47), right, right + support, unit * .17f)
    }
    drawLine(Color(0xFF534C36), left, right, unit * .44f, StrokeCap.Round)
    drawLine(Color(0xFFB49B69), left - Offset(0f, unit * .11f), right - Offset(0f, unit * .11f), unit * .16f, StrokeCap.Round)
}

private fun DrawScope.drawLamp(base: Offset, unit: Float, pitched: Boolean) {
    val bulb = base - Offset(0f, if (pitched) unit * 1.9f else 0f)
    if (pitched) {
        drawLine(PropShadow, base, base + Offset(unit * 1.6f, unit * 1.05f), unit * .19f)
        drawLine(Color(0xFFB3BFAB), base, bulb, unit * .15f, StrokeCap.Round)
    }
    drawCampusEllipse(Color(0xFF3C4C46), bulb, unit * .37f, unit * .32f)
    drawCampusEllipse(Color(0xFFDCD6A5), bulb - Offset(0f, unit * .06f), unit * .24f, unit * .16f)
}

private fun DrawScope.drawStatue(base: Offset, unit: Float, pitched: Boolean) {
    val plinth = base - Offset(0f, if (pitched) unit * .4f else 0f)
    drawCampusEllipse(PropShadow, base + Offset(unit * .92f, unit * .44f), unit * 1.12f, unit * .53f)
    drawRoundRect(
        Color(0xFFB8B5A0),
        topLeft = plinth - Offset(unit * .68f, unit * .47f),
        size = Size(unit * 1.36f, unit * .94f),
        cornerRadius = CornerRadius(unit * .12f)
    )
    val head = plinth - Offset(0f, if (pitched) unit * 1.0f else 0f)
    drawLine(Color(0xFF57675D), plinth, head, unit * .51f, StrokeCap.Round)
    drawCircle(Color(0xFF82958A), unit * .25f, head)
}

private fun DrawScope.drawFountain(base: Offset, unit: Float, pitched: Boolean) {
    val basin = Size(unit * 2.85f, unit * if (pitched) 1.83f else 2.85f)
    val corner = base - Offset(basin.width / 2f, basin.height / 2f)
    drawCampusEllipse(PropShadow, base + Offset(unit * .4f, unit * .32f), unit * 1.63f, basin.height * .61f)
    drawOval(Color(0xFF376D73), corner, basin)
    drawOval(Color(0xFFBDD4BC), corner, basin, style = Stroke(unit * .17f))
    val spray = base - Offset(0f, if (pitched) unit * .72f else 0f)
    if (pitched) drawLine(Color(0xFFC2E9DB), base, spray, unit * .12f, StrokeCap.Round)
    drawCampusEllipse(Color(0xFF8AC1BA), spray, unit * .53f, unit * .19f)
    drawCircle(Color(0xFFD8EBDB), unit * .16f, spray)
}

private fun Random.pointIn(area: Rect) = Offset(
    area.left + nextFloat() * area.width,
    area.top + nextFloat() * area.height
)

private fun DrawScope.drawCampusEllipse(tint: Color, center: Offset, rx: Float, ry: Float) {
    drawOval(tint, center - Offset(rx, ry), Size(rx * 2f, ry * 2f))
}

package app.wayform

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor

private data class FloorFinish(val light: Color, val shade: Color, val tileSize: Offset, val staggered: Boolean = false)

private val HallTile = FloorFinish(Color(0xFF657178), Color(0xFF485359), Offset(1.8f, 1.35f))
private val LobbyFloor = FloorFinish(Color(0xFF7B7061), Color(0xFF52483C), Offset(2.7f, .76f), staggered = true)
private val LiftTile = FloorFinish(Color(0xFF60747D), Color(0xFF405159), Offset(1.4f, 1.4f))
private val ServiceTile = FloorFinish(Color(0xFF56686A), Color(0xFF3E4B50), Offset(1.3f, 1.3f))
private val RestrictedFloor = FloorFinish(Color(0xFF50545A), Color(0xFF32373D), Offset(2.1f, 1.4f))
private val RoomFloor = FloorFinish(Color(0xFF616261), Color(0xFF464A4A), Offset(1.7f, 2.1f))

private fun floorFinish(kind: String) = when (kind) {
    "corridor" -> HallTile
    "entrance", "lobby" -> LobbyFloor
    "vertical-circulation" -> LiftTile
    "service" -> ServiceTile
    "restricted" -> RestrictedFloor
    else -> RoomFloor
}

internal fun DrawScope.drawInteriorFloor(
    kind: String,
    boundary: List<Offset>,
    scale: Float,
    pitched: Boolean,
    tileOrigin: Offset = Offset.Zero,
) {
    val surface = mapPolygon(boundary)
    val bounds = surface.getBounds()
    val finish = floorFinish(kind)
    if (!pitched) {
        drawPath(surface, finish.light)
        return
    }
    drawPath(surface, Brush.linearGradient(listOf(finish.light, finish.shade), bounds.topLeft, bounds.bottomRight))
    if (minOf(finish.tileSize.x, finish.tileSize.y) * scale < 3.dp.toPx()) return

    val tiles = InteriorTilePlane(tileOrigin, scale)
    val footprint = boundary.map(tiles::unproject)
    val mapCorners = listOf(Offset.Zero, Offset(size.width, 0f), Offset(0f, size.height), Offset(size.width, size.height))
    val visible = mapCorners.map(tiles::unproject)
    val extent = Rect(
        left = maxOf(footprint.minOf { it.x }, visible.minOf { it.x }),
        top = maxOf(footprint.minOf { it.y }, visible.minOf { it.y }),
        right = minOf(footprint.maxOf { it.x }, visible.maxOf { it.x }),
        bottom = minOf(footprint.maxOf { it.y }, visible.maxOf { it.y }),
    )
    if (extent.width <= 0f || extent.height <= 0f) return

    clipPath(surface) {
        fun grout(from: Offset, to: Offset) {
            drawLine(Color(0x420C161C), tiles.project(from), tiles.project(to), strokeWidth = .38.dp.toPx())
        }
        if (!finish.staggered) {
            val firstColumn = ceil(extent.left / finish.tileSize.x).toInt()
            val lastColumn = floor(extent.right / finish.tileSize.x).toInt()
            for (column in firstColumn..lastColumn) {
                val x = column * finish.tileSize.x
                grout(Offset(x, extent.top), Offset(x, extent.bottom))
            }
        }
        val firstRow = floor(extent.top / finish.tileSize.y).toInt()
        val lastRow = floor(extent.bottom / finish.tileSize.y).toInt()
        for (row in firstRow..lastRow) {
            val y = row * finish.tileSize.y
            grout(Offset(extent.left, y), Offset(extent.right, y))
            if (finish.staggered) {
                val stagger = if (row % 2 == 0) 0f else finish.tileSize.x / 2
                val first = ceil((extent.left - stagger) / finish.tileSize.x).toInt()
                val last = floor((extent.right - stagger) / finish.tileSize.x).toInt()
                val top = y.coerceAtLeast(extent.top)
                val bottom = (y + finish.tileSize.y).coerceAtMost(extent.bottom)
                for (column in first..last) {
                    val x = column * finish.tileSize.x + stagger
                    grout(Offset(x, top), Offset(x, bottom))
                }
            }
        }
    }
}

internal fun DrawScope.drawInteriorWall(
    from: Offset,
    to: Offset,
    rise: Float,
    interior: Boolean,
    scale: Float,
    startCap: Boolean,
    endCap: Boolean,
) {
    val edge = to - from
    val length = edge.getDistance()
    if (length <= .2f) return
    if (rise <= 0f) {
        drawLine(Color(0xFF98A3A5), from, to, strokeWidth = 1.dp.toPx())
        return
    }

    val normal = Offset(-edge.y, edge.x) / length
    val towardViewer = if (normal.y < 0f) normal * -1f else normal
    val halfThickness = (.14f * scale).coerceIn(.45.dp.toPx(), 1.35.dp.toPx())
    val thickness = towardViewer * halfThickness
    val lift = Offset(0f, rise)
    val frontFrom = from + thickness
    val frontTo = to + thickness
    val topFrom = from - lift
    val topTo = to - lift
    val tint = if (interior) Color(0xFF838F92) else Color(0xFF617176)

    drawLine(Color(0x8A11181D), frontFrom + towardViewer, frontTo + towardViewer,
        strokeWidth = 1.4.dp.toPx())
    drawPath(
        mapPolygon(listOf(frontFrom, frontTo, frontTo - lift, frontFrom - lift)),
        Brush.verticalGradient(
            listOf(tint, Color(0xFF43535B)),
            startY = minOf(frontFrom.y, frontTo.y) - rise,
            endY = maxOf(frontFrom.y, frontTo.y),
        ),
    )
    drawLine(Color(0x80313C42), frontFrom - lift * .1f, frontTo - lift * .1f, strokeWidth = .75.dp.toPx())

    val face = if (interior) Color(0xFFBBC4C5) else Color(0xFF9EAAAD)
    drawPath(mapPolygon(listOf(topFrom + thickness, topTo + thickness, topTo - thickness, topFrom - thickness)), face)
    if (startCap) drawWallEnd(from, thickness, lift)
    if (endCap) drawWallEnd(to, thickness, lift)
    drawLine(Color(0xCBE0E5DB), topFrom + thickness, topTo + thickness, strokeWidth = .38.dp.toPx())
}

internal fun DrawScope.drawDoorThreshold(from: Offset, to: Offset, scale: Float) {
    val width = (.16f * scale).coerceIn(.65.dp.toPx(), 2.2.dp.toPx())
    drawLine(Color(0x87546066), from, to, strokeWidth = width * 1.7f)
    drawLine(Color(0xC299ABA8), from, to, strokeWidth = width)
}

private fun DrawScope.drawWallEnd(base: Offset, thickness: Offset, lift: Offset) {
    drawPath(
        mapPolygon(listOf(base - thickness, base + thickness, base + thickness - lift, base - thickness - lift)),
        Color(0xFF7B8A90),
    )
}

/** Keeps the floor finish anchored in the same plane as the map geometry. */
private class InteriorTilePlane(private val origin: Offset, private val scale: Float) {
    fun project(point: Offset): Offset = origin + pitchMapPoint(point) * scale
    fun unproject(point: Offset): Offset = unpitchMapPoint((point - origin) / scale)
}

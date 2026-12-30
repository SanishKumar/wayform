package app.wayform

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

enum class MapViewMode { DEPTH, PLAN }

private val MapInk = Color(0xFF101116)
private val RouteLime = Color(0xFFCBFF78)
private val MapText = Color(0xFFDBE4DA)
private val OutdoorPassages = setOf("corridor", "entrance")
private const val PitchCos = .9396926f
private const val PitchSin = .34202015f
private const val VerticalScale = .76f

internal fun pitchMapPoint(point: Offset) = Offset(
    PitchCos * point.x - PitchSin * point.y,
    VerticalScale * (PitchSin * point.x + PitchCos * point.y),
)

internal fun unpitchMapPoint(point: Offset): Offset {
    val depth = point.y / VerticalScale
    return Offset(PitchCos * point.x + PitchSin * depth, -PitchSin * point.x + PitchCos * depth)
}

private fun JSONArray.mapPoint() = Offset(getDouble(0).toFloat(), getDouble(1).toFloat())

private fun JSONArray.points() = (0 until length()).map { getJSONArray(it).mapPoint() }

private data class MapArea(val name: String, val kind: String, val points: List<Offset>, val id: String = "")
private data class SiteBuilding(val name: String, val storeys: Int, val footprint: List<Offset>)
private data class SiteFeature(val kind: String, val position: Offset)
private data class MapNode(val id: String, val floor: String, val point: Offset)
private data class MapMarker(val point: Offset, val caption: String, val isDestination: Boolean)
private data class MapWall(
    val from: Offset,
    val to: Offset,
    val interior: Boolean,
    val startCap: Boolean,
    val endCap: Boolean,
)
private data class MapThreshold(val portal: VenuePortal, val from: Offset, val to: Offset)
private data class WallOpening(val portal: VenuePortal, val span: ClosedFloatingPointRange<Float>)
private data class RoomStructure(val walls: List<MapWall>, val thresholds: List<MapThreshold>)

internal fun mapPolygon(points: List<Offset>) = Path().apply {
    moveTo(points.first().x, points.first().y)
    points.drop(1).forEach { lineTo(it.x, it.y) }
    close()
}

private fun roomLabel(name: String, paint: Paint, width: Float): List<String> {
    val lines = mutableListOf<String>()
    var line = ""
    for (word in name.split(' ')) {
        if (paint.measureText(word) > width) return emptyList()
        val next = if (line.isEmpty()) word else "$line $word"
        if (paint.measureText(next) <= width) line = next
        else {
            lines.add(line)
            line = word
        }
    }
    if (line.isNotEmpty()) lines.add(line)
    return lines
}

private fun List<Offset>.containsPoint(point: Offset): Boolean {
    var inside = false
    var previous = last()
    for (next in this) {
        if ((next.y > point.y) != (previous.y > point.y)) {
            val x = next.x + (point.y - next.y) * (previous.x - next.x) / (previous.y - next.y)
            if (point.x < x) inside = !inside
        }
        previous = next
    }
    return inside
}

private fun roomStructure(area: MapArea, portals: List<VenuePortal>): RoomStructure {
    val clockwise = clockwiseOnMap(area.points)
    val walls = mutableListOf<MapWall>()
    val thresholds = mutableListOf<MapThreshold>()
    area.points.forEachIndexed { index, from ->
        val to = area.points[(index + 1) % area.points.size]
        val edge = to - from
        val length = edge.getDistance()
        if (length == 0f) return@forEachIndexed
        val openings = portals.mapNotNull { portal ->
            val delta = Offset(portal.x, portal.y) - from
            val t = (delta.x * edge.x + delta.y * edge.y) / (length * length)
            val across = (delta - edge * t).getDistance()
            if (t !in 0f..1f || across > .12f) return@mapNotNull null
            val halfWidth = portal.width / (2 * length)
            WallOpening(portal, (t - halfWidth).coerceAtLeast(0f)..(t + halfWidth).coerceAtMost(1f))
        }.sortedBy { it.span.start }
        val viewX = edge.x * PitchCos - edge.y * PitchSin
        val interior = if (clockwise) viewX > 0f else viewX < 0f
        var previous = 0f
        for ((portal, opening) in openings) {
            val start = from + edge * opening.start
            val end = from + edge * opening.endInclusive
            thresholds += MapThreshold(portal, start, end)
            if (opening.start > previous) {
                walls += MapWall(from + edge * previous, start, interior, previous > 0f, true)
            }
            previous = maxOf(previous, opening.endInclusive)
        }
        if (previous < 1f) walls += MapWall(from + edge * previous, to, interior, previous > 0f, false)
    }
    return RoomStructure(walls, thresholds)
}

@Composable
fun VenueMap(
    catalog: VenueCatalog,
    route: JSONObject?,
    floorId: String,
    modifier: Modifier = Modifier,
    mode: MapViewMode = MapViewMode.DEPTH,
    gesturesEnabled: Boolean = true,
    stepNodeId: String? = null,
    framing: PaddingValues = PaddingValues(),
    focusRoute: Boolean = false,
) {
    val layoutDirection = LocalLayoutDirection.current
    val frameLeft = framing.calculateLeftPadding(layoutDirection)
    val frameTop = framing.calculateTopPadding()
    val frameRight = framing.calculateRightPadding(layoutDirection)
    val frameBottom = framing.calculateBottomPadding()
    val floors = remember(catalog) { catalog.raw.getJSONArray("floors").objects() }
    val floor = remember(floors, floorId) { floors.first { it.getString("id") == floorId } }
    val floorNames = remember(floors) { floors.associate { it.getString("id") to it.getString("name").substringBefore(" · ") } }
    val outline = remember(floor) { floor.getJSONArray("outline").points() }
    val spaces = remember(catalog, floorId) {
        catalog.raw.getJSONArray("spaces").objects().filter { it.getString("floorId") == floorId }.map {
            MapArea(it.getString("name"), it.getString("type"), it.getJSONArray("polygon").points(), it.getString("id"))
        }
    }
    val site = remember(catalog, floorId) { catalog.raw.optJSONObject("site")?.takeIf { it.getString("floorId") == floorId } }
    val grounds = remember(site) {
        site?.getJSONArray("grounds")?.objects().orEmpty().map {
            MapArea("", it.getString("kind"), it.getJSONArray("polygon").points())
        }
    }
    val buildings = remember(site) {
        site?.getJSONArray("buildings")?.objects().orEmpty().map {
            SiteBuilding(it.getString("name"), it.getInt("storeys"), it.getJSONArray("footprint").points())
        }
    }
    val features = remember(site) {
        site?.getJSONArray("features")?.objects().orEmpty().map {
            SiteFeature(it.getString("kind"), it.getJSONArray("position").mapPoint())
        }
    }
    val indoorRooms = remember(spaces, site, buildings) {
        spaces.filter { area ->
            site == null || buildings.any { building ->
                building.footprint.containsPoint(area.points.fold(Offset.Zero, Offset::plus) / area.points.size.toFloat())
            }
        }.toSet()
    }
    val interior = remember(indoorRooms, catalog.portals, floorId) {
        val portals = catalog.portals.filter { it.floorId == floorId }
        val structures = indoorRooms.filter { it.kind != "corridor" }.map { room ->
            roomStructure(room, portals.filter { room.id in it.rooms })
        }
        RoomStructure(structures.flatMap { it.walls }, structures.flatMap { it.thresholds }.distinctBy { it.portal })
    }
    val nodes = remember(route) {
        route?.optJSONArray("path")?.objects().orEmpty().map { node ->
            MapNode(node.optString("id"), node.getString("floor"), Offset(node.getDouble("x").toFloat(), node.getDouble("y").toFloat()))
        }
    }
    val segments = remember(nodes, floorId) {
        nodes.zipWithNext().filter { (from, to) -> from.floor == floorId && to.floor == floorId }
    }
    val markers = remember(nodes, floorId, floorNames) {
        nodes.mapIndexedNotNull { index, node ->
            if (node.floor != floorId) return@mapIndexedNotNull null
            val next = nodes.getOrNull(index + 1)
            val caption = when {
                index == nodes.lastIndex -> "Destination"
                index == 0 -> "Start"
                next != null && next.floor != floorId -> "To ${floorNames[next.floor] ?: "next floor"}"
                else -> return@mapIndexedNotNull null
            }
            MapMarker(node.point, caption, index == nodes.lastIndex)
        }
    }
    val stepPoint = remember(nodes, floorId, stepNodeId) {
        stepNodeId?.let { id -> nodes.firstOrNull { it.id == id && it.floor == floorId }?.point }
    }
    val lineWidth = remember(route) {
        val clearance = route?.optJSONObject("displayClearance")
        clearance?.takeIf {
            it.optString("status") == "checked" && it.optBoolean("centerlineValid") && it.getJSONArray("issues").length() == 0
        }?.getDouble("widthMeters")?.toFloat()
    }

    val pitched = mode == MapViewMode.DEPTH
    val campusOverview = pitched && !gesturesEnabled && buildings.isNotEmpty()
    fun plane(point: Offset): Offset = if (pitched) pitchMapPoint(point) else point

    val bounds = remember(outline, spaces, grounds, buildings, pitched) {
        val points = (outline + spaces.flatMap { it.points } + grounds.flatMap { it.points } + buildings.flatMap { it.footprint }).map { plane(it) }
        Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    }
    val cameraBounds = remember(bounds, nodes, floorId, pitched, focusRoute) {
        val routePoints = nodes.filter { it.floor == floorId }.map { plane(it.point) }
        if (!focusRoute || routePoints.size < 2) bounds
        else {
            val routeBox = Rect(routePoints.minOf { it.x }, routePoints.minOf { it.y },
                routePoints.maxOf { it.x }, routePoints.maxOf { it.y })
            val width = (routeBox.width + bounds.width * .24f).coerceIn(bounds.width * .54f, bounds.width)
            val height = (routeBox.height + bounds.height * .28f).coerceIn(bounds.height * .62f, bounds.height)
            Rect(routeBox.center.x - width / 2, routeBox.center.y - height / 2,
                routeBox.center.x + width / 2, routeBox.center.y + height / 2)
        }
    }
    val sectionDepth = floor.optDouble("clearHeight", 3.0).toFloat().coerceIn(2.2f, 6f)
    val labelPaint = remember {
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
    }
    val bubblePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    var zoom by remember(catalog.hash, floorId, mode) { mutableFloatStateOf(1f) }
    var pan by remember(catalog.hash, floorId, mode) { mutableStateOf(Offset.Zero) }

    fun reset() {
        zoom = 1f
        pan = Offset.Zero
    }
    val gestures = if (gesturesEnabled) Modifier.pointerInput(catalog.hash, floorId, mode, framing) {
        awaitEachGesture {
            awaitFirstDown()
            do {
                val event = awaitPointerEvent()
                if (event.changes.any { it.isConsumed }) break
                if (event.changes.count { it.pressed } >= 2 || zoom > 1f) {
                    val nextZoom = (zoom * event.calculateZoom()).coerceIn(1f, 6f)
                    val center = Offset(
                        (size.width + frameLeft.toPx() - frameRight.toPx()) / 2f,
                        (size.height + frameTop.toPx() - frameBottom.toPx()) / 2f,
                    )
                    val centroid = event.calculateCentroid(useCurrent = false)
                    if (centroid != Offset.Unspecified) {
                        val anchored = centroid - center + (pan + center - centroid) * (nextZoom / zoom)
                        val position = anchored + event.calculatePan()
                        pan = if (nextZoom == 1f) Offset.Zero else Offset(
                            position.x.coerceIn(-size.width * nextZoom / 2f, size.width * nextZoom / 2f),
                            position.y.coerceIn(-size.height * nextZoom / 2f, size.height * nextZoom / 2f)
                        )
                    }
                    zoom = nextZoom
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    } else Modifier

    Box(modifier.fillMaxWidth().height(270.dp).clipToBounds()) {
        Canvas(Modifier.matchParentSize().then(gestures).semantics {
            contentDescription = if (gesturesEnabled) "Map of ${floor.getString("name")}. Pinch to zoom."
            else "Map of ${floor.getString("name")}."
            if (gesturesEnabled) customActions = buildList {
                if (zoom < 6f) add(CustomAccessibilityAction("Zoom in") { zoom = (zoom * 1.5f).coerceAtMost(6f); true })
                if (zoom > 1f) add(CustomAccessibilityAction("Zoom out") {
                    zoom = (zoom / 1.5f).coerceAtLeast(1f)
                    if (zoom == 1f) pan = Offset.Zero
                    true
                })
            }
        }) {
            val frameWidth = (size.width - (frameLeft + frameRight + 28.dp).toPx()).coerceAtLeast(1f)
            val frameHeight = (size.height - (frameTop + frameBottom + 32.dp).toPx()).coerceAtLeast(1f)
            val frameCenter = center + Offset((frameLeft - frameRight).toPx() / 2f, (frameTop - frameBottom).toPx() / 2f)
            val scale = min(frameWidth / cameraBounds.width.coerceAtLeast(1f), frameHeight / cameraBounds.height.coerceAtLeast(1f)) * zoom
            val offset = frameCenter + pan - cameraBounds.center * scale
            fun project(p: Offset, height: Float = 0f) = offset + plane(p) * scale - Offset(0f, height * scale)
            fun projected(points: List<Offset>, height: Float = 0f) = points.map { project(it, height) }
            val floorPoints = projected(outline)
            val floorShape = mapPolygon(floorPoints)
            val backdropRadius = size.minDimension * 1.12f

            drawRect(Brush.radialGradient(
                colors = if (site == null) listOf(Color(0xFF292E36), Color(0xFF191C24), MapInk)
                    else CampusBackdrop,
                center = frameCenter,
                radius = backdropRadius
            ))
            if (site != null) {
                drawCampusGround("lawn", floorPoints, scale, detailed = pitched)
                grounds.forEach { ground ->
                    drawCampusGround(ground.kind, projected(ground.points), scale, detailed = pitched)
                }
                spaces.filter { it !in indoorRooms && it.kind in OutdoorPassages }.forEach { space ->
                    drawCampusGround("paving", projected(space.points), scale, detailed = pitched)
                }
            } else {
                if (pitched) {
                    val offsetShadow = Offset(3.dp.toPx(), 5.dp.toPx())
                    drawPath(mapPolygon(floorPoints.map { it + offsetShadow }), Color(0x830A1016))
                }
                drawPath(floorShape, Color(0xFF353E43))
            }

            buildings.sortedBy { building -> building.footprint.map(::plane).maxOf { it.y } }.forEach { building ->
                val points = projected(building.footprint)
                val hasRooms = indoorRooms.any { room ->
                    building.footprint.containsPoint(room.points.fold(Offset.Zero, Offset::plus) / room.points.size.toFloat())
                }
                if (pitched && (campusOverview || !hasRooms)) {
                    drawBuildingExterior(points, building.storeys, scale)
                } else {
                    val footprint = mapPolygon(points)
                    drawPath(footprint, Color(0xFF546058))
                    drawPath(footprint, Color(0xFF819084), style = Stroke(.65.dp.toPx()))
                }
            }

            val screenRooms = spaces.asSequence()
                .filter { it !in indoorRooms || !campusOverview }
                .map { it to projected(it.points) }
                .toList()
            if (!campusOverview) {
                val tileOrigin = project(Offset.Zero)
                screenRooms.forEach { (space, points) ->
                    if (space in indoorRooms) drawInteriorFloor(space.kind, points, scale, pitched, tileOrigin = tileOrigin)
                }
                if (pitched) interior.thresholds.forEach { threshold ->
                    drawDoorThreshold(project(threshold.from), project(threshold.to), scale)
                }
                val orderedWalls = if (pitched) interior.walls.sortedBy { plane((it.from + it.to) / 2f).y } else interior.walls
                orderedWalls.forEach { wall ->
                    val height = if (wall.interior) .57f else .19f
                    val rise = if (pitched) min(sectionDepth * scale * height, 21.dp.toPx()) else 0f
                    drawInteriorWall(project(wall.from), project(wall.to), rise, wall.interior, scale, wall.startCap, wall.endCap)
                }
            }

            features.sortedBy { plane(it.position).y }.forEach { feature ->
                drawCampusProp(feature.kind, feature.position, project(feature.position), scale, pitched)
            }
            if (campusOverview) fadeCampusBoundary(floorPoints, frameCenter, backdropRadius, scale)

            val labels = mutableListOf<Rect>()
            val markerPoints = markers.map { project(it.point) }
            val segmentPoints = segments.map { (from, to) -> project(from.point) to project(to.point) }
            labelPaint.textSize = (if (gesturesEnabled) 10.sp else 9.sp).toPx()
            labelPaint.color = MapText.toArgb()
            val view = Rect(frameLeft.toPx(), frameTop.toPx(),
                (size.width - frameRight.toPx()).coerceAtLeast(frameLeft.toPx()),
                (size.height - frameBottom.toPx()).coerceAtLeast(frameTop.toPx()))
            screenRooms.filter { (area, _) ->
                area.kind !in setOf("corridor", "restricted") && (gesturesEnabled || area.kind in setOf("entrance", "lobby"))
            }.forEach { (area, points) ->
                val shapeBounds = mapPolygon(points).getBounds()
                val lines = roomLabel(area.name, labelPaint, shapeBounds.width - 10.dp.toPx())
                val lineHeight = labelPaint.descent() - labelPaint.ascent()
                if (lines.isEmpty() || lines.size * lineHeight > shapeBounds.height - 4.dp.toPx()) return@forEach
                val labelBounds = Rect(
                    center = shapeBounds.center,
                    radius = lines.maxOf { labelPaint.measureText(it) } / 2f
                ).let { Rect(it.left, shapeBounds.center.y - lines.size * lineHeight / 2, it.right, shapeBounds.center.y + lines.size * lineHeight / 2) }
                if (view.overlaps(labelBounds) &&
                    listOf(labelBounds.topLeft, labelBounds.topRight, labelBounds.bottomLeft, labelBounds.bottomRight).all(points::containsPoint) &&
                    markers.none { labelBounds.inflate(22.dp.toPx()).contains(project(it.point)) } &&
                    segmentPoints.none { (from, to) -> lineIntersectsRect(from, to, labelBounds.inflate(3.dp.toPx())) } &&
                    labels.none { it.overlaps(labelBounds) }
                ) {
                    labels.add(labelBounds)
                    drawIntoCanvas { canvas ->
                        lines.forEachIndexed { index, line ->
                            canvas.nativeCanvas.drawText(line, labelBounds.center.x, labelBounds.top + index * lineHeight - labelPaint.ascent(), labelPaint)
                        }
                    }
                }
            }
            if (!gesturesEnabled && buildings.isNotEmpty()) {
                labelPaint.textSize = 10.sp.toPx()
                buildings.forEach { building ->
                    val roof = if (campusOverview) building.storeys.coerceIn(1, 40) * 3.2f else 0f
                    val p = mapPolygon(projected(building.footprint, roof)).getBounds().center
                    val width = labelPaint.measureText(building.name) / 2f + 6.dp.toPx()
                    val h = 10.dp.toPx()
                    val position = Rect(p.x - width, p.y - h, p.x + width, p.y + h)
                    drawMapCaption(position, building.name, MapInk.copy(alpha = .93f), MapText, labelPaint, bubblePaint)
                }
            }

            if (lineWidth != null) {
                // A pitched view compresses one axis. Use a lower bound of its
                // stretch so the stroke still fits in the checked display envelope.
                val stroke = (lineWidth * scale * if (pitched) VerticalScale else 1f).coerceAtMost(9.dp.toPx())
                segmentPoints.forEach { (from, to) ->
                    drawLine(Color(0xFF293B24), from, to, strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(RouteLime, from, to, strokeWidth = stroke * .76f, cap = StrokeCap.Round)
                }
            }
            stepPoint?.let { point ->
                val position = project(point)
                drawCircle(RouteLime.copy(alpha = .21f), 12.dp.toPx(), position)
                drawCircle(RouteLime, 8.dp.toPx(), position, style = Stroke(1.6.dp.toPx()))
            }
            markers.forEachIndexed { index, marker ->
                val point = markerPoints[index]
                if (!view.contains(point)) return@forEachIndexed
                val dot = if (marker.isDestination) Color(0xFFF6E6BE) else RouteLime
                drawCircle(MapInk, 6.3.dp.toPx(), point)
                drawCircle(dot, 4.4.dp.toPx(), point)

                labelPaint.textSize = 11.sp.toPx()
                val text = TextUtils.ellipsize(marker.caption, labelPaint, size.width * .42f, TextUtils.TruncateAt.END).toString()
                val half = labelPaint.measureText(text) / 2 + 8.dp.toPx()
                val h = labelPaint.descent() - labelPaint.ascent() + 6.dp.toPx()
                val gap = 9.dp.toPx()
                val horizontalPadding = 3.dp.toPx()
                val labelLeft = view.left + half + horizontalPadding
                val x = point.x.coerceIn(labelLeft, (view.right - half - horizontalPadding).coerceAtLeast(labelLeft))
                fun at(top: Float) = Rect(x - half, top, x + half, top + h)
                val candidates = listOf(at(point.y - h - gap), at(point.y + gap))
                val position = candidates.firstOrNull { bounds ->
                    bounds.top >= view.top && bounds.bottom <= view.bottom &&
                        labels.none(bounds::overlaps) && markerPoints.none { bounds.inflate(5.dp.toPx()).contains(it) }
                } ?: candidates.firstOrNull { it.top >= view.top && it.bottom <= view.bottom }
                if (position != null) {
                    labels.add(position)
                    drawMapCaption(position, text, dot, MapInk, labelPaint, bubblePaint)
                }
            }
        }

        if (gesturesEnabled && (zoom != 1f || pan != Offset.Zero)) {
            FilledTonalButton(onClick = ::reset, modifier = Modifier.align(Alignment.BottomEnd)
                .padding(bottom = frameBottom + 8.dp, end = framing.calculateEndPadding(layoutDirection) + 8.dp)) {
                Text("Reset map")
            }
        }
    }
}

private fun DrawScope.drawMapCaption(
    rect: Rect,
    text: String,
    background: Color,
    foreground: Color,
    labelPaint: TextPaint,
    bubblePaint: Paint
) {
    bubblePaint.color = background.toArgb()
    labelPaint.color = foreground.toArgb()
    val radius = min(rect.height / 2f, 12.dp.toPx())
    val baseline = rect.center.y - (labelPaint.ascent() + labelPaint.descent()) / 2
    drawIntoCanvas {
        it.nativeCanvas.drawRoundRect(RectF(rect.left, rect.top, rect.right, rect.bottom), radius, radius, bubblePaint)
        it.nativeCanvas.drawText(text, rect.center.x, baseline, labelPaint)
    }
}

private fun lineIntersectsRect(a: Offset, b: Offset, rect: Rect): Boolean {
    // Test the part of the segment spanning the label's x range.
    val left = if (a.x <= b.x) a else b
    val right = if (a.x <= b.x) b else a
    if (left.x > rect.right || right.x < rect.left) return false
    if (left.x == right.x) return maxOf(left.y, right.y) >= rect.top && minOf(left.y, right.y) <= rect.bottom
    val slope = (right.y - left.y) / (right.x - left.x)
    val y1 = left.y + (maxOf(rect.left, left.x) - left.x) * slope
    val y2 = left.y + (minOf(rect.right, right.x) - left.x) * slope
    return maxOf(y1, y2) >= rect.top && minOf(y1, y2) <= rect.bottom
}

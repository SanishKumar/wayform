package app.wayform

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class MapProjectionTest {
    @Test
    fun cutawayProjectionKeepsFloorDetailRegisteredWithVenueCoordinates() {
        val surveyPoints = listOf(Offset.Zero, Offset(210f, 150f), Offset(12.7f, 103.2f), Offset(-4f, 38f))
        for (point in surveyPoints) {
            val recovered = unpitchMapPoint(pitchMapPoint(point))
            assertEquals(point.x, recovered.x, .0001f)
            assertEquals(point.y, recovered.y, .0001f)
        }
    }
}

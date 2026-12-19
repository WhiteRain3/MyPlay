package net.prototux.aare.ui.car.myplay

import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection
import androidx.compose.ui.graphics.asImageBitmap
import net.prototux.aare.host.NavTextCheck
import net.prototux.aare.ui.car.myplay.orbit.OrbitSkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** MyPlay (lanes on ORBIT): what is drawn from a maps app's lanes, and what is logged. */
@RunWith(RobolectricTestRunner::class)
class LaneHintsTest {
    private fun lane(vararg dirs: Pair<Int, Boolean>) = Lane.Builder().apply { dirs.forEach { (s, r) -> addDirection(LaneDirection.create(s, r)) } }.build()

    @Test fun theRecommendedDirectionIsDrawnElseTheFirst() {
        val hints = LaneHints.from(listOf(
            lane(LaneDirection.SHAPE_NORMAL_LEFT to false),
            lane(LaneDirection.SHAPE_STRAIGHT to false, LaneDirection.SHAPE_SLIGHT_RIGHT to true),
            lane(LaneDirection.SHAPE_NORMAL_RIGHT to false),
        ))
        assertEquals(listOf(
            LaneHint(LaneDirection.SHAPE_NORMAL_LEFT, false),
            LaneHint(LaneDirection.SHAPE_SLIGHT_RIGHT, true),
            LaneHint(LaneDirection.SHAPE_NORMAL_RIGHT, false),
        ), hints)
    }

    @Test fun nothingWithoutLanesOrWithoutOneToTake() {
        assertTrue(LaneHints.from(null).isEmpty())
        assertTrue(LaneHints.from(emptyList()).isEmpty())
        assertTrue(LaneHints.from(listOf(lane(LaneDirection.SHAPE_STRAIGHT to false))).isEmpty())
        assertTrue(LaneHints.from(List(LaneHints.MAX + 1) { lane(LaneDirection.SHAPE_STRAIGHT to true) }).isEmpty())
    }

    /** LN-1: the turn card's lanes first (what the app draws for the driver), the trip's only without them. */
    @Test fun theTurnCardsLanesFirst() {
        val trip = LaneSet(listOf(LaneHint(LaneDirection.SHAPE_NORMAL_RIGHT, true)))
        val card = LaneSet(listOf(LaneHint(LaneDirection.SHAPE_NORMAL_LEFT, true)))
        assertEquals(card, LaneHints.pick(trip, card))
        assertEquals(trip, LaneHints.pick(trip, LaneSet.NONE))
        val picture = LaneSet(image = android.graphics.Bitmap.createBitmap(8, 2, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap())
        assertEquals("a card with only a picture still wins", picture, LaneHints.pick(trip, picture))
    }

    /** LN-1: the table: every shape has its own arrow; unknown and new ones have none (a neutral lane). */
    @Test fun everyShapeHasItsOwnArrowAndUnknownNone() {
        val shapes = listOf(
            LaneDirection.SHAPE_STRAIGHT, LaneDirection.SHAPE_SLIGHT_LEFT, LaneDirection.SHAPE_SLIGHT_RIGHT,
            LaneDirection.SHAPE_NORMAL_LEFT, LaneDirection.SHAPE_NORMAL_RIGHT, LaneDirection.SHAPE_SHARP_LEFT,
            LaneDirection.SHAPE_SHARP_RIGHT, LaneDirection.SHAPE_U_TURN_LEFT, LaneDirection.SHAPE_U_TURN_RIGHT,
        )
        val vectors = shapes.map { net.prototux.aare.host.templates.laneVector(it) }
        assertTrue(vectors.all { it != null })
        assertEquals("nine shapes, nine different arrows", shapes.size, vectors.map { it!!.name }.toSet().size)
        assertEquals("Rounded.TurnLeft", net.prototux.aare.host.templates.laneVector(LaneDirection.SHAPE_NORMAL_LEFT)!!.name)
        assertEquals("Rounded.TurnRight", net.prototux.aare.host.templates.laneVector(LaneDirection.SHAPE_NORMAL_RIGHT)!!.name)
        assertEquals("Rounded.Straight", net.prototux.aare.host.templates.laneVector(LaneDirection.SHAPE_STRAIGHT)!!.name)
        for (s in listOf(LaneDirection.SHAPE_UNKNOWN, 0, 11, 99, -1)) {
            assertEquals("shape $s", null, net.prototux.aare.host.templates.laneVector(s))
            assertTrue(!LaneHints.known(s))
        }
        assertTrue(shapes.all(LaneHints::known))
    }

    /** LN-1: each direction, recommended or not, keeps its own shape and its own place, in order. */
    @Test fun eachLaneKeepsItsShapeHighlightAndPlace() {
        val table = listOf(
            LaneDirection.SHAPE_U_TURN_LEFT to false, LaneDirection.SHAPE_SHARP_LEFT to false, LaneDirection.SHAPE_NORMAL_LEFT to true,
            LaneDirection.SHAPE_SLIGHT_LEFT to true, LaneDirection.SHAPE_STRAIGHT to false, LaneDirection.SHAPE_SLIGHT_RIGHT to false,
            LaneDirection.SHAPE_NORMAL_RIGHT to false, LaneDirection.SHAPE_SHARP_RIGHT to false,
        )
        assertEquals(table.map { (s, r) -> LaneHint(s, r) }, LaneHints.from(table.map { lane(it) }))
        // A lane that goes two ways shows the way recommended, wherever it is listed.
        assertEquals(LaneHint(LaneDirection.SHAPE_STRAIGHT, true),
            LaneHints.from(listOf(lane(LaneDirection.SHAPE_NORMAL_RIGHT to false, LaneDirection.SHAPE_STRAIGHT to true)))[0])
        // A lane with no direction at all is a neutral (unknown) lane, not an arrow.
        assertEquals(LaneHint(LaneDirection.SHAPE_UNKNOWN, false),
            LaneHints.from(listOf(Lane.Builder().build(), lane(LaneDirection.SHAPE_STRAIGHT to true)))[0])
    }

    /** LN-1: the log line: the raw shapes, "*" on the recommended, and whether a picture came; nothing else. */
    @Test fun theLogLineIsTheRawValues() {
        val step = androidx.car.app.navigation.model.Step.Builder("Turn right onto Main Street")
            .addLane(lane(LaneDirection.SHAPE_NORMAL_LEFT to false))
            .addLane(lane(LaneDirection.SHAPE_STRAIGHT to true, LaneDirection.SHAPE_NORMAL_RIGHT to false))
            .setRoad("Main Street").build()
        val line = LaneHints.describe(step)!!
        assertEquals("2 lanes [5] [2*,6], no picture", line)
        assertTrue("no road", !line.contains("Main"))
        assertEquals(null, LaneHints.describe(androidx.car.app.navigation.model.Step.Builder("Go").build()))
    }

    /** LN-1 (the dispatcher): full-size arrows up to six lanes, smaller only beyond; always inside the strip. */
    @Test fun theArrowsAreFullSizeUpToSixLanesAndAlwaysFit() {
        for (n in 1..LaneHints.MAX) {
            val total = OrbitSkin.laneArrowSize(n).value * n + OrbitSkin.LANE_GAP.value * (n - 1) + OrbitSkin.LANES_PAD.value * 2
            assertTrue("$n lanes: $total", total <= OrbitSkin.LANES_WIDTH.value + 0.5f)
            if (n <= OrbitSkin.LANES_FULL) assertEquals(OrbitSkin.LANE_ARROW.value, OrbitSkin.laneArrowSize(n).value)
            else assertTrue(OrbitSkin.laneArrowSize(n) < OrbitSkin.LANE_ARROW)
        }
    }

    @Test fun theLogSaysCountsOnly() {
        assertEquals("nav lanes com.waze trip: 4 lanes, 2 to take, image yes", NavTextCheck.laneLine("com.waze", "trip", 4, 2, true))
    }
}

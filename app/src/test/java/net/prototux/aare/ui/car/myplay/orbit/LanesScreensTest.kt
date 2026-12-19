package net.prototux.aare.ui.car.myplay.orbit

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.graphics.drawable.IconCompat
import java.io.File
import java.util.TimeZone
import net.prototux.aare.host.templates.NEUTRAL_LANE_TAG
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.PadWalkStates
import net.prototux.aare.ui.car.myplay.ENGINE_TAG
import net.prototux.aare.ui.car.myplay.EngineSources
import net.prototux.aare.ui.car.myplay.LocalEngineSources
import net.prototux.aare.ui.theme.CarTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * LN-1 (the owner: "always the same right arrow"): ORBIT's lanes for several real lane sets, each
 * lane its own arrow in its own place, the ones to take highlighted, an unknown one neutral, and
 * the app's own lanes picture drawn as it is. Pictures: build/reports/myplay-screens/lanes-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LanesScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun lane(vararg dirs: Pair<Int, Boolean>) = Lane.Builder().apply { dirs.forEach { (s, r) -> addDirection(LaneDirection.create(s, r)) } }.build()

    private fun estimate(meters: Double, seconds: Long) = TravelEstimate.Builder(
        Distance.create(meters, Distance.UNIT_METERS),
        DateTimeWithZone.create(1_700_000_000_000L + seconds * 1000, TimeZone.getTimeZone("UTC")),
    ).setRemainingTimeSeconds(seconds).build()

    private fun show(maneuver: Int, lanes: List<Lane>, image: CarIcon? = null): CarUiState {
        val step = Step.Builder("Turn").setRoad("Hauptstraße").setManeuver(Maneuver.Builder(maneuver).build())
            .apply { lanes.forEach { addLane(it) }; image?.let { setLanesImage(it) } }.build()
        val trip = Trip.Builder().addStep(step, estimate(350.0, 40))
            .addDestination(Destination.Builder().setName("Home").build(), estimate(9_400.0, 1_080)).build()
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
            enginePreview = true; night = true; this.trip = trip
        }
        rule.setContent {
            CarTheme(night = state.night, theme = state.theme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                CompositionLocalProvider(LocalEngineSources provides remember(state) { EngineSources.of(state, PadWalkStates.NoActions, context) }) {
                    CarShell(state, PadWalkStates.NoActions, appContent = { _, m -> Box(m.background(Color.DarkGray)) },
                        navMap = { _, m -> Box(m.background(Color(0xFF0B1318))) })
                }
            }
        }
        rule.waitForIdle()
        return state
    }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(1_000)
        val bmp = rule.onNodeWithTag(ENGINE_TAG).captureToImage().asAndroidBitmap()
        // Just the turn's corner, where the lanes are.
        val crop = Bitmap.createBitmap(bmp, 0, 0, 560, 260)
        val dir = File("build/reports/myplay-screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The lanes drawn: each one's tag says its place and whether it is to be taken. */
    private fun drawn(n: Int): List<Boolean> = (0 until n).map { i ->
        val take = rule.onAllNodes(hasTestTag(OrbitSkin.laneTag(i, true)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        val other = rule.onAllNodes(hasTestTag(OrbitSkin.laneTag(i, false)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        assertTrue("lane $i drawn", take || other)
        take
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aLeftTurnShowsLeftArrowsInTheLeftLanes() {
        show(Maneuver.TYPE_TURN_NORMAL_LEFT, listOf(
            lane(LaneDirection.SHAPE_NORMAL_LEFT to true),
            lane(LaneDirection.SHAPE_NORMAL_LEFT to true, LaneDirection.SHAPE_STRAIGHT to false),
            lane(LaneDirection.SHAPE_STRAIGHT to false),
            lane(LaneDirection.SHAPE_NORMAL_RIGHT to false),
        ))
        assertEquals(listOf(true, true, false, false), drawn(4))
        shot("lanes-left-turn")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun everyShapeInOneSet() {
        show(Maneuver.TYPE_STRAIGHT, listOf(
            lane(LaneDirection.SHAPE_U_TURN_LEFT to false), lane(LaneDirection.SHAPE_SHARP_LEFT to false),
            lane(LaneDirection.SHAPE_SLIGHT_LEFT to false), lane(LaneDirection.SHAPE_STRAIGHT to true),
            lane(LaneDirection.SHAPE_SLIGHT_RIGHT to false), lane(LaneDirection.SHAPE_SHARP_RIGHT to false),
            lane(LaneDirection.SHAPE_U_TURN_RIGHT to false),
        ))
        assertEquals(listOf(false, false, false, true, false, false, false), drawn(7))
        shot("lanes-every-shape")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun anUnknownShapeIsANeutralLaneNotAnArrow() {
        show(Maneuver.TYPE_KEEP_RIGHT, listOf(
            lane(LaneDirection.SHAPE_UNKNOWN to false),
            lane(LaneDirection.SHAPE_SLIGHT_RIGHT to true),
            lane(LaneDirection.SHAPE_SLIGHT_RIGHT to true),
        ))
        assertEquals(listOf(false, true, true), drawn(3))
        assertEquals(1, rule.onAllNodes(hasTestTag(NEUTRAL_LANE_TAG), useUnmergedTree = true).fetchSemanticsNodes().size)
        shot("lanes-unknown-neutral")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theAppsOwnLanesPictureIsDrawnAsItIs() {
        // A picture as a maps app sends one: four lanes, the right two (to take) brighter.
        val bmp = Bitmap.createBitmap(256, 64, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until 256) for (y in 0 until 64) {
                val laneX = x % 64
                val bar = laneX in 28..36 && y in 10..54
                setPixel(x, y, when {
                    bar && x >= 128 -> 0xFF6EE7A8.toInt()
                    bar -> 0xFF6B7280.toInt()
                    else -> 0x00000000
                })
            }
        }
        show(Maneuver.TYPE_TURN_NORMAL_RIGHT,
            listOf(lane(LaneDirection.SHAPE_NORMAL_RIGHT to true)),
            image = CarIcon.Builder(IconCompat.createWithBitmap(bmp)).build())
        rule.onNodeWithTag(OrbitSkin.LANES_IMAGE_TAG, useUnmergedTree = true).assertExists()
        // Its picture, not our arrows.
        assertTrue(rule.onAllNodes(hasTestTag(OrbitSkin.laneTag(0, true)), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        shot("lanes-app-picture")
    }
}

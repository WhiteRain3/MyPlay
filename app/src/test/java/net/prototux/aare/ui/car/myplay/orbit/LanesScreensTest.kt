package net.prototux.aare.ui.car.myplay.orbit

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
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

    private fun show(maneuver: Int, lanes: List<Lane>): CarUiState {
        val step = Step.Builder("Turn").setRoad("Hauptstraße").setManeuver(Maneuver.Builder(maneuver).build())
            .apply { lanes.forEach { addLane(it) } }.build()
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

    /** Six lanes: all at full size, in order. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun sixLanesAtFullSize() {
        show(Maneuver.TYPE_KEEP_RIGHT, listOf(
            lane(LaneDirection.SHAPE_NORMAL_LEFT to false), lane(LaneDirection.SHAPE_STRAIGHT to false),
            lane(LaneDirection.SHAPE_STRAIGHT to false), lane(LaneDirection.SHAPE_STRAIGHT to false, LaneDirection.SHAPE_SLIGHT_RIGHT to true),
            lane(LaneDirection.SHAPE_SLIGHT_RIGHT to true), lane(LaneDirection.SHAPE_NORMAL_RIGHT to false),
        ))
        assertEquals(listOf(false, false, false, true, true, false), drawn(6))
        val arrow = rule.onNodeWithTag(OrbitSkin.laneTag(0, false), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals("full-size arrows", OrbitSkin.LANE_ARROW.value, arrow.width, 1f)
        shot("lanes-six-full-size")
    }

    /**
     * The app's own lanes picture (the turn card loads it where the app's template host is, and
     * hands it over ready): drawn as it is, in place of our arrows, on a dark plate by day and night.
     */
    private fun picture(night: Boolean, name: String) {
        // As maps apps draw it for Android Auto's dark card: white lanes on nothing, the ones to take bolder.
        val bmp = Bitmap.createBitmap(256, 64, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until 256) for (y in 0 until 64) {
                val take = x >= 128
                val bar = x % 64 in (if (take) 26..38 else 29..35) && y in 8..56
                setPixel(x, y, if (bar) (if (take) 0xFFFFFFFF.toInt() else 0x99FFFFFF.toInt()) else 0x00000000)
            }
        }
        val turn = net.prototux.aare.ui.car.myplay.TurnSlot("350 m", "Hauptstraße", direction = net.prototux.aare.ui.car.myplay.TurnDirection.RIGHT,
            lanes = listOf(net.prototux.aare.ui.car.myplay.LaneHint(LaneDirection.SHAPE_NORMAL_RIGHT, true)),
            lanesImage = bmp.asImageBitmap())
        rule.setContent {
            CarTheme(night = night) {
                CompositionLocalProvider(net.prototux.aare.ui.car.myplay.LocalSkinTokens provides OrbitSkin.tokens(night)) {
                    Box(androidx.compose.ui.Modifier.background(if (night) Color(0xFF0B1318) else Color(0xFFDCE3E8)).testTag(ENGINE_TAG)) {
                        OrbitSkin.Turn(turn, androidx.compose.ui.Modifier.padding(40.dp))
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(OrbitSkin.LANES_IMAGE_TAG, useUnmergedTree = true).assertExists()
        // Its picture, not our arrows.
        assertTrue(rule.onAllNodes(hasTestTag(OrbitSkin.laneTag(0, true)), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        val shot = rule.onNodeWithTag(ENGINE_TAG).captureToImage().asAndroidBitmap()
        // By day too, the white lanes stand out from what is round them (the dark plate).
        val img = rule.onNodeWithTag(OrbitSkin.LANES_IMAGE_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val y = (img.top + img.height / 2).toInt()
        val lit = (img.left.toInt() until img.right.toInt()).maxOf { x -> androidx.core.graphics.ColorUtils.calculateLuminance(shot.getPixel(x, y)) }
        val plate = androidx.core.graphics.ColorUtils.calculateLuminance(shot.getPixel(img.left.toInt() + 2, img.top.toInt() + 2))
        assertTrue("lanes $lit on plate $plate", (lit + 0.05) / (plate + 0.05) >= 4.5)
        val dir = File("build/reports/myplay-screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theAppsOwnLanesPictureReadsByNight() = picture(night = true, name = "lanes-app-picture-night")

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theAppsOwnLanesPictureReadsByDay() = picture(night = false, name = "lanes-app-picture-day")

    /**
     * LN-1 follow-up (the Reviewer): a two-line road at the largest text size never touches the lanes,
     * and the turn's part (what the map is told it covers) includes the lanes' full width.
     */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aLongRoadAtTheLargestTextNeverTouchesTheLanes() {
        val turn = net.prototux.aare.ui.car.myplay.TurnSlot("350 m", "Kurfürstendamm towards Charlottenburg and the city ring road",
            direction = net.prototux.aare.ui.car.myplay.TurnDirection.RIGHT,
            lanes = List(6) { net.prototux.aare.ui.car.myplay.LaneHint(if (it >= 4) LaneDirection.SHAPE_NORMAL_RIGHT else LaneDirection.SHAPE_STRAIGHT, it >= 4) })
        rule.setContent {
            val d = androidx.compose.ui.platform.LocalDensity.current
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density,
                d.fontScale * net.prototux.aare.ui.theme.CarTextSize.LARGEST.fontScale)) {
                CarTheme(night = true) {
                    CompositionLocalProvider(net.prototux.aare.ui.car.myplay.LocalSkinTokens provides OrbitSkin.tokens(true)) {
                        Box(androidx.compose.ui.Modifier.background(Color(0xFF0B1318)).testTag(ENGINE_TAG)) {
                            // As the engine places it: at most 40 % of the screen wide (so the road wraps).
                            OrbitSkin.Turn(turn, androidx.compose.ui.Modifier.padding(40.dp).widthIn(max = 512.dp))
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        val road = rule.onNodeWithTag(OrbitSkin.TURN_ROAD_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val lanes = rule.onNodeWithTag(OrbitSkin.LANES_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("road $road, lanes $lanes", road.bottom <= lanes.top)
        val line = rule.onNodeWithTag(OrbitSkin.TURN_ROAD_TAG, useUnmergedTree = true).fetchSemanticsNode()
            .let { n -> mutableListOf<androidx.compose.ui.text.TextLayoutResult>().also { n.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.single() }
        assertEquals("the road on two lines", 2, line.lineCount)
        assertTrue("six full-size lanes reach under the text", lanes.width > 132f)
        val bmp = rule.onNodeWithTag(ENGINE_TAG).captureToImage().asAndroidBitmap()
        File(File("build/reports/myplay-screens").apply { mkdirs() }, "lanes-long-road-largest-text.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

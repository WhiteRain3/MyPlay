package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import net.prototux.aare.sub.SubState
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.NowPlaying
import net.prototux.aare.ui.car.PadWalkStates
import net.prototux.aare.ui.car.myplay.orbit.OrbitSkin
import net.prototux.aare.ui.theme.CarTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.TimeZone

/**
 * LY-2, mockups for the owner (not the build yet): ORBIT's real home, with the lyrics strip laid out
 * in the top row as proposed, [strip][bell][sub], its width the room between the turn and the glyphs.
 * Pictures in build/reports/myplay-screens/ly2/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class LyricsStripMockupTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun cover() = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
        for (x in 0 until 64) for (y in 0 until 64) {
            val d = (x - 32) * (x - 32) + (y - 42) * (y - 42)
            setPixel(x, y, if (d < 12 * 12) android.graphics.Color.rgb(240, 90, 48) else android.graphics.Color.rgb(8 + y / 6, 10 + y / 5, 28 + y / 3))
        }
    }

    private fun estimate(meters: Double, seconds: Long) = TravelEstimate.Builder(
        Distance.create(meters, Distance.UNIT_METERS), DateTimeWithZone.create(System.currentTimeMillis() + seconds * 1000, TimeZone.getDefault()),
    ).setRemainingTimeSeconds(seconds).build()

    private fun route() = Trip.Builder()
        .addStep(Step.Builder("Turn").setRoad("Hauptstraße").setManeuver(Maneuver.Builder(Maneuver.TYPE_TURN_NORMAL_RIGHT).build()).build(), estimate(350.0, 40))
        .addDestination(Destination.Builder().setName("Home").build(), estimate(9_400.0, 1_080)).build()

    /** A maps app's picture behind the home, Waze-like: a dark (or pale) map, streets and the route. */
    @androidx.compose.runtime.Composable
    private fun WazeLike(night: Boolean, modifier: Modifier) = Canvas(modifier.background(if (night) Color(0xFF1D2433) else Color(0xFFEDE8DC))) {
        val street = if (night) Color(0xFF39445A) else Color(0xFFFFFFFF)
        val block = if (night) Color(0xFF242C3D) else Color(0xFFE2DCCD)
        for (i in 0..12) drawRect(block, Offset(i * 120f - 40f, (i % 3) * 230f + 40f), androidx.compose.ui.geometry.Size(90f, 160f))
        for (i in 0..8) drawLine(street, Offset(0f, i * 95f), Offset(size.width, i * 95f + 60f), 14f)
        for (i in 0..12) drawLine(street, Offset(i * 120f, 0f), Offset(i * 120f - 80f, size.height), 10f)
        drawLine(Color(0xFF3D8BFF), Offset(size.width * 0.5f, size.height), Offset(size.width * 0.55f, size.height * 0.35f), 22f, StrokeCap.Round)
        drawLine(Color(0xFF3D8BFF), Offset(size.width * 0.55f, size.height * 0.35f), Offset(size.width * 0.85f, size.height * 0.25f), 22f, StrokeCap.Round)
    }

    private val sub = SubState(SubState.Connection.CONNECTED, true, 62, false, true, 0, false, true, emptyList(), -1)

    private fun mock(name: String, night: Boolean, glyphs: Boolean, waze: Boolean, current: String, next: String, dial: Boolean = false) {
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
            enginePreview = true; this.night = night; trip = route()
            nowPlaying = NowPlaying("music", PadWalkStates.SONG_TITLE, "The Synthwaves", cover(), playing = true,
                positionMs = 95_000, durationMs = 240_000, updatedAtMs = android.os.SystemClock.elapsedRealtime())
        }
        var stripWidth by mutableStateOf(0.dp)
        rule.setContent {
            CarTheme(night = state.night, theme = state.theme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                Box(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalEngineSources provides remember(state) { EngineSources.of(state, PadWalkStates.NoActions, context) }) {
                        CarShell(state, PadWalkStates.NoActions, appContent = { _, m -> Box(m.background(Color.DarkGray)) },
                            navMap = { _, m -> if (waze) WazeLike(night, m) else Box(m.background(if (night) Color(0xFF0B1318) else Color(0xFFDCE3E8))) })
                    }
                    // The proposed top row: [strip][bell][sub], at the glyphs' height, right edge fixed.
                    CompositionLocalProvider(LocalSkinTokens provides OrbitSkin.tokens(night)) {
                        Row(Modifier.align(Alignment.TopEnd).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                            if (stripWidth > 0.dp) LyricsStrip(HomeLyricCard(HomeLyric(current, next), cover(), "k"),
                                LyricsTheme(Color(0xFF0B1318), Color.White, Color(0xFF8F5BFF)), stripWidth, 72.dp, glass = waze, night = night,
                                modifier = Modifier.padding(top = 12.dp))
                            if (glyphs) {
                                OrbitSkin.Bell(2, false, Modifier)
                                OrbitSkin.SubGlyph(sub, 0L, false, Modifier)
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        if (dial) {
            rule.onNodeWithTag(ENGINE_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitForIdle()
        }
        // The strip's room: from the turn part's right edge to the glyphs, less the gaps; at most 560.
        val turnRight = rule.onNodeWithTag(STOP_TURN, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.right
        val glyphW = if (glyphs) 2 * (72 + 10) else 0
        stripWidth = (1280f - 16f - glyphW - turnRight - 24f).coerceIn(240f, 560f).dp
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/reports/myplay-screens/ly2").apply { mkdirs() }
        File(dir, "$name-${if (night) "night" else "day"}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val line = "Under the harbour lights we were young"
    private val next = "Every road we take is calling us home"

    @Test fun noGlyphsNight() = mock("1-no-glyphs", true, glyphs = false, waze = false, current = line, next = next)
    @Test fun alertAndSubNight() = mock("2-alert-and-sub", true, glyphs = true, waze = false, current = line, next = next)
    @Test fun overWazeNight() = mock("3-over-waze", true, glyphs = true, waze = true, current = line, next = next)
    @Test fun overTheDialNight() = mock("4-over-the-dial", true, glyphs = true, waze = true, current = line, next = next, dial = true)
    @Test fun aLongLineNight() = mock("5-long-line", true, glyphs = true, waze = true,
        current = "And the radio keeps playing our song while the city lights go down behind the bay", next = next)
    @Test fun noGlyphsDay() = mock("1-no-glyphs", false, glyphs = false, waze = false, current = line, next = next)
    @Test fun alertAndSubDay() = mock("2-alert-and-sub", false, glyphs = true, waze = false, current = line, next = next)
    @Test fun overWazeDay() = mock("3-over-waze", false, glyphs = true, waze = true, current = line, next = next)
    @Test fun overTheDialDay() = mock("4-over-the-dial", false, glyphs = true, waze = true, current = line, next = next, dial = true)
    @Test fun aLongLineDay() = mock("5-long-line", false, glyphs = true, waze = true,
        current = "And the radio keeps playing our song while the city lights go down behind the bay", next = next)
}

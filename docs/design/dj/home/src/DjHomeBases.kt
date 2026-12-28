package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import java.io.File
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection
import androidx.core.graphics.drawable.IconCompat
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import net.prototux.aare.lyrics.Lrc
import net.prototux.aare.lyrics.LyricsState
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarNotice
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.NowPlaying
import net.prototux.aare.ui.car.PadWalkStates
import net.prototux.aare.ui.theme.CarTheme
import net.prototux.aare.ui.car.myplay.orbit.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DjHomeBases {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private class Lyrics(lrc: String) : LyricsSource {
        var home by mutableStateOf(true)
        var parked by mutableStateOf(true)
        var lrc by mutableStateOf(lrc)
        override val allowed get() = parked
        override val homeOn get() = home
        @Composable override fun state(): LyricsState = LyricsState.Found(Lrc.parse(lrc), 0, "k", "lrclib")
        override fun nudge(deltaMs: Long) = Unit
    }


    private val words = "[00:12.00]Under the harbour lights we were young\n[01:30.00]Every road we take is calling us home\n[01:40.00]And the radio keeps playing our song"
    private val words2 = "[00:01.00]Glass on the water, light on the sea\n[00:10.00]Hold the horizon and wait there for me"
    private fun art(a: Int, b: Int) = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).also { m -> for (y in 0 until 300) for (x in 0 until 300) m.setPixel(x, y, if (x + y < 300) a else b) }
    /** LY-2 (the dispatcher): a busy, real-looking map behind: blocks, streets and the route, night or day. */
    @Composable
    private fun Streets(night: Boolean, modifier: androidx.compose.ui.Modifier) = androidx.compose.foundation.Canvas(
        modifier.background(if (night) Color(0xFF1D2433) else Color(0xFFEDE8DC))) {
        val street = if (night) Color(0xFF39445A) else Color(0xFFFFFFFF)
        val block = if (night) Color(0xFF242C3D) else Color(0xFFE2DCCD)
        val park = if (night) Color(0xFF1F3A2C) else Color(0xFFB9E3B0)
        for (i in 0..12) drawRect(if (i % 4 == 1) park else block, androidx.compose.ui.geometry.Offset(i * 120f - 40f, (i % 3) * 230f + 40f), androidx.compose.ui.geometry.Size(90f, 160f))
        for (i in 0..8) drawLine(street, androidx.compose.ui.geometry.Offset(0f, i * 95f), androidx.compose.ui.geometry.Offset(size.width, i * 95f + 60f), 14f)
        for (i in 0..12) drawLine(street, androidx.compose.ui.geometry.Offset(i * 120f, 0f), androidx.compose.ui.geometry.Offset(i * 120f - 80f, size.height), 10f)
        drawLine(Color(0xFF3D8BFF), androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height), androidx.compose.ui.geometry.Offset(size.width * 0.55f, size.height * 0.1f), 22f, androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(Color(0xFF3D8BFF), androidx.compose.ui.geometry.Offset(size.width * 0.55f, size.height * 0.1f), androidx.compose.ui.geometry.Offset(size.width, size.height * 0.08f), 22f, androidx.compose.ui.graphics.StrokeCap.Round)
    }


    private fun go(name: String, title: String, sub: String, second: Boolean, pos: Long, lrc: String?, night: Boolean, deck: Boolean, kmh: Int) {
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
            enginePreview = true
            if (deck) engineLanguage = "deck"
            this.night = night
            trip = route()
            nowPlaying = NowPlaying("music", title, sub, if (second) art(0xFF18B890.toInt(), 0xFF7B3DF0.toInt()) else art(0xFF3D7DFF.toInt(), 0xFFFF8A3D.toInt()), playing = false,
                positionMs = pos, durationMs = 240_000, updatedAtMs = android.os.SystemClock.elapsedRealtime())
            this.sub = net.prototux.aare.sub.SubState(net.prototux.aare.sub.SubState.Connection.CONNECTED, true, 62, false, true, 0, false, true, emptyList(), -1)
            subIndicator = true
            history.add(CarNotice("h1", "Anna K.", "Running late", null, timeMs = System.currentTimeMillis() - 120_000)); unseen = 1
        }
        rule.setContent {
            CarTheme(night = state.night, theme = state.theme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                CompositionLocalProvider(LocalEngineSources provides remember(state) {
                    val s = EngineSources.of(state, PadWalkStates.NoActions, context)
                    s.copy(lyrics = Lyrics(lrc ?: "").apply { parked = lrc != null }, speed = EngineSources.picture(state, PadWalkStates.NoActions, net.prototux.aare.car.SpeedReading(kmh, net.prototux.aare.car.SpeedReading.From.CAR)).speed)
                }) { CarShell(state, PadWalkStates.NoActions, appContent = { _, m -> Box(m) }, navMap = { _, m -> Streets(night, m) }) }
            }
        }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(1_000)
        val bmp = rule.onNodeWithTag(ENGINE_TAG).captureToImage().asAndroidBitmap()
        val dir = File("build/reports/dj-home").apply { mkdirs() }
        val n = name + (if (deck) "-deck" else "-orbit") + (if (night) "-night" else "-day")
        File(dir, "$n.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for (t in listOf(LYRICS_STRIP_TAG, LYRICS_CARD_TAG, STOP_BELL, STOP_SONG, STOP_TURN, OrbitSkin.SONG_LABEL_TAG, OrbitSkin.SONG_RING_TAG)) rule.onAllNodes(hasTestTag(t), useUnmergedTree = true).fetchSemanticsNodes().forEach { println("BOX $n $t ${it.boundsInRoot}") }
    }
    @Test fun now_true_true() = go("now", "Night Drive", "Next: Glass Harbour", false, 170_000, null, true, true, 52)
    @Test fun now_true_false() = go("now", "Night Drive", "Next: Glass Harbour", false, 170_000, null, true, false, 52)
    @Test fun now_false_true() = go("now", "Night Drive", "Next: Glass Harbour", false, 170_000, null, false, true, 52)
    @Test fun now_false_false() = go("now", "Night Drive", "Next: Glass Harbour", false, 170_000, null, false, false, 52)
    @Test fun old_true_true() = go("old", "Night Drive", "The Synthwaves", false, 95_000, null, true, true, 52)
    @Test fun old_true_false() = go("old", "Night Drive", "The Synthwaves", false, 95_000, null, true, false, 52)
    @Test fun old_false_true() = go("old", "Night Drive", "The Synthwaves", false, 95_000, null, false, true, 52)
    @Test fun old_false_false() = go("old", "Night Drive", "The Synthwaves", false, 95_000, null, false, false, 52)
    @Test fun new_true_true() = go("new", "Glass Harbour", "Next: Copper Sky", true, 9_000, null, true, true, 52)
    @Test fun new_true_false() = go("new", "Glass Harbour", "Next: Copper Sky", true, 9_000, null, true, false, 52)
    @Test fun new_false_true() = go("new", "Glass Harbour", "Next: Copper Sky", true, 9_000, null, false, true, 52)
    @Test fun new_false_false() = go("new", "Glass Harbour", "Next: Copper Sky", true, 9_000, null, false, false, 52)
    @Test fun lyr1_true_true() = go("lyr1", "Night Drive", "Next: Glass Harbour", false, 95_000, words, true, true, 0)
    @Test fun lyr1_true_false() = go("lyr1", "Night Drive", "Next: Glass Harbour", false, 95_000, words, true, false, 0)
    @Test fun lyr1_false_true() = go("lyr1", "Night Drive", "Next: Glass Harbour", false, 95_000, words, false, true, 0)
    @Test fun lyr1_false_false() = go("lyr1", "Night Drive", "Next: Glass Harbour", false, 95_000, words, false, false, 0)
    @Test fun lyr2_true_true() = go("lyr2", "Glass Harbour", "Next: Copper Sky", true, 4_000, words2, true, true, 0)
    @Test fun lyr2_true_false() = go("lyr2", "Glass Harbour", "Next: Copper Sky", true, 4_000, words2, true, false, 0)
    @Test fun lyr2_false_true() = go("lyr2", "Glass Harbour", "Next: Copper Sky", true, 4_000, words2, false, true, 0)
    @Test fun lyr2_false_false() = go("lyr2", "Glass Harbour", "Next: Copper Sky", true, 4_000, words2, false, false, 0)
    @Test fun idle_true_true() = go("idle", "Night Drive", "Next: Glass Harbour", false, 95_000, null, true, true, 52)
    @Test fun idle_true_false() = go("idle", "Night Drive", "Next: Glass Harbour", false, 95_000, null, true, false, 52)
    @Test fun idle_false_true() = go("idle", "Night Drive", "Next: Glass Harbour", false, 95_000, null, false, true, 52)
    @Test fun idle_false_false() = go("idle", "Night Drive", "Next: Glass Harbour", false, 95_000, null, false, false, 52)
    @Test fun mix_true_true() = go("mix", "Night Drive", "Next: Glass Harbour", false, 192_000, null, true, true, 52)
    @Test fun mix_true_false() = go("mix", "Night Drive", "Next: Glass Harbour", false, 192_000, null, true, false, 52)
    @Test fun mix_false_true() = go("mix", "Night Drive", "Next: Glass Harbour", false, 192_000, null, false, true, 52)
    @Test fun mix_false_false() = go("mix", "Night Drive", "Next: Glass Harbour", false, 192_000, null, false, false, 52)
    @Test fun parked_true_true() = go("parked", "Night Drive", "Next: Glass Harbour", false, 170_000, null, true, true, 0)
    @Test fun parked_true_false() = go("parked", "Night Drive", "Next: Glass Harbour", false, 170_000, null, true, false, 0)
    @Test fun parked_false_true() = go("parked", "Night Drive", "Next: Glass Harbour", false, 170_000, null, false, true, 0)
    @Test fun parked_false_false() = go("parked", "Night Drive", "Next: Glass Harbour", false, 170_000, null, false, false, 0)
    private companion object {
        fun estimate(metres: Double, seconds: Long) = TravelEstimate.Builder(
            Distance.create(if (metres < 1000) metres else metres / 1000, if (metres < 1000) Distance.UNIT_METERS else Distance.UNIT_KILOMETERS),
            DateTimeWithZone.create(1_700_000_000_000L + seconds * 1000, java.util.TimeZone.getTimeZone("UTC"))).setRemainingTimeSeconds(seconds).build()

        fun route(lanes: Boolean = false): Trip = Trip.Builder()
            .addStep(Step.Builder("Turn right").setRoad("Hauptstraße").setManeuver(Maneuver.Builder(Maneuver.TYPE_TURN_NORMAL_RIGHT).build()).apply {
                if (lanes) {
                    repeat(4) { i -> addLane(Lane.Builder().addDirection(LaneDirection.create(if (i > 1) LaneDirection.SHAPE_NORMAL_RIGHT else LaneDirection.SHAPE_STRAIGHT, i > 1)).build()) }
                    setLanesImage(CarIcon.Builder(IconCompat.createWithBitmap(Bitmap.createBitmap(200, 50, Bitmap.Config.ARGB_8888))).build())
                }
            }.build(), estimate(350.0, 40))
            .addDestination(Destination.Builder().setName("Home").build(), estimate(9_400.0, 1_080)).build()
    }
}

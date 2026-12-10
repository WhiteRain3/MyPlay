package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.prototux.aare.Settings
import net.prototux.aare.host.CarRuntime
import net.prototux.aare.media.MediaApp
import net.prototux.aare.media.MediaHub
import net.prototux.aare.media.PlaybackInfo
import net.prototux.aare.ui.car.CarActions
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.NowPlaying
import net.prototux.aare.ui.car.PadWalkStates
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
 * BO-1: Blackout's ways in on the car (Settings' row, a place on the dial) and the black frame
 * itself, with their pictures in build/reports/myplay-screens/blackout-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class BlackoutScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var blackouts = 0
    private val actions = object : CarActions by PadWalkStates.NoActions {
        override fun blackout() { blackouts++ }
    }

    private fun show(configure: CarUiState.() -> Unit = {}): CarUiState {
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
            enginePreview = true
            night = true
            nowPlaying = NowPlaying("music", PadWalkStates.SONG_TITLE, "The Synthwaves", null, playing = false,
                positionMs = 95_000, durationMs = 240_000, updatedAtMs = android.os.SystemClock.elapsedRealtime())
            configure()
        }
        rule.setContent {
            CarTheme(night = state.night, theme = state.theme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                CompositionLocalProvider(LocalEngineSources provides remember(state) { EngineSources.of(state, actions, context) }) {
                    CarShell(state, actions, appContent = { _, m -> Box(m.background(Color.DarkGray)) },
                        navMap = { _, m -> Box(m.background(Color(0xFF0B1318))) })
                }
            }
        }
        rule.waitForIdle()
        return state
    }

    private fun shot(tag: String, name: String): Bitmap {
        rule.mainClock.advanceTimeBy(1_000)
        val bmp = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val dir = File("build/reports/myplay-screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bmp
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun settingsHasABlackoutRowAndItsPushTurnsTheScreenDark() {
        val state = show()
        rule.runOnIdle { state.engineOpenWorld = World.SETTINGS.id }
        rule.waitForIdle()
        rule.onNodeWithText("Blackout: screen dark").assertExists()
        shot(ENGINE_TAG, "blackout-settings-row-1280x720")
        // A tap rings a row first (as every row), the next runs it.
        rule.onNodeWithTag(settingRowTag(SETTING_BLACKOUT)).performClick()
        rule.onNodeWithTag(settingRowTag(SETTING_BLACKOUT)).performClick()
        rule.runOnIdle { assertEquals(1, blackouts) }
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aPlaceOnTheDialCanBeBlackout() {
        val state = show { dial = Dial.DEFAULT + (DialSlot.RIGHT to DialTarget.Blackout) }
        val engine = rule.onNodeWithTag(ENGINE_TAG)
        engine.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.onNodeWithTag(SLOT_CHOOSER).assertExists()
        rule.onNodeWithText("Blackout").assertExists()
        shot(ENGINE_TAG, "blackout-dial-place-1280x720")
        engine.performKeyInput { pressKey(Key.DirectionRight) }
        rule.runOnIdle { assertEquals(1, blackouts) }
        // The dial is closed under the dark, so the screen wakes to the home.
        rule.onNodeWithTag(SLOT_CHOOSER).assertDoesNotExist()
        assertTrue(state.dial[DialSlot.RIGHT] == DialTarget.Blackout)
    }

    @Test fun blackoutIsAChoiceForEveryPlace() {
        assertTrue(DialTarget.Blackout in Dial.choices(emptyList()))
        assertEquals(DialTarget.Blackout, DialTarget.byId("blackout"))
        assertEquals(DialTarget.Blackout, Dial.decode(Dial.encode(mapOf(DialSlot.UP to DialTarget.Blackout)))[DialSlot.UP])
    }

    private class NoMedia : MediaHub {
        override val apps = MutableStateFlow<List<MediaApp>>(emptyList())
        override val playback: StateFlow<PlaybackInfo?> = MutableStateFlow(null)
        override fun select(app: MediaApp) {}
        override fun playPause() {}
        override fun next() {}
        override fun previous() {}
        override fun pause() {}
        @Composable override fun Screen(app: MediaApp, driving: Boolean, modifier: Modifier) {}
        override fun release() {}
    }

    /** The whole car screen as the car gets it (CarRuntime.Root): pure black while dark, the home again after. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theCarScreenIsPureBlackWhileDark() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val runtime = CarRuntime(context, CoroutineScope(Dispatchers.Unconfined), Settings(context), NoMedia(), ownsMedia = false, primary = false)
        runtime.ui.enginePreview = true
        runtime.ui.nowPlaying = NowPlaying("music", PadWalkStates.SONG_TITLE, "The Synthwaves", null, playing = false,
            positionMs = 95_000, durationMs = 240_000, updatedAtMs = android.os.SystemClock.elapsedRealtime())
        rule.setContent { runtime.Root() }
        rule.waitForIdle()
        val awake = shot(CarRuntime.ROOT_TAG, "blackout-before-1280x720")
        assertTrue("the home draws something", (0 until awake.width step 16).any { x -> (0 until awake.height step 16).any { y -> awake.getPixel(x, y) != android.graphics.Color.BLACK } })
        rule.runOnIdle { runtime.setBlackout(true) }
        rule.waitForIdle()
        val dark = shot(CarRuntime.BLACKOUT_TAG, "blackout-black-frame-1280x720")
        for (x in 0 until dark.width step 4) for (y in 0 until dark.height step 4) {
            assertEquals("pixel $x,$y", android.graphics.Color.BLACK, dark.getPixel(x, y))
        }
        // The song's title is still composed under the black (the screen comes back as it was), just not drawn.
        rule.runOnIdle { runtime.setBlackout(false) }
        rule.waitForIdle()
        rule.onNodeWithTag(CarRuntime.ROOT_TAG).assertExists()
    }
}

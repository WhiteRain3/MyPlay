package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import java.io.File
import kotlin.math.exp
import kotlinx.coroutines.flow.MutableStateFlow
import net.prototux.aare.car.ButtonAction
import net.prototux.aare.dj.Band
import net.prototux.aare.dj.BeatGrid
import net.prototux.aare.dj.DeckState
import net.prototux.aare.dj.DecksState
import net.prototux.aare.dj.DjPick
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.DjState
import net.prototux.aare.dj.Side
import net.prototux.aare.dj.SongAnalysis
import net.prototux.aare.dj.Turn
import net.prototux.aare.ui.car.CarCall
import net.prototux.aare.ui.car.myplay.orbit.OrbitSkin.LETTER_RING_TAG
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.PadWalkStates
import net.prototux.aare.ui.car.ScreenKeys
import net.prototux.aare.ui.theme.CarTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The two decks' screen, on ORBIT and DECK: its keys, that it is there only while parked, and pictures of it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class DecksScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val asked = mutableListOf<String>()
    private fun song(t: String, by: String = "") = DjSong(Uri.parse("content://x/$t"), t, by.ifEmpty { null }, 240.0, "1")

    /** A drum on each beat, louder on the bar, over something softer. */
    private fun analysis(bpm: Double, key: Int, quietFrom: Double = 1e9): SongAnalysis {
        val n = 240 * SongAnalysis.WAVE_RATE
        val w = ByteArray(2 * n)
        for (i in 0 until n) {
            val beat = i / 50.0 * bpm / 60
            val hit = exp(-(beat % 1) * 5) * if (beat.toInt() % 4 == 0) 1.0 else 0.85
            val soft = 0.18 + 0.1 * ((i * 7919) % 13) / 13
            val by = if (i / 50.0 > quietFrom) 0.25 else 1.0
            w[2 * i] = ((soft + 0.75 * hit) * by * 255).toInt().coerceAtMost(255).toByte()
            w[2 * i + 1] = ((0.08 + 0.45 * hit) * by * 255).toInt().toByte()
        }
        val cues = listOf(0, 64, 176, 368).map { SongAnalysis.Cue(SongAnalysis.Cue.Kind.FULL, it * 60 / bpm) }
        return SongAnalysis(240.0, 0.0, 236.0, BeatGrid.steady(0.0, bpm), 1f, key, 6, -14f, cues, w)
    }

    private val night = song("Night Drive", "Mila Rowe")
    private val glass = song("Glass Harbour", "The Lanterns")
    private val both = DecksState(
        a = DeckState(night, null, analysis(124.0, 21), playing = true, position = 172 * 60 / 124.0, duration = 240.0),
        b = DeckState(glass, null, analysis(122.0, 16, 38.0), playing = true, position = 68 * 60 / 122.0, speed = 124 / 122.0, duration = 240.0),
        fader = 0.35, locked = true, at = 1,
    )
    private val auto = DjState(on = true, playing = true, now = Turn(1, night), next = Turn(2, glass), nextReady = true, position = 100.0, untilMix = 60.0, duration = 240.0, at = 1)
    private val flow = MutableStateFlow(auto)
    private val picks = listOf(
        DjPick(glass, 122.0, 16, DjPick.Match.BEST), DjPick(song("Paper Boats", "Otto Lind"), 126.0, 21, DjPick.Match.GOOD),
        DjPick(song("Slow Tide"), 96.0, 14, DjPick.Match.NONE), DjPick(song("Untitled"), null, -1, DjPick.Match.UNKNOWN))

    private fun set(change: (DecksState) -> DecksState) { flow.value = flow.value.copy(decks = change(flow.value.decks!!)) }

    private val controls = object : DeckControls {
        override fun open() { asked += "open"; flow.value = flow.value.copy(decks = both) }
        override fun close() { if (flow.value.decks != null) asked += "close"; flow.value = flow.value.copy(decks = null) }
        override fun pick(side: Side) { asked += "pick:$side"; set { it.copy(picked = side) } }
        override fun playPause(side: Side) { asked += "play:$side" }
        override fun cueBy(side: Side, step: Int) { asked += "cueBy:$side:$step" }
        override fun cue(side: Side, index: Int) { asked += "cue:$side:$index" }
        override fun loop(side: Side, beats: Int) { asked += "loop:$side:$beats" }
        override fun sync(side: Side) { asked += "sync:$side"; set { it.copy(sync = !it.sync) } }
        override fun fade(steps: Int) { asked += "fade:$steps" }
        override fun tempo(side: Side, steps: Int) { asked += "tempo:$side:$steps"; if (side == Side.B) set { it.copy(sync = false, locked = false) } }
        override fun filter(side: Side, steps: Int) { asked += "filter:$side:$steps" }
        override fun eq(side: Side, band: Band, steps: Int) { asked += "eq:$side:$band:$steps" }
        override fun load(side: Side, song: DjSong) { asked += "load:$side:${song.title}" }
        override fun browse(side: Side, query: String, got: (List<DjPick>) -> Unit) { got(picks.filter { query.lowercase() in it.song.title.lowercase() }) }
    }
    private val dj = object : DjControls {
        override val state = flow
        override val decks = controls
        override fun start() { asked += "start" }
        override fun playPause() { asked += "playPause" }
        override fun mixNow() { asked += "mix" }
        override fun turnStyle(step: Int) { asked += "style:$step" }
    }

    private fun show(d: DecksState? = both, night: Boolean = true, deck: Boolean = false, parked: Boolean = true): CarUiState {
        flow.value = auto.copy(decks = d)
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
            enginePreview = true
            if (deck) engineLanguage = "deck"
            this.night = night
            videoParked = parked
            djOpen = true
        }
        rule.setContent {
            CarTheme(night = state.night, theme = state.theme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                CompositionLocalProvider(LocalDjControls provides dj, LocalEngineSources provides remember(state) { EngineSources.of(state, PadWalkStates.NoActions, context) }) {
                    CarShell(state, PadWalkStates.NoActions, appContent = { _, m -> Box(m.background(Color.DarkGray)) },
                        navMap = { _, m -> Box(m.background(if (night) Color(0xFF0B1318) else Color(0xFFDCE3E8))) })
                }
            }
        }
        rule.waitForIdle()
        return state
    }

    private val engine get() = rule.onNodeWithTag(ENGINE_TAG)
    private fun press(vararg keys: Any) { engine.performKeyInput { keys.forEach { pressKey(it as Key) } }; rule.waitForIdle() }
    private fun menu() { rule.runOnIdle { assertTrue(ScreenKeys.menu()) }; rule.waitForIdle() }
    private fun back() { rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun said(vararg want: String) { rule.waitForIdle(); assertEquals(want.toList(), asked.toList()); asked.clear() }
    private fun shot(name: String) {
        rule.waitForIdle()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertEquals(1280 to 720, bmp.width to bmp.height)
        val dir = File("build/reports/myplay-screens/dj").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `the knob, the pad and the push`() {
        show()
        press(Key.Tab); engine.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        said("fade:1", "fade:-1")
        press(Key.DirectionCenter)
        said("play:A")
        press(Key.DirectionUp, Key.DirectionCenter, Key.DirectionUp, Key.DirectionCenter)
        said("cue:A:0", "cue:A:1")
        press(Key.DirectionRight, Key.DirectionCenter)
        said("pick:B", "play:B")
        press(Key.DirectionDown, Key.DirectionDown, Key.DirectionDown, Key.DirectionCenter)
        said("loop:B:4")
        rule.mainClock.advanceTimeBy(DeckKnob.REST_MS + 100)
        press(Key.DirectionCenter)
        said("play:B") // the ring went back by itself
        assertFalse("double and triple pushes are cues", ScreenKeys.plainPushes)
        rule.runOnIdle { ScreenKeys.media(ButtonAction.NEXT); ScreenKeys.media(ButtonAction.PREVIOUS); ScreenKeys.media(ButtonAction.PLAY_PAUSE) }
        said("cueBy:B:1", "cueBy:B:-1", "play:B")
    }

    @Test fun `Menu goes through the knob's jobs`() {
        show()
        menu()
        rule.onNodeWithTag(deckModeTag(DeckMode.TEMPO_A)).assertIsSelected()
        press(Key.Tab)
        menu()
        said("pick:A", "tempo:A:1", "pick:B")
        press(Key.Tab, Key.DirectionCenter) // off the beat now: the push lines them up again
        said("tempo:B:1", "sync:B")
        press(Key.DirectionCenter)
        said("play:B")
        menu(); press(Key.Tab)
        said("filter:B:1")
        menu(); press(Key.Tab, Key.DirectionDown, Key.Tab, Key.DirectionCenter)
        said("eq:B:LOW:1", "eq:B:MID:1", "eq:B:MID:0")
        menu()
        rule.onNodeWithTag(deckModeTag(DeckMode.FADE)).assertIsSelected()
    }

    @Test fun `putting a song on, with a second push where one is heard`() {
        show()
        press(Key.DirectionRight); repeat(6) { press(Key.DirectionUp) }; press(Key.DirectionCenter)
        asked.clear()
        rule.onNodeWithTag(DECKS_LIST_TAG).assertExists()
        press(Key.Tab, Key.DirectionCenter)
        said()
        rule.onNodeWithText("Playing: push again").assertExists()
        press(Key.DirectionCenter)
        said("load:B:Paper Boats")
        rule.onNodeWithTag(DECKS_LIST_TAG).assertDoesNotExist()
        // Not heard: at once. Back leaves the list, not the decks.
        rule.runOnIdle { set { it.copy(fader = 0.0) } }
        rule.waitForIdle()
        rule.onNodeWithTag(deckStopTag(Side.B, DeckStop.PLAY)).assertExists()
        repeat(6) { press(Key.DirectionUp) }; press(Key.DirectionCenter)
        // Menu is not the knob's next mode here: it is left to close what is on top (KA-4), as Back does.
        rule.runOnIdle { assertFalse(ScreenKeys.menu()); assertEquals("dj songs", net.prototux.aare.ui.car.CarOverlays.top) }
        back()
        rule.onNodeWithTag(DECKS_LIST_TAG).assertDoesNotExist()
        rule.onNodeWithTag(DECKS_TAG).assertExists()
        repeat(6) { press(Key.DirectionUp) }; press(Key.DirectionCenter); press(Key.DirectionCenter)
        said("load:B:Glass Harbour")
    }

    @Test fun `searching with the letter ring`() {
        show(both.copy(b = DeckState()))
        press(Key.DirectionRight, Key.DirectionCenter) // an empty deck: the push is Load
        asked.clear()
        press(Key.DirectionRight)
        rule.onNodeWithTag(LETTER_RING_TAG).assertExists()
        repeat(18) { press(Key.Tab) }; press(Key.DirectionCenter) // S
        press(Key.DirectionRight)
        rule.onNodeWithTag(LETTER_RING_TAG).assertDoesNotExist()
        press(Key.Tab, Key.Tab, Key.DirectionCenter) // after Glass Harbour and Paper Boats, which have an s as well
        said("load:B:Slow Tide")
        press(Key.Tab)
        said("fade:1") // the engine has the keys again
    }

    @Test fun `from Auto DJ and back, only while parked`() {
        val state = show(d = null)
        press(Key.DirectionLeft)
        said("open")
        rule.onNodeWithTag(DECKS_TAG).assertExists()
        rule.onNodeWithTag(AUTO_DJ_TAG).assertDoesNotExist()
        back()
        said("close")
        rule.onNodeWithTag(AUTO_DJ_TAG).assertExists()
        rule.onNodeWithTag(DECKS_GONE_TAG).assertDoesNotExist()
        assertTrue("Auto DJ's screen is still up", state.djOpen)
        rule.runOnIdle { state.videoParked = false }
        rule.waitForIdle()
        rule.onNodeWithTag(DECKS_OPEN_TAG).assertDoesNotExist()
        press(Key.DirectionLeft)
        said()
    }

    @Test fun `the moment it drives, the decks are gone and Auto DJ has them`() {
        val state = show()
        press(Key.DirectionRight); repeat(6) { press(Key.DirectionUp) }; press(Key.DirectionCenter)
        rule.onNodeWithTag(DECKS_LIST_TAG).assertExists()
        asked.clear()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { state.videoParked = false }
        rule.waitForIdle() // told, not yet drawn
        rule.mainClock.advanceTimeByFrame() // gone in the very next frame
        rule.onNodeWithTag(DECKS_LIST_TAG).assertDoesNotExist()
        rule.onNodeWithTag(DECKS_TAG).assertDoesNotExist()
        assertEquals(listOf("close"), asked)
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("Two decks are for when you're parked").assertExists()
        shot("orbit-parked-to-driving-night")
        rule.mainClock.advanceTimeBy(5_200)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithTag(DECKS_GONE_TAG).assertDoesNotExist()
        rule.onNodeWithTag(AUTO_DJ_TAG).assertExists()
        // Parked again (a red light): they do not come back by themselves.
        rule.runOnIdle { state.videoParked = true }
        rule.waitForIdle()
        rule.onNodeWithTag(DECKS_TAG).assertDoesNotExist()
        assertEquals(listOf("close"), asked)
    }

    @Test fun `a state with decks is never drawn while moving`() {
        show(parked = false)
        rule.onNodeWithTag(DECKS_TAG).assertDoesNotExist()
        said("close")
    }

    @Test fun `a call has the knob`() {
        val state = show()
        rule.runOnIdle { state.call = CarCall(ringing = false, name = "Anna K.", sinceMs = 1L) }
        rule.waitForIdle()
        assertNull(ScreenKeys.top)
        rule.onNodeWithTag(deckModeTag(DeckMode.EQ)).assertDoesNotExist() // its place is the call's now
        shot("orbit-decks-call-night")
        press(Key.Tab)
        said()
        rule.runOnIdle { state.call = null }
        press(Key.Tab)
        said("fade:1")
    }

    @Test fun `leaving the screen gives the decks back`() {
        val state = show()
        rule.runOnIdle { state.engineOpenWorld = "calls" }
        said("close")
    }

    @Test fun `touch does the same`() {
        show()
        rule.onNodeWithTag(deckTag(Side.B)).performClick()
        rule.onNodeWithTag(deckStopTag(Side.A, DeckStop.PLAY)).performClick()
        rule.onNodeWithTag(deckModeTag(DeckMode.EQ)).performClick()
        rule.onNodeWithTag(deckModeTag(DeckMode.EQ)).assertIsSelected()
        said("pick:B", "pick:A", "play:A")
    }

    @Test fun `only what a deck can do is offered`() {
        val unsure = SongAnalysis(240.0, 0.0, 236.0, null, 0f, -1, 5, -14f, emptyList(), ByteArray(0))
        val d = both.copy(a = both.a.copy(analysis = unsure), canSync = false)
        assertEquals(listOf(DeckStop.LOAD, DeckStop.CUE1, DeckStop.PLAY), DeckKnob.stops(d, Side.A))
        assertEquals(listOf(DeckStop.LOAD), DeckKnob.stops(both.copy(a = DeckState()), Side.A))
        assertEquals(DeckStop.entries, DeckKnob.stops(both, Side.B))
    }

    @Test fun `the waveform follows the sound without jerks`() {
        val s = Shown()
        val k = both.a.copy(position = 10.0)
        assertEquals(10.0, s.now(k, 1000, 1000), 1e-9)
        assertEquals(10.016, s.now(k, 1000, 1016), 1e-6)
        // A report 30 ms off is worked off slowly, a jump is taken at once.
        assertEquals(10.032, s.now(k.copy(position = 10.062), 1032, 1032), 0.004)
        assertEquals(50.0, s.now(k.copy(position = 50.0), 1048, 1048), 1e-6)
        // Past a loop's end it is at its start again.
        val beat = 60 / 124.0
        assertEquals(32 * beat + 0.05, Shown().now(k.copy(position = 36 * beat - 0.05, loop = 4, loopFrom = 32 * beat), 0, 100), 1e-6)
        assertEquals("stands still when paused", 10.0, s.now(k.copy(playing = false), 0, 9000), 0.0)
    }

    @Test fun fade_night() { show(); shot("orbit-decks-crossfader-night") }
    @Test fun fade_day() { show(night = false); shot("orbit-decks-crossfader-day") }
    @Test fun tempo_night() { show(); menu(); menu(); press(Key.Tab); rule.runOnIdle { set { it.copy(b = it.b.copy(speed = 0.97)) } }; shot("orbit-decks-tempo-night") }
    @Test fun filter_night() { show(both.copy(a = both.a.copy(filter = 0.4f, loop = 4, loopFrom = 172 * 60 / 124.0))); repeat(3) { menu() }; press(Key.DirectionLeft, Key.DirectionDown, Key.DirectionDown, Key.DirectionDown); shot("orbit-decks-filter-night") }
    @Test fun eq_day() { show(both.copy(a = both.a.copy(low = 0f, high = 0.6f)), night = false); repeat(4) { menu() }; press(Key.DirectionLeft); shot("orbit-decks-eq-day") }
    @Test fun deck_fade_night() { show(deck = true); shot("deck-decks-crossfader-night") }
    @Test fun deck_fade_day() { show(deck = true, night = false); shot("deck-decks-crossfader-day") }
    @Test fun list_night() { show(); rule.onNodeWithTag(deckTag(Side.B)).performClick(); repeat(6) { press(Key.DirectionUp) }; press(Key.DirectionCenter, Key.Tab); shot("orbit-decks-load-night") }
    @Test fun list_deck_day() { show(night = false, deck = true); rule.onNodeWithTag(deckTag(Side.B)).performClick(); repeat(6) { press(Key.DirectionUp) }; press(Key.DirectionCenter, Key.Tab); shot("deck-decks-load-day") }
    @Test fun empty_night() { show(both.copy(b = DeckState(loading = glass), a = both.a.copy(analysis = null), picked = Side.A)); shot("orbit-decks-loading-night") }
    @Test fun parked_auto_night() { show(d = null); shot("orbit-parked-night") }
}

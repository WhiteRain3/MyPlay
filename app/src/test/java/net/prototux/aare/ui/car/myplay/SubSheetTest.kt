package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.test.printToLog
import net.prototux.aare.R
import net.prototux.aare.sub.SubControls
import net.prototux.aare.sub.SubResult
import net.prototux.aare.sub.SubState
import net.prototux.aare.ui.car.CarActions
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.PadWalkStates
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
import java.io.File

/** SB-1: the sub's glyph by the clock and the Sub sheet, on ORBIT (and DECK for the pictures). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class SubSheetTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val sent = mutableListOf<String>()
    private var answer = SubResult.OK
    private val controls = object : SubControls {
        override val lastCommandAtMs = 0L
        override fun setSub(on: Boolean, done: (SubResult) -> Unit) { sent += "sub:$on"; done(answer) }
        override fun nudgeBass(delta: Int, done: (SubResult) -> Unit) { sent += "bass:$delta"; done(answer) }
        override fun setBypass(on: Boolean, done: (SubResult) -> Unit) { sent += "bypass:$on"; done(answer) }
        override fun applyPreset(index: Int, done: (SubResult) -> Unit) { sent += "preset:$index"; done(answer) }
        override fun reconnect(done: (SubResult) -> Unit) { sent += "reconnect"; done(answer) }
    }
    private val actions = object : CarActions by PadWalkStates.NoActions {
        override fun sub() = controls
    }

    private fun sub(
        connection: SubState.Connection = SubState.Connection.CONNECTED, on: Boolean? = true, bass: Int? = 62, bypass: Boolean? = false,
        hold: Boolean = true, knob: Boolean = true, autoOff: Long = 0, active: Int = 1,
    ) = SubState(connection, on, bass, bypass, hasBypass = true, bypassAutoOffAtElapsedMs = autoOff, bypassRequiresHold = hold, hasBassKnob = knob,
        presets = if (knob) listOf(SubState.Preset("Quiet", true, 20, false), SubState.Preset("Drive", true, 55, false), SubState.Preset("Party", true, 90, true)) else emptyList(),
        activePreset = active)

    private fun show(s: SubState?, night: Boolean = true, deck: Boolean = false): CarUiState {
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
            enginePreview = true
            if (deck) engineLanguage = "deck"
            this.night = night
            sub = s
        }
        rule.setContent {
            CarTheme(night = state.night, theme = state.theme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                CompositionLocalProvider(LocalEngineSources provides remember(state) { EngineSources.of(state, actions, context) }) {
                    CarShell(state, actions, appContent = { _, m -> Box(m.background(Color.DarkGray)) },
                        navMap = { _, m -> Box(m.background(if (night) Color(0xFF0B1318) else Color(0xFFDCE3E8))) })
                }
            }
        }
        rule.waitForIdle()
        return state
    }

    private val engine get() = rule.onNodeWithTag(ENGINE_TAG)
    private fun open() { rule.onNodeWithTag(STOP_SUB).performClick(); rule.waitForIdle(); rule.onNodeWithTag(SUB_SHEET_TAG).assertExists() }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun noAudiSubNoGlyph() {
        show(null)
        rule.onNodeWithTag(SUB_GLYPH_TAG).assertDoesNotExist()
        rule.onNodeWithTag(STOP_SUB).assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theIndicatorCanBeOff() {
        val state = show(sub())
        rule.onNodeWithTag(SUB_GLYPH_TAG).assertExists()
        rule.runOnIdle { state.subIndicator = false }
        rule.onNodeWithTag(SUB_GLYPH_TAG).assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun turnIsTheBassAndPushIsOnOff() {
        show(sub())
        open()
        engine.performKeyInput { pressKey(Key.Tab) }
        rule.mainClock.advanceTimeBy(300)
        engine.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        assertEquals(listOf("bass:1", "bass:-1"), sent)
        engine.performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals("sub:false", sent.last())
    }

    @Test fun quickTurnsSpeedUp() {
        var t = 0L
        val a = SubUi.Accel { t }
        val steps = (0 until 9).map { t += 50; a.step() }
        assertEquals(listOf(1, 1, 2, 2, 3, 3, 3, 5, 5), steps)
        t += 500
        assertEquals("a pause starts again at one", 1, a.step())
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theChipsOnThePadAndAPresetAtOnce() {
        show(sub(active = 1))
        open()
        // Down: the chips, from the active preset (Drive); left is Quiet; push applies it.
        engine.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionLeft); pressKey(Key.DirectionCenter) }
        assertEquals(listOf("preset:0"), sent)
        // On the chips the knob walks them; up is the arc again, where the knob is the bass.
        engine.performKeyInput { pressKey(Key.Tab); pressKey(Key.DirectionUp); pressKey(Key.Tab) }
        assertEquals(listOf("preset:0", "bass:1"), sent)
    }

    private fun armed() = runCatching { rule.onNodeWithTag(SUB_ARMED_TAG).assertExists() }.isSuccess
    /** Steps the frozen clock until [done] (input reaches the screen a few frames late here), at most 1.5 s. */
    private fun until(done: () -> Boolean): Boolean {
        repeat(60) { if (done()) return true; rule.mainClock.advanceTimeBy(25) }
        return done()
    }
    private fun push() = engine.performKeyInput { pressKey(Key.DirectionCenter) }
    /** Opens the sheet, puts the ring on Full bass (down, then right past Party), and freezes the clock. */
    private fun toFullBass() {
        open()
        engine.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionRight); pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    /** The dispatcher: with hold-to-enable, a first push arms Full bass, a second within 3 s turns it on. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun fullBassTakesTwoPushes() {
        show(sub())
        toFullBass()
        push()
        assertTrue(until(::armed))
        rule.onNodeWithText(rule.activity.getString(R.string.myplay_sub_hint_armed)).assertExists()
        assertTrue("one push does nothing yet", sent.isEmpty())
        push()
        assertTrue(until { sent.isNotEmpty() })
        assertEquals(listOf("bypass:true"), sent)
        assertTrue(until { !armed() })
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aTurnBackOrTheTimeDisarms() {
        show(sub())
        toFullBass()
        // A turn disarms, and does nothing else (the ring stays on Full bass).
        push()
        assertTrue(until(::armed))
        engine.performKeyInput { pressKey(Key.Tab) }
        assertTrue(until { !armed() })
        push()
        assertTrue("the next push arms again, no more", until(::armed))
        assertTrue(sent.isEmpty())
        // Back disarms and leaves the sheet open.
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertTrue(until { !armed() })
        rule.onNodeWithTag(SUB_SHEET_TAG).assertExists()
        // The time running out disarms; the next push only arms again.
        push()
        assertTrue(until(::armed))
        rule.mainClock.advanceTimeBy(SubUi.ARM_MS + 200)
        assertFalse(armed())
        push()
        assertTrue(until(::armed))
        assertTrue(sent.isEmpty())
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aPresetThatTurnsFullBassOnTakesTwoPushesToo() {
        show(sub())
        open()
        engine.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        push()
        assertTrue(until(::armed))
        rule.onNodeWithText(rule.activity.getString(R.string.myplay_sub_hint_armed_preset, "Party")).assertExists()
        push()
        assertTrue(until { sent.isNotEmpty() })
        assertEquals(listOf("preset:2"), sent)
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun fullBassOffIsOnePush() {
        show(sub(bypass = true, autoOff = android.os.SystemClock.elapsedRealtime() + 30_000))
        toFullBass()
        push()
        assertTrue(until { sent.isNotEmpty() })
        assertEquals(listOf("bypass:false"), sent)
        assertFalse(armed())
    }

    /** Touch keeps the real long press: 1.5 s held turns it on; let go sooner, nothing. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aTouchHoldsForReal() {
        show(sub())
        open()
        val chip = rule.onNodeWithTag(subChipTag(SubUi.BYPASS))
        val holding = rule.activity.getString(R.string.myplay_sub_hint_holding)
        fun isHolding() = runCatching { rule.onNodeWithText(holding).assertExists() }.isSuccess
        rule.mainClock.autoAdvance = false
        chip.performTouchInput { down(center) }
        assertTrue(until(::isHolding))
        rule.mainClock.advanceTimeBy(500)
        chip.performTouchInput { up() }
        assertTrue(until { !isHolding() })
        rule.mainClock.advanceTimeBy(1_500)
        assertTrue("let go too soon", sent.isEmpty())
        chip.performTouchInput { down(center) }
        assertTrue(until(::isHolding))
        rule.mainClock.advanceTimeBy(SubUi.HOLD_MS + 200)
        chip.performTouchInput { up() }
        assertTrue(until { sent.isNotEmpty() })
        assertEquals(listOf("bypass:true"), sent)
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun withoutTheHoldFullBassIsAPush() {
        show(sub(hold = false))
        open()
        engine.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionRight); pressKey(Key.DirectionRight); pressKey(Key.DirectionCenter) }
        assertEquals(listOf("bypass:true"), sent)
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun backClosesAndSoDoesEightSecondsIdle() {
        show(sub())
        open()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag(SUB_SHEET_TAG).assertDoesNotExist()
        open()
        rule.mainClock.advanceTimeBy(7_000)
        rule.onNodeWithTag(SUB_SHEET_TAG).assertExists()
        rule.mainClock.advanceTimeBy(1_500)
        rule.onNodeWithTag(SUB_SHEET_TAG).assertDoesNotExist()
    }

    /** SB-2: turning the knob keeps the sheet open: every detent starts the 8 s again. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun turningKeepsItOpen() {
        show(sub())
        open()
        repeat(3) {
            rule.mainClock.advanceTimeBy(6_000)
            engine.performKeyInput { pressKey(Key.Tab) }
            rule.onNodeWithTag(SUB_SHEET_TAG).assertExists()
        }
        assertEquals(3, sent.count { it.startsWith("bass:") })
        rule.mainClock.advanceTimeBy(9_000)
        rule.onNodeWithTag(SUB_SHEET_TAG).assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aRefusalIsSaidInTheHint() {
        show(sub())
        answer = SubResult.NOT_CONNECTED
        open()
        engine.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.onNodeWithText(rule.activity.getString(R.string.myplay_sub_not_connected)).assertExists()
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aButtonOrTheDialAsksForIt() {
        val state = show(sub())
        rule.runOnIdle { state.subSheetAsked = true }
        rule.onNodeWithTag(SUB_SHEET_TAG).assertExists()
        rule.runOnIdle { state.sub = null }
        rule.onNodeWithTag(SUB_SHEET_TAG).assertDoesNotExist()
    }

    @Test fun theGlyphsLookAndWhatNeedsTheHold() {
        assertEquals(SubUi.GlyphLook.ON, SubUi.glyphLook(sub()))
        assertEquals(SubUi.GlyphLook.OFF, SubUi.glyphLook(sub(on = false)))
        assertEquals(SubUi.GlyphLook.FULL_BASS, SubUi.glyphLook(sub(bypass = true)))
        assertEquals(SubUi.GlyphLook.AWAY, SubUi.glyphLook(sub(connection = SubState.Connection.OUT_OF_RANGE)))
        assertEquals(listOf(SubUi.presetStop(0), SubUi.presetStop(1), SubUi.presetStop(2), SubUi.BYPASS), SubUi.chipStops(sub()))
        assertTrue(SubUi.chipStops(sub(knob = false)).isEmpty())
        assertTrue(SubUi.needsHold(sub(), SubUi.BYPASS))
        assertFalse("switching it off never needs the hold", SubUi.needsHold(sub(bypass = true), SubUi.BYPASS))
        assertTrue(SubUi.needsHold(sub(), SubUi.presetStop(2)))
        assertFalse(SubUi.needsHold(sub(), SubUi.presetStop(1)))
        assertEquals("0:42", SubUi.countdown(42))
    }

    @Test fun aChangeFromElsewhereIsSaid() {
        val w: (Int, Any?) -> String = { r, a -> "$r:$a" }
        assertNull("not on first sight", SubUi.changeNote(null, sub(), w))
        assertEquals("${R.string.myplay_sub_note_off}:null", SubUi.changeNote(sub(), sub(on = false), w))
        assertEquals("${R.string.myplay_sub_note_bass}:70", SubUi.changeNote(sub(), sub(bass = 70), w))
        assertEquals("${R.string.myplay_sub_note_bypass_on}:null", SubUi.changeNote(sub(), sub(bypass = true), w))
        assertEquals("${R.string.myplay_sub_note_preset}:Party", SubUi.changeNote(sub(), sub(active = 2), w))
        assertNull("the sub going out of reach is not said", SubUi.changeNote(sub(), sub(connection = SubState.Connection.OUT_OF_RANGE), w))
    }

    private fun save(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/reports/myplay-screens/sub").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** For the review: the glyph in each state (ORBIT and DECK, night and day) and the sheet. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun pictures() {
        val now = android.os.SystemClock.elapsedRealtime()
        val state = show(sub())
        save("orbit-glyph-on-night")
        rule.runOnIdle { state.sub = sub(on = false) }; rule.waitForIdle(); save("orbit-glyph-off-night")
        rule.runOnIdle { state.sub = sub(bypass = true, autoOff = now + 42_000) }; rule.waitForIdle(); save("orbit-glyph-fullbass-night")
        rule.runOnIdle { state.sub = sub(connection = SubState.Connection.OUT_OF_RANGE, on = null, bass = null, bypass = null) }; rule.waitForIdle(); save("orbit-glyph-away-night")
        rule.runOnIdle { state.sub = sub() }; rule.waitForIdle()
        open(); save("orbit-sheet-night")
        engine.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionRight); pressKey(Key.DirectionRight) }
        rule.waitForIdle(); save("orbit-sheet-chips-night")
        rule.mainClock.autoAdvance = false
        push()
        assertTrue(until(::armed))
        rule.mainClock.advanceTimeBy(1_000); save("orbit-sheet-armed-night")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun picturesDayAndDeck() {
        val now = android.os.SystemClock.elapsedRealtime()
        show(sub(bypass = true, autoOff = now + 42_000), night = false)
        save("orbit-glyph-fullbass-day")
        open(); save("orbit-sheet-fullbass-day")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun picturesDeck() {
        show(sub(), deck = true)
        save("deck-glyph-on-night")
        open(); save("deck-sheet-night")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun picturesNoBassKnob() {
        show(sub(knob = false, bass = null))
        open(); save("orbit-sheet-no-bass-knob-night")
    }

    /** SB-2, for the review: the one-press note on the car screen, and the one without a sub. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun picturesOnOffNotes() {
        val state = show(sub(on = false))
        rule.runOnIdle { state.notices.add(net.prototux.aare.ui.car.CarNotice("n1", "Sub", "Off", null, emptyList())) }
        rule.waitForIdle(); save("orbit-sub-toggle-off-note-night")
        rule.runOnIdle { state.notices.clear(); state.sub = null; state.notices.add(net.prototux.aare.ui.car.CarNotice("n2", "Sub", "Sub not connected", null, emptyList())) }
        rule.waitForIdle(); save("orbit-sub-toggle-not-connected-night")
    }

    /** KA-4: the sheet is an overlay while open (so a short Menu closes it too). */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theSheetIsAnOverlay() {
        show(sub())
        assertEquals(null, net.prototux.aare.ui.car.CarOverlays.top)
        open()
        assertEquals("sub sheet", net.prototux.aare.ui.car.CarOverlays.top)
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals(null, net.prototux.aare.ui.car.CarOverlays.top)
    }
}

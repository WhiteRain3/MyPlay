package net.prototux.aare.ui.car

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import net.prototux.aare.car.HostedFocusTest.FakeNode
import net.prototux.aare.car.MirroredKeys
import net.prototux.aare.car.NodeBox
import net.prototux.aare.ui.car.myplay.LetterRingInput
import net.prototux.aare.ui.car.myplay.LocalLetterRing
import net.prototux.aare.ui.theme.CarTheme
import net.prototux.aare.ui.theme.CarThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * KF-1, LR-1: over a phone app on the car screen, with the accessibility service on the knob
 * moves our ring and a push on a text field opens the letter ring that writes into it; with it
 * off, the keys go into the app as before. The app's nodes are fakes (Robolectric runs no app).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-mdpi")
@OptIn(ExperimentalTestApi::class)
class HostedKnobTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val back = FakeNode("back", NodeBox(8, 8, 72, 72), description = "Navigate up")
    private val edit = FakeNode("edit", NodeBox(100, 10, 800, 70), editable = true, text = "Search YouTube", showingHint = true)
    private var serviceOn = true
    private val forwarded = ArrayList<Pair<Int, Int>>()
    private val sent = ArrayList<Int>()
    private var ringInput: LetterRingInput? = null
    private val fakeRing: @androidx.compose.runtime.Composable (LetterRingInput, Modifier) -> Unit = { input, m ->
        ringInput = input
        Box(m) { Box(Modifier.testTag("fake_ring")) }
    }

    private val knob = HostedKnob(
        read = { _, _ -> listOf(back, edit) }, inputFocus = { null }, serviceOn = { serviceOn }, displayId = { 3 },
        sendKey = { sent += it }, tap = { _, _ -> },
    )

    private fun show(ring: Boolean) {
        knob.displayW = 1280; knob.displayH = 720
        rule.setContent {
            CarTheme(night = true, theme = CarThemes.byId("aare")) {
                CompositionLocalProvider(LocalLetterRing provides (if (ring) fakeRing else null)) {
                    val scope = rememberCoroutineScope()
                    LaunchedEffect(Unit) { knob.run() }
                    Box(Modifier.size(1280.dp, 720.dp)) {
                        HostedFocusRing(knob)
                        MirroredKeyStop(
                            MirroredKeys.TurnMode.UP_DOWN, send = { a, c -> forwarded += a to c }, takeRing = knob.writer == null,
                            intercept = { c, s, d, t -> knob.intercept(scope, c, s, d, t, MirroredKeys.TurnMode.UP_DOWN) },
                        )
                        HostedTextInput(knob)
                    }
                }
            }
        }
        if (serviceOn) rule.waitUntil(5_000) { knob.on }
        rule.onNode(isFocusable()).requestFocus()
    }

    private fun press(k: Key) = rule.onNode(isFocusable()).performKeyInput { pressKey(k) }

    @Test fun theKnobMovesOurRingNotTheApp() {
        show(ring = true)
        rule.onAllNodes(hasTestTag(HOSTED_FOCUS_RING_TAG)).assertCountEquals(0)
        press(Key.Tab)
        rule.waitForIdle()
        val r = rule.onNodeWithTag(HOSTED_FOCUS_RING_TAG).getUnclippedBoundsInRoot()
        // The back arrow at (8, 8), 64 px, mdpi: the ring 3 dp outside it.
        assertEquals(5.dp, r.left)
        assertEquals(5.dp, r.top)
        assertEquals(70.dp, r.right - r.left)
        assertEquals(emptyList<Pair<Int, Int>>(), forwarded)
    }

    @Test fun pushOnTheFieldOpensTheLetterRingThatWritesIntoIt() {
        show(ring = true)
        press(Key.Tab)
        press(Key.Tab)
        press(Key.DirectionCenter)
        rule.waitForIdle()
        rule.onNodeWithTag("fake_ring").assertExists()
        val input = ringInput!!
        assertEquals("", input.query)
        assertEquals("Search YouTube", input.hint)
        rule.runOnIdle { input.type("l") }
        rule.runOnIdle { ringInput!!.type("o") }
        rule.runOnIdle { ringInput!!.backspace() }
        rule.waitForIdle()
        assertEquals("l", ringInput!!.query)
        assertEquals(listOf("l", "lo", "l"), edit.written)
        rule.runOnIdle { ringInput!!.submit() }
        rule.waitForIdle()
        assertEquals(1, edit.enters)
        assertNull(knob.writer)
        rule.onAllNodes(hasTestTag("fake_ring")).assertCountEquals(0)
        assertEquals(emptyList<Pair<Int, Int>>(), forwarded)
    }

    @Test fun withNoRingInTheSkinTheCarKeyboard() {
        show(ring = false)
        press(Key.Tab)
        press(Key.Tab)
        press(Key.DirectionCenter)
        rule.waitForIdle()
        rule.onNodeWithTag(HOSTED_TEXT_TAG).assertExists()
        // Back closes it, the text stays in the app.
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onAllNodes(hasTestTag(HOSTED_TEXT_TAG)).assertCountEquals(0)
    }

    @Test fun withTheServiceOffTheKeysGoIntoTheAppAsBefore() {
        serviceOn = false
        show(ring = true)
        press(Key.Tab)
        press(Key.DirectionCenter)
        rule.waitForIdle()
        assertEquals(listOf(
            KeyEvent.ACTION_DOWN to KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_UP to KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.ACTION_DOWN to KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_UP to KeyEvent.KEYCODE_DPAD_CENTER,
        ), forwarded)
        rule.onAllNodes(hasTestTag(HOSTED_FOCUS_RING_TAG)).assertCountEquals(0)
        assertTrue(sent.isEmpty())
    }
}

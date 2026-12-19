package net.prototux.aare.ui.car.myplay

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import net.prototux.aare.ui.car.myplay.orbit.OrbitSkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Look C (design 10): parked search's letter ring: its keys, and ORBIT's ring on the knob. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalTestApi::class)
class LetterRingTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** State, as the apps' sinks are: the ring sees each key typed. */
    private var text by androidx.compose.runtime.mutableStateOf("")
    private val done = mutableListOf<String>()
    private var held = false
    private fun input(found: Int? = null) = LetterRingInput(
        text, "Search Waze", found,
        type = { text += it }, backspace = { text = text.dropLast(1) },
        submit = { done += "submit" }, hide = { done += "hide" },
        held = { held },
    )

    @Test fun theRingIsLettersOnlyAndPadDownTurnsItToNumbers() {
        assertEquals(('A'..'Z').toList(), LetterRing.LETTERS)
        assertEquals(LetterRing.LETTERS, LetterRing.keys(false))
        assertEquals('0', LetterRing.keys(true).first())
        assertEquals(16, LetterRing.NUMBERS.size)
        // A just right of the top, Z just left of it.
        assertTrue(LetterRing.angleDeg(0) in -90f..-80f)
        assertTrue(LetterRing.angleDeg(25) in 260f..270f)
        assertTrue(LetterRing.angleDeg(15, 16) in 250f..270f)
    }

    @Test fun theKnobGoesRoundTheRing() {
        assertEquals(1, LetterRing.move(0, 1))
        assertEquals(25, LetterRing.move(0, -1))
        assertEquals(0, LetterRing.move(25, 1))
        assertEquals(3, LetterRing.move(1, 28))
        assertEquals(15, LetterRing.move(0, -1, 16))
    }

    @Test fun backDeletesThenClosesAndHeldClears() {
        LetterRing.press('C', input()); LetterRing.press('F', input())
        assertEquals("cf", text)
        LetterRing.back(input())
        assertEquals("c", text)
        LetterRing.back(input()); LetterRing.back(input())
        assertEquals("", text)
        assertEquals(listOf("hide"), done)
        text = "bahnhof"
        LetterRing.clear(input())
        assertEquals("", text)
        assertEquals("the ring stays open", listOf("hide"), done)
    }

    private fun showOrbit(found: Int? = null) {
        rule.setContent {
            CompositionLocalProvider(LocalSkinTokens provides OrbitSkin.tokens(true)) {
                OrbitSkin.letterRing(input(found), Modifier)
            }
        }
        rule.waitForIdle()
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun turnAndPushTypesTheLetterTheKnobIsOn() {
        showOrbit()
        val ring = rule.onNodeWithTag(OrbitSkin.LETTER_RING_TAG)
        // From A, two turns on: C; push types it. One turn back from C is B.
        ring.performKeyInput { pressKey(Key.Tab); pressKey(Key.Tab); pressKey(Key.DirectionCenter) }
        assertEquals("c", text)
        ring.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) }; pressKey(Key.Enter) }
        assertEquals("cb", text)
        // KA-2: pad up is a space; pad down turns the ring to numbers (from 0) and back (from A).
        ring.performKeyInput { pressKey(Key.DirectionUp) }
        assertEquals("cb ", text)
        ring.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.Tab); pressKey(Key.DirectionCenter) }
        assertEquals("cb 1", text)
        rule.onNodeWithText("▼ ABC").assertExists()
        ring.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionCenter) }
        assertEquals("cb 1a", text)
        rule.onNodeWithText("▼ 123").assertExists()
        // Pad left does nothing; nothing searched yet.
        ring.performKeyInput { pressKey(Key.DirectionLeft) }
        assertEquals("cb 1a", text)
        assertTrue(done.isEmpty())
    }

    /** KA-3 (#17): the ringed letter's disc keeps clear of its neighbours' discs, inside the ring. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theRingedLetterNoLongerCoversItsNeighbours() {
        showOrbit()
        rule.onNodeWithTag(OrbitSkin.LETTER_RING_TAG).performKeyInput { pressKey(Key.Tab); pressKey(Key.Tab) } // C
        rule.waitForIdle()
        fun box(i: Int) = rule.onNodeWithTag(OrbitSkin.letterKeyTag(i)).fetchSemanticsNode().boundsInRoot
        val on = box(2)
        for (n in listOf(1, 3)) {
            val other = box(n)
            val d = kotlin.math.hypot((on.center.x - other.center.x).toDouble(), (on.center.y - other.center.y).toDouble())
            assertTrue("C's disc touches its neighbour $n", d >= (on.width + other.width) / 2.0)
        }
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun padRightSearchesAndATapTypes() {
        showOrbit(found = 6)
        rule.onNodeWithTag(OrbitSkin.letterKeyTag(5)).performClick()
        assertEquals("f", text)
        rule.onNodeWithText("6 places so far").assertExists()
        rule.onNodeWithTag(OrbitSkin.LETTER_RING_TAG).performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(listOf("submit"), done)
    }

    /** KA-2: each word of the strip under the field is a tap too (parked, with a touch screen). */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theStripsWordsAreTaps() {
        showOrbit()
        rule.onNodeWithText("Back delete").assertExists()
        rule.onNodeWithTag(OrbitSkin.letterKeyTag(1)).performClick()
        rule.onNodeWithTag(OrbitSkin.LETTER_RING_SPACE_TAG).performClick()
        rule.onNodeWithTag(OrbitSkin.LETTER_RING_PAGE_TAG).performClick()
        rule.onNodeWithTag(OrbitSkin.letterKeyTag(7)).performClick()
        assertEquals("b 7", text)
        rule.onNodeWithTag(OrbitSkin.LETTER_RING_DELETE_TAG).performClick()
        assertEquals("b ", text)
        rule.onNodeWithTag(OrbitSkin.LETTER_RING_SEARCH_TAG).performClick()
        assertEquals(listOf("submit"), done)
    }

    /** LR-2: a notice holding the knob over the ring gets Back first (its handler is older, as the frame's is). */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun whileTheKnobIsHeldBackIsNotTheRings() {
        held = true
        rule.setContent {
            androidx.activity.compose.BackHandler { done += "notice" }
            CompositionLocalProvider(LocalSkinTokens provides OrbitSkin.tokens(true)) {
                OrbitSkin.letterRing(input(), Modifier)
            }
        }
        rule.waitForIdle()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(listOf("notice"), done)
    }

    /** For the design comparison: the ring at night with "Bah" typed, six places found, the knob turned to F. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun theRingPicture() {
        text = "Bah"
        rule.setContent {
            net.prototux.aare.ui.theme.CarTheme(night = true, theme = net.prototux.aare.ui.theme.CarThemes.byId("aare")) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF0B1318))) {
                    CompositionLocalProvider(LocalSkinTokens provides OrbitSkin.tokens(true)) {
                        OrbitSkin.letterRing(input(6), Modifier.fillMaxSize())
                    }
                }
            }
        }
        rule.waitForIdle()
        val ring = rule.onNodeWithTag(OrbitSkin.LETTER_RING_TAG)
        ring.performKeyInput { repeat(5) { pressKey(Key.Tab) } }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("6 places so far").assertExists()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = java.io.File("build/reports/myplay-screens").apply { mkdirs() }
        java.io.File(dir, "orbit-letter-ring-1280x720-night.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        // KA-2: pad down, the numbers.
        ring.performKeyInput { pressKey(Key.DirectionDown) }
        rule.mainClock.advanceTimeBy(1_000)
        val numbers = rule.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(dir, "orbit-letter-ring-numbers-1280x720-night.png").outputStream().use { numbers.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** KA-2: Back deletes the last letter; with nothing typed it closes the ring. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun backDeletesThenClosesTheRing() {
        text = "ab"
        showOrbit()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals("a", text)
        assertTrue(done.isEmpty())
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals("", text)
        assertEquals(listOf("hide"), done)
    }
}

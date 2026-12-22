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
import net.prototux.aare.ui.car.myplay.LetterRing.Page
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

    @Test fun theRingAndItsPages() {
        assertEquals(('A'..'Z').toList(), LetterRing.LETTERS)
        assertEquals(LetterRing.LETTERS, LetterRing.keys(Page.LOWER))
        assertEquals(LetterRing.LETTERS, LetterRing.keys(Page.UPPER))
        assertEquals('0', LetterRing.keys(Page.NUMBERS).first())
        assertEquals(16, LetterRing.NUMBERS.size)
        // Pad up: abc, Abc (one capital), ABC, 123, abc.
        assertEquals(listOf(Page.SHIFT, Page.UPPER, Page.NUMBERS, Page.LOWER), Page.entries.map { it.next })
        assertEquals(listOf("abc", "Abc", "ABC", "123"), Page.entries.map { it.label })
        assertEquals('a', LetterRing.shown('A', Page.LOWER))
        assertEquals('A', LetterRing.shown('A', Page.SHIFT))
        assertTrue(LetterRing.angleDeg(0) in -90f..-80f)
        assertTrue(LetterRing.angleDeg(15, 16) in 250f..270f)
    }

    @Test fun theKnobGoesRoundTheRing() {
        assertEquals(1, LetterRing.move(0, 1))
        assertEquals(25, LetterRing.move(0, -1))
        assertEquals(0, LetterRing.move(25, 1))
        assertEquals(15, LetterRing.move(0, -1, 16))
    }

    /** The phone keyboard's shift: one capital, then small letters again; ABC stays until turned. */
    @Test fun shiftIsForOneLetter() {
        var page = Page.SHIFT
        page = LetterRing.press('B', page, input()); assertEquals(Page.LOWER, page)
        page = LetterRing.press('A', page, input()); assertEquals(Page.LOWER, page)
        assertEquals("Ba", text)
        page = LetterRing.press('H', Page.UPPER, input()); assertEquals(Page.UPPER, page)
        page = LetterRing.press('N', page, input())
        assertEquals("BaHN", text)
        LetterRing.press('7', Page.NUMBERS, input())
        assertEquals("BaHN7", text)
    }

    @Test fun deleteClearAndBackKeepsTheText() {
        text = "bahnhof"
        LetterRing.delete(input())
        assertEquals("bahnho", text)
        LetterRing.back(input())
        assertEquals("Back never deletes", "bahnho", text)
        assertEquals(listOf("hide"), done)
        LetterRing.clear(input())
        assertEquals("", text)
    }

    private fun showOrbit(found: Int? = null) {
        rule.setContent {
            CompositionLocalProvider(LocalSkinTokens provides OrbitSkin.tokens(true)) {
                OrbitSkin.letterRing(input(found), Modifier)
            }
        }
        rule.waitForIdle()
    }

    /** KB-3: every pad key, on the ring. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun thePad() {
        showOrbit()
        val ring = rule.onNodeWithTag(OrbitSkin.LETTER_RING_TAG)
        // From A, two turns on: c; push types it.
        ring.performKeyInput { pressKey(Key.Tab); pressKey(Key.Tab); pressKey(Key.DirectionCenter) }
        assertEquals("c", text)
        // Down: a space. Up once: Abc, one capital, then small again.
        ring.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionUp) }
        rule.onNodeWithText("Abc").assertExists()
        ring.performKeyInput { pressKey(Key.DirectionCenter); pressKey(Key.DirectionCenter) }
        assertEquals("c Cc", text)
        rule.onNodeWithText("abc").assertExists()
        // Up three times: Abc, ABC, 123: from 0, one turn on: 1.
        ring.performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionUp); pressKey(Key.DirectionUp) }
        rule.onNodeWithText("123").assertExists()
        ring.performKeyInput { pressKey(Key.Tab); pressKey(Key.DirectionCenter) }
        assertEquals("c Cc1", text)
        // Left deletes one; right searches.
        ring.performKeyInput { pressKey(Key.DirectionLeft) }
        assertEquals("c Cc", text)
        ring.performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(listOf("submit"), done)
    }

    /** KB-3: pad left held repeats the delete, and after about a second clears all ("Cleared"). */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun holdingLeftClears() {
        text = "hauptbahnhof"
        showOrbit()
        val ring = rule.onNodeWithTag(OrbitSkin.LETTER_RING_TAG)
        rule.mainClock.autoAdvance = false
        ring.performKeyInput { keyDown(Key.DirectionLeft) }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("hauptbahnho", text)
        rule.mainClock.advanceTimeBy(500)
        assertTrue("repeats: $text", text.length < 11 && text.isNotEmpty())
        rule.mainClock.advanceTimeBy(600)
        assertEquals("", text)
        rule.onNodeWithText("Cleared").assertExists()
        ring.performKeyInput { keyUp(Key.DirectionLeft) }
        // A quick press deletes one only.
        rule.mainClock.autoAdvance = true
        text = "ab"
        ring.performKeyInput { pressKey(Key.DirectionLeft) }
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals("a", text)
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aTapTypesAndTheFourPadKeysAreTaps() {
        showOrbit(found = 6)
        rule.onNodeWithTag(OrbitSkin.letterKeyTag(1)).performClick()
        rule.onNodeWithTag(OrbitSkin.LETTER_RING_SPACE_TAG).performClick()
        rule.onNodeWithTag(OrbitSkin.LETTER_RING_PAGE_TAG).performClick()
        rule.onNodeWithTag(OrbitSkin.letterKeyTag(2)).performClick()
        assertEquals("b C", text)
        rule.onNodeWithTag(OrbitSkin.LETTER_RING_DELETE_TAG).performClick()
        assertEquals("b ", text)
        rule.onNodeWithText("6 places so far").assertExists()
        rule.onNodeWithTag(OrbitSkin.LETTER_RING_SEARCH_TAG).performClick()
        assertEquals(listOf("submit"), done)
    }

    /** KB-3: Back leaves the ring and keeps the text. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun backLeavesAndKeepsTheText() {
        text = "ab"
        showOrbit()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals("ab", text)
        assertEquals(listOf("hide"), done)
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

    /** For the review: the ring at night with "Bah" typed, six places found, the knob turned to F; then Abc, then 123. */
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
        val dir = java.io.File("build/reports/myplay-screens").apply { mkdirs() }
        fun shot(name: String) {
            val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
            java.io.File(dir, name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        shot("orbit-letter-ring-1280x720-night.png")
        ring.performKeyInput { pressKey(Key.DirectionUp) }
        rule.mainClock.advanceTimeBy(500); shot("orbit-letter-ring-shift-1280x720-night.png")
        ring.performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionUp) }
        rule.mainClock.advanceTimeBy(500); shot("orbit-letter-ring-numbers-1280x720-night.png")
    }
}

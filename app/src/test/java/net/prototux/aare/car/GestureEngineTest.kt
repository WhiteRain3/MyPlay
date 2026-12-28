package net.prototux.aare.car

import net.prototux.aare.car.GestureEngine.Gesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** MyPlay (plan R2). */
class GestureEngineTest {
    private val ENTER = 66
    private val BACK = 4
    private val got = ArrayList<Gesture>()
    private var time = 0L
    private val timers = ArrayList<Pair<Long, () -> Unit>>()

    private val clock = object : GestureEngine.Clock {
        override fun now() = time
        override fun after(delayMs: Long, task: () -> Unit): () -> Unit {
            val t = (time + delayMs) to task
            timers += t
            return { timers.remove(t) }
        }
    }

    /** Moves the clock on, running the timers that fall due, in order. */
    private fun advance(ms: Long) {
        val end = time + ms
        while (true) {
            val next = timers.filter { it.first <= end }.minByOrNull { it.first } ?: break
            timers.remove(next)
            time = next.first
            next.second()
        }
        time = end
    }

    private val engine = GestureEngine({ GestureEngine.Timings() }, doubleCapable = { it == ENTER }, clock = clock) { got += it }

    private fun press(code: Int, holdFor: Long = 50) {
        engine.onKey(code, true)
        advance(holdFor)
        engine.onKey(code, false)
    }

    /** G-2: a key with a triple action: one, two or three quick presses. */
    private val triples = GestureEngine({ GestureEngine.Timings() }, doubleCapable = { it == ENTER }, clock = clock,
        emit = { got += it }, tripleCapable = { it == ENTER })

    private fun press3(code: Int) {
        triples.onKey(code, true)
        advance(30)
        triples.onKey(code, false)
    }

    @Test fun threeQuickPressesAreATriple() {
        repeat(3) { press3(ENTER); advance(120) }
        assertEquals(listOf(Gesture.Triple(ENTER)), got)
        advance(1_000)
        assertEquals(listOf(Gesture.Triple(ENTER)), got)
    }

    @Test fun withATripleTwoPressesWaitThenAreADouble() {
        repeat(2) { press3(ENTER); advance(120) }
        assertTrue(got.isEmpty())
        advance(GestureEngine.DOUBLE_MS)
        assertEquals(listOf(Gesture.Double(ENTER)), got)
    }

    @Test fun withATripleOnePressIsStillAPress() {
        press3(ENTER)
        advance(GestureEngine.DOUBLE_MS)
        assertEquals(listOf(Gesture.Press(ENTER)), got)
    }

    /** DJ-5: four count only while Auto DJ plays. */
    private var four = false
    private val quads = GestureEngine({ GestureEngine.Timings() }, doubleCapable = { it == ENTER }, clock = clock,
        emit = { got += it }, tripleCapable = { it == ENTER }, quadCapable = { four && it == ENTER })
    private fun press4(times: Int) = repeat(times) { quads.onKey(ENTER, true); advance(30); quads.onKey(ENTER, false); if (it < times - 1) advance(120) }

    @Test fun fourPressesAreOneGestureOnlyWhereTheyMeanSomething() {
        press4(3)
        assertEquals("three at once, as ever", listOf(Gesture.Triple(ENTER)), got)
        got.clear(); advance(1_000)
        press4(4)
        advance(1_000)
        assertEquals(listOf(Gesture.Triple(ENTER), Gesture.Press(ENTER)), got)
        got.clear()
        four = true
        press4(4)
        assertEquals("at once, on the fourth", listOf(Gesture.Quad(ENTER)), got)
        advance(1_000)
        assertEquals(1, got.size)
    }

    @Test fun whereFourCountThreeWaitForOneMoreAndFewerDoNotChange() {
        four = true
        press4(3)
        advance(GestureEngine.DOUBLE_MS - 1)
        assertTrue(got.isEmpty())
        advance(1)
        assertEquals(listOf(Gesture.Triple(ENTER)), got)
        for ((n, g) in listOf(1 to Gesture.Press(ENTER), 2 to Gesture.Double(ENTER))) for (on in listOf(false, true)) {
            four = on; got.clear(); advance(1_000)
            press4(n)
            advance(GestureEngine.DOUBLE_MS - 1)
            assertTrue(got.isEmpty())
            advance(1)
            assertEquals(listOf(g), got)
        }
    }

    @Test fun aLongFourthPressIsThreeAndAHold() {
        four = true
        press4(3)
        advance(120)
        quads.onKey(ENTER, true)
        advance(700)
        quads.onKey(ENTER, false)
        advance(1_000)
        assertEquals(listOf(Gesture.Triple(ENTER), Gesture.Hold(ENTER)), got)
    }

    @Test fun aShortPressOfAPlainKeyIsAPressAtOnce() {
        press(BACK)
        assertEquals(listOf(Gesture.Press(BACK)), got)
    }

    @Test fun aDoubleCapableKeysPressWaitsForASecond() {
        press(ENTER)
        assertTrue(got.isEmpty())
        advance(GestureEngine.DOUBLE_MS)
        assertEquals(listOf(Gesture.Press(ENTER)), got)
    }

    @Test fun twoQuickPressesAreADouble() {
        press(ENTER)
        advance(100)
        press(ENTER)
        advance(1_000)
        assertEquals(listOf(Gesture.Double(ENTER)), got)
    }

    @Test fun twoSlowPressesAreTwoPresses() {
        press(ENTER)
        advance(GestureEngine.DOUBLE_MS + 10)
        press(ENTER)
        advance(1_000)
        assertEquals(listOf(Gesture.Press(ENTER), Gesture.Press(ENTER)), got)
    }

    @Test fun holdingFiresTheHoldWhileStillDownAndTheUpDoesNothing() {
        engine.onKey(ENTER, true)
        advance(GestureEngine.HOLD_MS)
        assertEquals(listOf(Gesture.Hold(ENTER)), got)
        advance(2_000)
        engine.onKey(ENTER, false)
        advance(1_000)
        assertEquals(listOf(Gesture.Hold(ENTER)), got)
    }

    @Test fun theCarsLongPressFlagIsAHoldAtOnce() {
        engine.onKey(BACK, true)
        advance(100)
        engine.onKey(BACK, true, carLongPress = true)
        engine.onKey(BACK, true, carLongPress = true)
        engine.onKey(BACK, false, carLongPress = true)
        advance(2_000)
        assertEquals(listOf(Gesture.Hold(BACK)), got)
    }

    @Test fun aFlagOnlyOnTheUpIsAHold() {
        engine.onKey(BACK, true)
        engine.onKey(BACK, false, carLongPress = true)
        advance(2_000)
        assertEquals(listOf(Gesture.Hold(BACK)), got)
    }

    @Test fun aFlaggedUpWithNoDownIsAHold() {
        engine.onKey(ENTER, false, carLongPress = true)
        advance(2_000)
        assertEquals(listOf(Gesture.Hold(ENTER)), got)
    }

    @Test fun repeatedDownsKeepTheFirstDownsTime() {
        engine.onKey(BACK, true)
        advance(300)
        engine.onKey(BACK, true)
        advance(300)
        assertEquals(listOf(Gesture.Hold(BACK)), got)
    }

    @Test fun aLostUpIsForgotten() {
        engine.onKey(BACK, true)
        advance(GestureEngine.HOLD_MS) // a hold fires
        advance(GestureEngine.STALE_MS + 1) // the up never came
        got.clear()
        press(BACK)
        assertEquals(listOf(Gesture.Press(BACK)), got)
    }

    @Test fun aTurnWhileAKeyIsDownIsAHoldAndTurn() {
        engine.onKey(ENTER, true)
        advance(100)
        assertTrue(engine.onTurn(2))
        assertTrue(engine.onTurn(-1))
        engine.onKey(ENTER, false)
        advance(1_000)
        assertEquals(listOf(Gesture.HoldTurn(ENTER, 2), Gesture.HoldTurn(ENTER, -1)), got)
    }

    @Test fun aTurnWithNoKeyDownMovesTheRing() {
        assertFalse(engine.onTurn(1))
        assertTrue(got.isEmpty())
    }

    @Test fun aTurnAfterTheHoldFiredStillBelongsToTheHold() {
        engine.onKey(ENTER, true)
        advance(GestureEngine.HOLD_MS + 100)
        assertTrue(engine.onTurn(1))
        engine.onKey(ENTER, false)
        assertEquals(listOf(Gesture.Hold(ENTER), Gesture.HoldTurn(ENTER, 1)), got)
    }

    @Test fun timingsComeFromTheSettings() {
        val fast = GestureEngine({ GestureEngine.Timings(holdMs = 200, doubleMs = 100) }, { it == ENTER }, clock) { got += it }
        fast.onKey(ENTER, true)
        advance(200)
        assertEquals(listOf(Gesture.Hold(ENTER)), got)
    }

    @Test fun keysAreIndependent() {
        engine.onKey(BACK, true)
        press(ENTER)
        advance(GestureEngine.DOUBLE_MS)
        assertEquals(listOf(Gesture.Press(ENTER)), got)
        advance(GestureEngine.HOLD_MS)
        assertEquals(listOf(Gesture.Press(ENTER), Gesture.Hold(BACK)), got)
    }

    @Test fun aTurnWhileAKeyThatTakesNoTurnIsDownMovesTheRing() {
        engine.onKey(BACK, true)
        assertFalse(engine.onTurn(1) { it == ENTER })
        engine.onKey(BACK, false)
        assertEquals(listOf(Gesture.Press(BACK)), got)
    }

    /** KA-2: a key that presses on its down (the knob's push in a list or on the letter ring). */
    private var onDown = true
    private val selecting = GestureEngine({ GestureEngine.Timings() }, doubleCapable = { it == ENTER }, clock = clock,
        pressOnDown = { it == ENTER && onDown }, emit = { got += it })

    @Test fun aPushThatSelectsActsOnItsDownAndItsUpDoesNothing() {
        selecting.onKey(ENTER, true)
        assertEquals("at once, before the up and before any double wait", listOf<Gesture>(Gesture.Press(ENTER)), got)
        advance(1_000) // longer than a hold
        selecting.onKey(ENTER, false)
        advance(1_000)
        assertEquals(listOf<Gesture>(Gesture.Press(ENTER)), got)
    }

    /** The owner's typing bug: a push, then turns 0 to 300 ms after it: the push is first and the turns are the ring's. */
    @Test fun turnsRightAfterThePushAreTheRingsNotAHoldAndTurn() {
        for (gap in listOf(0L, 50L, 120L, 200L, 300L)) {
            got.clear()
            selecting.onKey(ENTER, true)
            advance(gap)
            assertFalse("a turn $gap ms after the push, still down, is not the push's", selecting.onTurn(1))
            selecting.onKey(ENTER, false)
            assertFalse(selecting.onTurn(1))
            advance(500)
            assertEquals("gap $gap", listOf<Gesture>(Gesture.Press(ENTER)), got)
        }
    }

    @Test fun whereAPushDoesNotSelectTheDoubleAndHoldAreAsBefore() {
        onDown = false
        selecting.onKey(ENTER, true); advance(50); selecting.onKey(ENTER, false)
        assertTrue("waits for a second push", got.isEmpty())
        advance(300)
        assertEquals(listOf<Gesture>(Gesture.Press(ENTER)), got)
        got.clear()
        selecting.onKey(ENTER, true)
        assertTrue("held: a turn is the hold's", selecting.onTurn(1))
        assertEquals(listOf<Gesture>(Gesture.HoldTurn(ENTER, 1)), got)
    }
}

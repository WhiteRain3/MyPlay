package net.prototux.aare.video

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** FP-1: the first press after connecting (the car screen still in touch mode) must act at once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarKeyDispatchTest {
    private class FakeWindow(var touch: Boolean = true, val canLeave: Boolean = true, val uses: Boolean = true) : CarKeyWindow {
        val got = ArrayList<Pair<Int, Int>>()
        var leaves = 0
        override val inTouchMode get() = touch
        override fun leaveTouchMode() { leaves++; if (canLeave) touch = false }
        override fun dispatch(event: KeyEvent): Boolean { got += event.action to event.keyCode; return uses }
    }

    private fun down(code: Int) = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0)
    private fun up(code: Int) = KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0)

    @Test fun theFirstPushLeavesTouchModeAndStillActs() {
        val w = FakeWindow()
        assertTrue(dispatchCarKey(w, down(KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue(dispatchCarKey(w, up(KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(w.touch)
        assertEquals(1, w.leaves)
        // Both the press and its release reach the screen: no release without a press.
        assertEquals(listOf(KeyEvent.ACTION_DOWN to KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_UP to KeyEvent.KEYCODE_DPAD_CENTER), w.got)
    }

    @Test fun theFirstTurnLeavesTouchModeAndReachesTheScreen() {
        val w = FakeWindow()
        dispatchCarKey(w, down(KeyEvent.KEYCODE_TAB))
        assertEquals(listOf(KeyEvent.ACTION_DOWN to KeyEvent.KEYCODE_TAB), w.got)
    }

    @Test fun leavingTouchModeCountsAsUsedForTheTouchpad() {
        // The touchpad measures its next swipe from here when a key was used.
        val w = FakeWindow(uses = false)
        assertTrue(dispatchCarKey(w, down(KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertFalse(dispatchCarKey(w, down(KeyEvent.KEYCODE_DPAD_RIGHT)))
    }

    @Test fun aRefusedSwitchStillDeliversEveryKey() {
        val w = FakeWindow(canLeave = false)
        repeat(3) { dispatchCarKey(w, down(KeyEvent.KEYCODE_DPAD_DOWN)) }
        assertEquals(3, w.got.size)
        assertEquals(3, w.leaves)
    }

    @Test fun otherKeysNeverLeaveTouchMode() {
        val w = FakeWindow()
        dispatchCarKey(w, down(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertTrue(w.touch)
        assertEquals(0, w.leaves)
        assertEquals(1, w.got.size)
    }

    @Test fun outOfTouchModeNothingChanges() {
        val w = FakeWindow(touch = false)
        dispatchCarKey(w, down(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(0, w.leaves)
        assertEquals(1, w.got.size)
    }
}

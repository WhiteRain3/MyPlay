package net.prototux.aare.car

import android.view.KeyEvent
import net.prototux.aare.car.PlayerKnob.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** KP-1: the knob as a phone app's video player. */
class PlayerKnobTest {
    private val step = 10_000L
    private fun PlayerKnob.press(code: Int, t: Long, shift: Boolean = false, player: Boolean = true): Action {
        val a = key(code, shift, true, t, player, step)
        key(code, shift, false, t + 20, player, step)
        return a
    }

    @Test fun aPushWaitsForASecondThenPlaysOrPauses() {
        val k = PlayerKnob()
        assertEquals(Action.None, k.press(KeyEvent.KEYCODE_DPAD_CENTER, 1_000))
        assertEquals(Action.None, k.due(1_200)) // still within the double window
        assertEquals(Action.PlayPause, k.due(1_301))
        assertEquals(Action.None, k.due(1_400)) // once only
    }

    @Test fun aDoublePushGoesToFocusMode() {
        val k = PlayerKnob()
        k.press(KeyEvent.KEYCODE_DPAD_CENTER, 1_000)
        assertEquals(Action.ToFocus, k.press(KeyEvent.KEYCODE_DPAD_CENTER, 1_200))
        assertEquals(PlayerKnob.Mode.FOCUS, k.mode)
        assertEquals("no play or pause after it", Action.None, k.due(2_000))
    }

    @Test fun aTurnSeeksBackAndOn() {
        val k = PlayerKnob()
        assertEquals(Action.Seek(10_000), k.press(KeyEvent.KEYCODE_TAB, 0))
        assertEquals(Action.Seek(-10_000), k.press(KeyEvent.KEYCODE_TAB, 100, shift = true))
        assertEquals(Action.Seek(-10_000), k.press(KeyEvent.KEYCODE_DPAD_LEFT, 200))
        assertEquals(Action.Seek(10_000), k.press(KeyEvent.KEYCODE_DPAD_RIGHT, 300))
    }

    @Test fun upOrDownGoesToFocusAndIdleComesBack() {
        val k = PlayerKnob()
        assertEquals(Action.ToFocus, k.press(KeyEvent.KEYCODE_DPAD_DOWN, 0))
        // In focus mode every key is the walker's.
        assertEquals(Action.Pass, k.press(KeyEvent.KEYCODE_TAB, 1_000))
        assertEquals(Action.Pass, k.press(KeyEvent.KEYCODE_DPAD_CENTER, 2_000))
        assertFalse(k.idle(9_000, player = true)) // 7 s since the last input
        assertTrue(k.idle(10_020, player = true))
        assertEquals(PlayerKnob.Mode.PLAYER, k.mode)
        assertEquals(Action.Seek(10_000), k.press(KeyEvent.KEYCODE_TAB, 10_100))
    }

    @Test fun noSessionOrBackPassesAsBefore() {
        val k = PlayerKnob()
        assertEquals(Action.Pass, k.press(KeyEvent.KEYCODE_DPAD_CENTER, 0, player = false))
        assertEquals(Action.Pass, k.press(KeyEvent.KEYCODE_BACK, 100))
    }

    @Test fun anUpFollowsItsDown() {
        val k = PlayerKnob()
        k.key(KeyEvent.KEYCODE_DPAD_DOWN, false, true, 0, true, step) // to focus
        // The down was the player's: its up is too, not the walker's.
        assertEquals(Action.None, k.key(KeyEvent.KEYCODE_DPAD_DOWN, false, false, 50, true, step))
        // The next down, in focus mode, is the walker's, and so is its up.
        assertEquals(Action.Pass, k.key(KeyEvent.KEYCODE_DPAD_DOWN, false, true, 100, true, step))
        assertEquals(Action.Pass, k.key(KeyEvent.KEYCODE_DPAD_DOWN, false, false, 150, true, step))
    }

    @Test fun pausedStaysThePlayerForAWhile() {
        assertTrue(PlayerKnob.isPlayer(playing = true, lastPlayingAt = -1, now = 0))
        assertTrue(PlayerKnob.isPlayer(playing = false, lastPlayingAt = 0, now = PlayerKnob.PAUSED_KEEP_MS))
        assertFalse(PlayerKnob.isPlayer(playing = false, lastPlayingAt = 0, now = PlayerKnob.PAUSED_KEEP_MS + 1))
        assertFalse(PlayerKnob.isPlayer(playing = false, lastPlayingAt = -1, now = 0))
    }

    @Test fun seekStaysInsideTheVideo() {
        assertEquals(25_000, PlayerKnob.seekTarget(10_000, 1_000, playing = true, durationMs = 60_000, deltaMs = 10_000, nowMs = 6_000))
        assertEquals(0, PlayerKnob.seekTarget(4_000, 0, playing = false, durationMs = 60_000, deltaMs = -10_000, nowMs = 0))
        assertEquals(60_000, PlayerKnob.seekTarget(55_000, 0, playing = false, durationMs = 60_000, deltaMs = 10_000, nowMs = 0))
    }

    @Test fun wakeOnlyWhenTheControlsAreHidden() {
        assertTrue(PlayerKnob.shouldWake(serviceReads = true, controlsShown = false, lastWakeAt = -1, now = 0))
        assertFalse("a tap would hide them", PlayerKnob.shouldWake(true, controlsShown = true, lastWakeAt = -1, now = 0))
        assertFalse(PlayerKnob.shouldWake(true, false, lastWakeAt = 0, now = 300))
        assertTrue(PlayerKnob.shouldWake(true, false, lastWakeAt = 0, now = 800))
        assertFalse(PlayerKnob.shouldWake(false, false, lastWakeAt = 0, now = 2_000))
        assertTrue(PlayerKnob.shouldWake(false, false, lastWakeAt = 0, now = 3_000))
    }

    @Test fun playerControlsByTheirLabels() {
        assertTrue(PlayerKnob.isPlayerControl("Pause video", null))
        assertTrue(PlayerKnob.isPlayerControl("Play", null))
        assertTrue(PlayerKnob.isPlayerControl(null, "com.google.android.youtube:id/player_control_play_pause_replay_button"))
        assertFalse(PlayerKnob.isPlayerControl("Play all", null))
        assertFalse(PlayerKnob.isPlayerControl("Search", "com.google.android.youtube:id/menu_item_1"))
    }

    @Test fun clock() {
        assertEquals("4:05", PlayerKnob.clock(245_000))
        assertEquals("1:02:03", PlayerKnob.clock(3_723_000))
    }

    /** The Reviewer's KP-1 HOLD: never wake a paused video's controls, nor tap its centre. */
    @Test fun wakeOnlyAPlayingVideoAndNeverTheCentre() {
        assertFalse(PlayerKnob.mayWake(hasSession = true, playing = false, videoApp = true))
        assertTrue(PlayerKnob.mayWake(hasSession = true, playing = true, videoApp = false))
        assertTrue(PlayerKnob.mayWake(hasSession = false, playing = false, videoApp = true))
        assertFalse(PlayerKnob.mayWake(hasSession = false, playing = false, videoApp = false))
        val (x, y) = PlayerKnob.wakePoint(1000, 600)
        assertEquals(500f, x)
        assertTrue("above the central band", y < 600 * 0.4f)
    }
}

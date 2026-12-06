package net.prototux.aare.ui.car

import android.view.KeyEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import net.prototux.aare.media.PlaybackInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** KP-1 (the Reviewer's HOLD): the knob's wake tap never plays a paused video again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostedPlayerTest {
    private var taps = 0
    private var walked = 0
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val knob = HostedKnob(
        read = { _, _ -> emptyList() }, inputFocus = { null }, serviceOn = { false }, displayId = { 5 },
        sendKey = {}, tap = { _, _ -> },
    )

    private fun player(videoApp: Boolean = true) = HostedPlayer(
        "com.example.video", knob, playPause = { true }, seekBy = { true }, seekStepMs = { 10_000 },
        wakeTap = { taps++ }, videoApp = videoApp,
    )

    private fun info(playing: Boolean) = PlaybackInfo("com.example.video", "t", "", "", null, playing, 0, 60_000, 0)

    private fun HostedPlayer.down(code: Int, t: Long) = intercept(scope, code, false, true, t) { walked++; true }

    @Test fun pausedAndToFocusWithoutTheServiceDoesNotTap() {
        val p = player()
        p.sessionChanged(info(playing = true))
        p.sessionChanged(info(playing = false)) // paused by the knob a moment ago
        p.down(KeyEvent.KEYCODE_DPAD_DOWN, android.os.SystemClock.uptimeMillis())
        assertEquals(0, taps)
        // In focus mode, keys go to the walker and still don't tap.
        p.down(KeyEvent.KEYCODE_TAB, android.os.SystemClock.uptimeMillis() + 5_000)
        assertEquals(0, taps)
        assertEquals(1, walked)
    }

    @Test fun playingAndToFocusWakesOnce() {
        val p = player()
        p.sessionChanged(info(playing = true))
        p.down(KeyEvent.KEYCODE_DPAD_DOWN, android.os.SystemClock.uptimeMillis())
        assertEquals(1, taps)
    }

    @Test fun noSessionWakesOnlyAVideoApp() {
        val p = player(videoApp = false)
        p.down(KeyEvent.KEYCODE_TAB, android.os.SystemClock.uptimeMillis())
        assertEquals(0, taps)
        assertEquals(1, walked)
    }
}

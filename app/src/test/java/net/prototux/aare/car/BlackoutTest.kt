package net.prototux.aare.car

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.prototux.aare.Settings
import net.prototux.aare.host.BlackoutGate
import net.prototux.aare.host.BlackoutMemory
import net.prototux.aare.host.CarRuntime
import net.prototux.aare.media.MediaApp
import net.prototux.aare.media.MediaHub
import net.prototux.aare.media.PlaybackInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** BO-1: Blackout: the first input only wakes; calls and messages wake; the dark survives only a quick reconnect. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BlackoutTest {
    private class FakeMedia : MediaHub {
        var playPauses = 0
        override val apps = MutableStateFlow<List<MediaApp>>(emptyList())
        override val playback: StateFlow<PlaybackInfo?> = MutableStateFlow(null)
        override fun select(app: MediaApp) {}
        override fun playPause() { playPauses++ }
        override fun next() {}
        override fun previous() {}
        override fun pause() {}
        @Composable override fun Screen(app: MediaApp, driving: Boolean, modifier: Modifier) {}
        override fun release() {}
    }

    private class FakeHost : CarInputs.Host {
        override var hasScreen = true
        override var closed = false
        val events = ArrayList<KeyEvent>()
        override fun dispatchKey(event: KeyEvent) { events += event }
        override fun screenBack() = false
        override fun exitToCar() {}
    }

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val settings = Settings(context)
    private val media = FakeMedia()
    private val host = FakeHost()
    private val main = Handler(Looper.getMainLooper())
    private val runtime by lazy { CarRuntime(context, CoroutineScope(Dispatchers.Unconfined), settings, media, ownsMedia = false, primary = false) }
    private val inputs by lazy { CarInputs(context, settings, runtime, media, main, host) }

    private fun tap(code: Int) { inputs.key(code, true); inputs.key(code, false) }
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun settle() = idle(settings.gestureTimings.doubleMs * 3 + 50)

    // ---------------------------------------------------------------- the gate alone

    private var dark = true
    private var wakes = 0
    private var clock = 1_000L
    private val gate = BlackoutGate({ dark }, { dark = false; wakes++ }, { clock })

    @Test fun aKeyOnlyWakesAndItsReleaseIsSwallowedToo() {
        assertTrue(gate.key(23, down = true))
        assertFalse(dark); assertEquals(1, wakes)
        assertTrue("its release", gate.key(23, down = false))
        assertFalse("the next press acts", gate.key(23, down = true))
        assertFalse(gate.key(23, down = false))
    }

    @Test fun aReleaseOfAKeyPressedBeforeTheDarkGoesThrough() {
        assertFalse(gate.key(66, down = false))
        assertTrue("it doesn't wake", dark)
    }

    @Test fun aKnobTurnOnlyWakesAndTheRestOfThatFlickToo() {
        assertTrue(gate.turn())
        assertFalse(dark)
        clock += 150
        assertTrue("the same flick", gate.turn())
        clock += BlackoutGate.SETTLE_MS
        assertFalse("a later turn acts", gate.turn())
    }

    @Test fun aTouchOnlyWakesToItsLift() {
        assertTrue(gate.touch(MotionEvent.ACTION_DOWN))
        assertFalse(dark)
        assertTrue(gate.touch(MotionEvent.ACTION_MOVE))
        assertTrue(gate.touch(MotionEvent.ACTION_UP))
        assertFalse("the next touch acts", gate.touch(MotionEvent.ACTION_DOWN))
        assertFalse(gate.touch(MotionEvent.ACTION_UP))
    }

    @Test fun aTouchpadReportOnlyWakes() {
        assertTrue(gate.touchpad())
        assertFalse(dark)
        clock += BlackoutGate.SETTLE_MS
        assertFalse(gate.touchpad())
    }

    @Test fun awakeNothingIsTaken() {
        dark = false
        assertFalse(gate.key(23, true)); assertFalse(gate.key(23, false))
        assertFalse(gate.turn())
        assertFalse(gate.touch(MotionEvent.ACTION_DOWN))
        assertEquals(0, wakes)
    }

    // ---------------------------------------------------------------- reconnects

    @Test fun darkAgainOnlyOnAQuickReconnectOfADarkLink() {
        BlackoutMemory.linkDropped(dark = true, nowMs = 10_000)
        assertTrue(BlackoutMemory.startDark(10_000 + 30_000))
        assertFalse("asked once", BlackoutMemory.startDark(10_000 + 31_000))
        BlackoutMemory.linkDropped(dark = true, nowMs = 50_000)
        assertFalse("a fresh connect later", BlackoutMemory.startDark(50_000 + BlackoutMemory.KEEP_MS + 1))
        BlackoutMemory.linkDropped(dark = false, nowMs = 90_000)
        assertFalse("awake when it dropped", BlackoutMemory.startDark(91_000))
    }

    // ---------------------------------------------------------------- the car's input path

    @Test fun onTheCarAPushOnlyWakesThenTheNextActs() {
        runtime.setBlackout(true)
        tap(KeyEvent.KEYCODE_DPAD_CENTER)
        settle()
        assertFalse(runtime.ui.blackout)
        assertTrue("nothing reached the screen", host.events.isEmpty())
        tap(KeyEvent.KEYCODE_DPAD_CENTER)
        settle()
        assertTrue(host.events.isNotEmpty())
    }

    /** KA-2 (#4): the wheel's media keys act at once and leave the screen dark. */
    @Test fun aMediaKeyActsAndTheScreenStaysDark() {
        runtime.setBlackout(true)
        tap(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        settle()
        assertTrue("still dark", runtime.ui.blackout)
        assertEquals("the music paused", 1, media.playPauses)
        assertFalse(gate.key(KeyEvent.KEYCODE_MEDIA_NEXT, true))
        assertTrue("the gate doesn't wake on it", dark)
    }

    @Test fun onTheCarAKnobTurnOnlyWakes() {
        runtime.setBlackout(true)
        inputs.rotary(1)
        assertFalse(runtime.ui.blackout)
        assertTrue(host.events.isEmpty())
        idle(BlackoutGate.SETTLE_MS + 10)
        inputs.rotary(1)
        assertTrue(host.events.isNotEmpty())
    }

    @Test fun aButtonGivenBlackoutTurnsTheScreenDark() {
        settings.myplayButtons = ButtonTable.encodeOverrides(mapOf((ButtonTable.Control.BACK to ButtonTable.Gesture.HOLD) to ButtonAction.BLACKOUT))
        inputs.key(KeyEvent.KEYCODE_BACK, true)
        idle(settings.gestureTimings.holdMs + 50)
        inputs.key(KeyEvent.KEYCODE_BACK, false)
        settle()
        assertTrue("the hold's release doesn't wake it", runtime.ui.blackout)
    }

    @Test fun aMessageOrAnAskedNoticeWakesAPassingNoteDoesNot() {
        runtime.setBlackout(true)
        runtime.notice("Saved", "A picture of the car screen")
        assertTrue("a passing note leaves it dark", runtime.ui.blackout)
        runtime.notice("Anna K.", "Running late", message = true)
        assertFalse("a message wakes", runtime.ui.blackout)
        runtime.setBlackout(true)
        runtime.notice("Call 112?", "Asked by Maps", actions = listOf("Call" to {}))
        assertFalse("a notice with buttons wakes", runtime.ui.blackout)
    }

    /** The Reviewer's low (BO-1): from off the main thread the change is posted to it, never written there. */
    @Test fun aWakeFromAnotherThreadIsMadeOnTheMainThread() {
        runtime.setBlackout(true)
        val t = Thread { runtime.setBlackout(false) }
        t.start(); t.join()
        assertTrue("not written from the other thread", runtime.ui.blackout)
        idle(10)
        assertFalse("made on the main thread", runtime.ui.blackout)
    }
}

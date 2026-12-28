package net.prototux.aare.car

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.prototux.aare.Settings
import net.prototux.aare.host.CarRuntime
import net.prototux.aare.media.MediaApp
import net.prototux.aare.media.MediaHub
import net.prototux.aare.media.PlaybackInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * MyPlay (Preview): the car's input path on a CarRuntime without a car, as CarSession runs it:
 * the screen guard for media keys, plain keys to the screen, the knob's turns, remaps, learned
 * buttons, the button table's press / double / triple, and the car's own keys.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarInputsTest {
    private class FakeMedia : MediaHub {
        var playPauses = 0; var nexts = 0; var previouses = 0; var pauses = 0
        override val apps = MutableStateFlow<List<MediaApp>>(emptyList())
        override val playback: StateFlow<PlaybackInfo?> = MutableStateFlow(null)
        override fun select(app: MediaApp) {}
        override fun playPause() { playPauses++ }
        override fun next() { nexts++ }
        override fun previous() { previouses++ }
        override fun pause() { pauses++ }
        @Composable override fun Screen(app: MediaApp, driving: Boolean, modifier: Modifier) {}
        override fun release() {}
    }

    private class FakeHost : CarInputs.Host {
        override var hasScreen = true
        override var closed = false
        val events = ArrayList<KeyEvent>()
        var exits = 0
        override fun dispatchKey(event: KeyEvent) { events += event }
        override fun screenBack() = false
        override fun exitToCar() { exits++ }
    }

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val settings = Settings(context)
    private val media = FakeMedia()
    private val host = FakeHost()
    private val main = Handler(Looper.getMainLooper())

    /** Built after a test's settings: CarInputs reads them when made, as a session does. */
    private val runtime by lazy { CarRuntime(context, CoroutineScope(Dispatchers.Unconfined), settings, media, ownsMedia = false, primary = false) }
    private val inputs by lazy { CarInputs(context, settings, runtime, media, main, host) }

    /** KA-4: the overlay registry is the car screen's, shared: each test starts with none. */
    @org.junit.Before fun noOverlays() {
        net.prototux.aare.ui.car.CarOverlays.open.clear()
        net.prototux.aare.ui.car.CarOverlays.focusShown = false
        net.prototux.aare.ui.car.CarOverlays.clearFocus = null
    }

    private fun tap(code: Int) { inputs.key(code, true); inputs.key(code, false) }
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun settle() = idle(settings.gestureTimings.doubleMs * 3 + 50)
    private fun codes() = host.events.map { it.keyCode to it.action }

    @Test fun aMediaKeyWaitsForTheCarScreen() {
        host.hasScreen = false
        tap(KeyEvent.KEYCODE_MEDIA_NEXT)
        assertEquals(0, media.nexts)
        host.hasScreen = true
        tap(KeyEvent.KEYCODE_MEDIA_NEXT)
        assertEquals(1, media.nexts)
    }

    @Test fun aPlainKeyGoesToTheScreenAsItself() {
        tap(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_UP to KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP to KeyEvent.ACTION_UP), codes())
    }

    @Test fun theKnobsTurnsMoveTheFocusWithTab() {
        inputs.rotary(2)
        assertEquals(4, host.events.size)
        assertTrue(host.events.all { it.keyCode == KeyEvent.KEYCODE_TAB && !it.isShiftPressed })
        host.events.clear()
        inputs.rotary(-1)
        assertEquals(listOf(KeyEvent.KEYCODE_TAB to KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB to KeyEvent.ACTION_UP), codes())
        assertTrue(host.events.all { it.isShiftPressed })
    }

    @Test fun aRemapWinsOverTheKeysOwnAction() {
        settings.carKeyMap = mapOf(KeyEvent.KEYCODE_MEDIA_NEXT to CarKeyAction.PREVIOUS.id)
        tap(KeyEvent.KEYCODE_MEDIA_NEXT)
        assertEquals(0, media.nexts)
        assertEquals(1, media.previouses)
    }

    @Test fun aLearnedButtonDoesItsActionOnRelease() {
        settings.myplayLearnedButtons = mapOf(KeyEvent.KEYCODE_BUTTON_1 to ButtonAction.PLAY_PAUSE)
        inputs.key(KeyEvent.KEYCODE_BUTTON_1, true)
        assertEquals(0, media.playPauses)
        inputs.key(KeyEvent.KEYCODE_BUTTON_1, false)
        assertEquals(1, media.playPauses)
        assertTrue("nothing reaches the screen", host.events.isEmpty())
    }

    @Test fun aKnobPushPressesTheRingsItemOnceNoSecondPushCame() {
        tap(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("waits for a second push", host.events.isEmpty())
        settle()
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_CENTER to KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER to KeyEvent.ACTION_UP), codes())
    }

    /** FP-2: the single push's wait is the double-press time and no longer (250 ms by default). */
    @Test fun aSinglePushWaitsExactlyTheDoublePressTime() {
        val wait = settings.gestureTimings.doubleMs
        assertEquals(250L, wait)
        tap(KeyEvent.KEYCODE_DPAD_CENTER)
        idle(wait - 1)
        assertTrue("still waiting at ${wait - 1} ms", host.events.isEmpty())
        idle(1)
        assertEquals(2, host.events.size)
    }

    /**
     * KA-2: on the letter ring the push types the letter that is ringed when the knob goes down,
     * before its up, and turns that follow 0 to 300 ms later move the ring; they never skip a song.
     */
    @Test fun onTheLetterRingAPushTypesOnItsDownAndTurnsAfterMoveTheRing() {
        runtime.ui.letterRingOpen = true
        for (gap in listOf(0L, 50L, 120L, 200L, 300L)) {
            host.events.clear()
            inputs.key(KeyEvent.KEYCODE_DPAD_CENTER, true)
            assertEquals("at $gap ms: typed on the down", listOf(KeyEvent.KEYCODE_DPAD_CENTER to KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER to KeyEvent.ACTION_UP), codes())
            if (gap > 0) idle(gap)
            inputs.rotary(1)
            inputs.key(KeyEvent.KEYCODE_DPAD_CENTER, false)
            settle()
            assertEquals("at $gap ms", listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_TAB), host.events.map { it.keyCode })
            assertEquals(0, media.nexts); assertEquals(0, media.previouses)
        }
    }


    /** BG-1: a button given "Something went wrong" saves a snapshot on the phone and says so on the car screen. */
    @Test fun aButtonGivenSomethingWentWrongSavesASnapshot() {
        settings.myplayButtons = ButtonTable.encodeOverrides(mapOf((ButtonTable.Control.MENU to ButtonTable.Gesture.HOLD) to ButtonAction.REPORT_PROBLEM))
        val before = net.prototux.aare.ProblemSnapshot.list(context).size
        inputs.key(KeyEvent.KEYCODE_MENU, true); idle(settings.gestureTimings.holdMs + 50); inputs.key(KeyEvent.KEYCODE_MENU, false)
        val until = System.currentTimeMillis() + 5_000
        while (runtime.ui.notices.none { it.text == "Saved, thanks" } && System.currentTimeMillis() < until) { Thread.sleep(20); idle(10) }
        assertTrue(runtime.ui.notices.any { it.title == "Something went wrong" && it.text == "Saved, thanks" })
        assertEquals(before + 1, net.prototux.aare.ProblemSnapshot.list(context).size)
        assertTrue("nothing went to the screen", host.events.isEmpty())
    }

    /** SB-2: "Sub on/off" on a button: the sub off in one press, with its note; never Full bass. */
    @Test fun aButtonGivenSubOnOffTogglesTheSub() {
        settings.myplayButtons = ButtonTable.encodeOverrides(mapOf((ButtonTable.Control.MENU to ButtonTable.Gesture.HOLD) to ButtonAction.SUB_TOGGLE))
        val sent = mutableListOf<String>()
        runtime.sub = object : net.prototux.aare.sub.SubControls {
            override val lastCommandAtMs = 0L
            override fun setSub(on: Boolean, done: (net.prototux.aare.sub.SubResult) -> Unit) { sent += "sub:$on"; done(net.prototux.aare.sub.SubResult.OK) }
            override fun nudgeBass(delta: Int, done: (net.prototux.aare.sub.SubResult) -> Unit) { sent += "bass" }
            override fun setBypass(on: Boolean, done: (net.prototux.aare.sub.SubResult) -> Unit) { sent += "bypass" }
            override fun applyPreset(index: Int, done: (net.prototux.aare.sub.SubResult) -> Unit) { sent += "preset" }
            override fun reconnect(done: (net.prototux.aare.sub.SubResult) -> Unit) {}
        }
        fun state(on: Boolean, connection: net.prototux.aare.sub.SubState.Connection = net.prototux.aare.sub.SubState.Connection.CONNECTED) =
            net.prototux.aare.sub.SubState(connection, on, 60, false, true, 0, true, true, emptyList(), -1)
        fun hold() { inputs.key(KeyEvent.KEYCODE_MENU, true); idle(settings.gestureTimings.holdMs + 50); inputs.key(KeyEvent.KEYCODE_MENU, false); settle() }
        runtime.ui.sub = state(on = true)
        hold()
        assertEquals(listOf("sub:false"), sent)
        assertTrue(runtime.ui.notices.any { it.title == "Sub" && it.text == "Off" })
        runtime.ui.sub = state(on = false)
        hold()
        assertEquals(listOf("sub:false", "sub:true"), sent)
        // Out of reach, or no AudiSub: said, nothing sent.
        runtime.ui.sub = state(on = true, connection = net.prototux.aare.sub.SubState.Connection.OUT_OF_RANGE)
        hold()
        runtime.ui.sub = null
        hold()
        assertEquals(2, sent.size)
        assertTrue(runtime.ui.notices.any { it.text == "Sub not connected" })
    }

    /** KA-4: a short Menu closes the top overlay (as Back does) and does nothing else; with none open, its job. */
    @Test fun menuClosesTheTopOverlayFirst() {
        val overlays = net.prototux.aare.ui.car.CarOverlays
        overlays.open.add("sub sheet")
        tap(KeyEvent.KEYCODE_MENU); settle()
        assertEquals("Menu went back, not to the apps", net.prototux.aare.ui.car.CarScreen.Dashboard, runtime.ui.screen)
        assertTrue(net.prototux.aare.DiagLog.lines.value.last().endsWith("press: closes sub sheet"))
        overlays.open.clear()
        tap(KeyEvent.KEYCODE_MENU); settle()
        assertEquals("then its own job: the apps", net.prototux.aare.ui.car.CarScreen.Launcher, runtime.ui.screen)
    }

    /** FC-1: with nothing open, a short Back or Menu only hides the focus ring; the next one does its job. */
    @Test fun backOrMenuHidesTheFocusRingFirst() {
        val overlays = net.prototux.aare.ui.car.CarOverlays
        var cleared = 0
        overlays.clearFocus = { cleared++; overlays.focusShown = false }
        overlays.focusShown = true
        tap(KeyEvent.KEYCODE_MENU); settle()
        assertEquals(1, cleared)
        assertEquals(net.prototux.aare.ui.car.CarScreen.Dashboard, runtime.ui.screen)
        overlays.focusShown = true
        tap(KeyEvent.KEYCODE_BACK); settle()
        assertEquals(2, cleared)
        tap(KeyEvent.KEYCODE_MENU); settle()
        assertEquals("nothing shows: Menu's own job", net.prototux.aare.ui.car.CarScreen.Launcher, runtime.ui.screen)
        // An open overlay comes before the ring.
        overlays.focusShown = true
        overlays.open.add("lyrics")
        tap(KeyEvent.KEYCODE_BACK); settle()
        assertEquals(2, cleared)
    }

    @Test fun theOrder() {
        val o = net.prototux.aare.ui.car.CarOverlays
        assertEquals(net.prototux.aare.ui.car.CarOverlays.Step.CLOSE_OVERLAY, o.step(overlayOpen = true, focusShown = true))
        assertEquals(net.prototux.aare.ui.car.CarOverlays.Step.CLOSE_OVERLAY, o.step(overlayOpen = true, focusShown = false))
        assertEquals(net.prototux.aare.ui.car.CarOverlays.Step.CLEAR_FOCUS, o.step(overlayOpen = false, focusShown = true))
        assertEquals(net.prototux.aare.ui.car.CarOverlays.Step.NORMAL, o.step(overlayOpen = false, focusShown = false))
    }

    /** A held Menu is still the assistant's, whatever is open (only a short press closes or hides). */
    @Test fun aHeldMenuIsNotTouched() {
        net.prototux.aare.ui.car.CarOverlays.open.add("sub sheet")
        val before = net.prototux.aare.DiagLog.lines.value.size
        inputs.key(KeyEvent.KEYCODE_MENU, true); idle(settings.gestureTimings.holdMs + 50); inputs.key(KeyEvent.KEYCODE_MENU, false); settle()
        assertTrue(net.prototux.aare.DiagLog.lines.value.drop(before).none { it.contains("closes") })
    }

    /** FP-2: in a MyPlay list a push selects at once; two quick pushes are two selects, not the next song. */
    @Test fun inAListAPushSelectsAtOnce() {
        runtime.ui.pushSelects = true
        tap(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_CENTER to KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER to KeyEvent.ACTION_UP), codes())
        tap(KeyEvent.KEYCODE_DPAD_CENTER)
        settle()
        assertEquals(4, host.events.size)
        assertEquals(0, media.nexts)
    }

    @Test fun twoKnobPushesAreTheNextSong() {
        tap(KeyEvent.KEYCODE_DPAD_CENTER); tap(KeyEvent.KEYCODE_DPAD_CENTER)
        settle()
        assertEquals(1, media.nexts)
        assertTrue(host.events.isEmpty())
    }

    @Test fun threeKnobPushesAreThePreviousSong() {
        repeat(3) { tap(KeyEvent.KEYCODE_DPAD_CENTER) }
        settle()
        assertEquals(1, media.previouses)
        assertEquals(0, media.nexts)
    }

    /** DJ-5: "next" twice is "change now" in Auto DJ; everywhere else four pushes are what they were. */
    @Test fun fourKnobPushesAreNextTwiceOnlyWhileAutoDjIsThePlayer() {
        fun four() { repeat(4) { tap(KeyEvent.KEYCODE_DPAD_CENTER) }; settle() }
        fun counts() = listOf(media.nexts, media.previouses).also { media.nexts = 0; media.previouses = 0 }
        fun player(app: String) { runtime.ui.nowPlaying = net.prototux.aare.ui.car.NowPlaying(app, "x", "", null, true, 0, 1000, 0) }
        val song = net.prototux.aare.dj.Turn(1, net.prototux.aare.dj.DjSong(android.net.Uri.parse("content://x"), "x", null, 1.0, "1"))
        player("media:other")
        four()
        assertEquals(listOf(0, 1), counts())
        net.prototux.aare.dj.Dj.said.value = net.prototux.aare.dj.DjState(on = true, playing = true, now = song)
        try {
            four()
            assertEquals("another player has the car", listOf(0, 1), counts())
            player("media:" + context.packageName)
            four()
            assertEquals(listOf(2, 0), counts())
            repeat(3) { tap(KeyEvent.KEYCODE_DPAD_CENTER) }
            assertEquals("it waits for a fourth", listOf(0, 0), counts())
            settle()
            assertEquals(listOf(0, 1), counts())
            repeat(2) { tap(KeyEvent.KEYCODE_DPAD_CENTER) }
            settle()
            assertEquals(listOf(1, 0), counts())
        } finally { net.prototux.aare.dj.Dj.said.value = net.prototux.aare.dj.DjState() }
        four()
        assertEquals("the audiobooks are the same app", listOf(0, 1), counts())
    }

    @Test fun theWheelsClickIsPlayAndPause() {
        tap(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        settle()
        assertEquals(1, media.playPauses)
    }

    @Test fun theCarsRadioKeyHandsTheScreenBack() {
        tap(CarInputs.KEYCODE_RADIO)
        assertEquals(1, host.exits)
    }

    @Test fun theControlsCodesAreThisCarsButtonTable() {
        val codes = inputs.controlCodes()
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, codes[ButtonTable.Control.KNOB_PUSH])
        assertEquals(KeyEvent.KEYCODE_BACK, codes[ButtonTable.Control.BACK])
        assertEquals(KeyEvent.KEYCODE_MENU, codes[ButtonTable.Control.MENU])
    }

    @Test fun onlyAPreviewRuntimeCanPretendASpeed() {
        val preview = CarRuntime(context, CoroutineScope(Dispatchers.Unconfined), settings, media, ownsMedia = false, primary = false)
        preview.pretendSpeed(72.4f)
        assertEquals(72, preview.ui.pretendSpeed?.kmh)
        preview.pretendSpeed(null)
        assertEquals(null, preview.ui.pretendSpeed?.kmh)
        val session = CarRuntime(context, CoroutineScope(Dispatchers.Unconfined), settings, media, ownsMedia = false, primary = true)
        session.pretendSpeed(50f)
        assertEquals(null, session.ui.pretendSpeed)
    }

    @Test fun aClosedHostRunsNoGestureLeftWaiting() {
        tap(KeyEvent.KEYCODE_DPAD_CENTER)
        host.closed = true
        settle()
        assertTrue(host.events.isEmpty())
    }

    /** DJ-1: the screen on top has Menu and the media keys first; what it leaves goes its usual way, and a ringing call is before it. */
    @Test fun theScreenOnTopHasMenuAndMediaFirst() {
        val keys = net.prototux.aare.ui.car.ScreenKeys
        val got = ArrayList<String>()
        var takes = true
        val screen = net.prototux.aare.ui.car.ScreenKeys.Screen("decks", pushesWait = true, onMenu = { got += "menu"; takes }, onMedia = { got += it.id; takes }) { _, _ -> true }
        keys.add(screen)
        try {
            for (code in listOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS)) { tap(code); settle() }
            assertEquals(listOf("menu", "play_pause", "next", "previous"), got)
            assertEquals(0, media.playPauses + media.nexts + media.previouses)
            takes = false
            for (code in listOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT)) { tap(code); settle() }
            assertEquals(listOf(1, 1), listOf(media.playPauses, media.nexts))
            takes = true
            got.clear()
            runtime.ui.call = net.prototux.aare.ui.car.CarCall(ringing = true, name = "Anna K.", sinceMs = 1L)
            for (code in listOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) { tap(code); settle() }
            assertTrue("$got", got.isEmpty())
        } finally {
            runtime.ui.call = null
            keys.remove(screen)
        }
        tap(KeyEvent.KEYCODE_MEDIA_NEXT); settle()
        assertEquals("gone: as before", 2, media.nexts)
    }

    /** DJ-1: two and three pushes of the knob are the decks' next and previous cue; one still reaches the screen as a push. */
    @Test fun doubleAndTriplePushesReachTheScreenOnTop() {
        val keys = net.prototux.aare.ui.car.ScreenKeys
        val got = ArrayList<String>()
        val screen = net.prototux.aare.ui.car.ScreenKeys.Screen("decks", pushesWait = true, onMedia = { got += it.id; true }) { _, _ -> true }
        keys.add(screen)
        try {
            repeat(2) { tap(KeyEvent.KEYCODE_DPAD_CENTER); idle(60) }
            settle()
            assertEquals(listOf("next"), got)
            repeat(3) { tap(KeyEvent.KEYCODE_DPAD_CENTER); idle(60) }
            settle()
            assertEquals(listOf("next", "previous"), got)
            assertTrue("no push on the way: ${codes()}", host.events.isEmpty())
            tap(KeyEvent.KEYCODE_DPAD_CENTER); settle()
            assertEquals(2, got.size)
            assertEquals(listOf(KeyEvent.KEYCODE_DPAD_CENTER), host.events.map { it.keyCode }.distinct())
            assertEquals(0, media.nexts + media.previouses)
        } finally { keys.remove(screen) }
    }
}

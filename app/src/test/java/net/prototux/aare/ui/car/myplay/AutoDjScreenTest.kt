package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection
import androidx.core.graphics.drawable.IconCompat
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import net.prototux.aare.dj.DjProblem
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.DjState
import net.prototux.aare.dj.MixPlace
import net.prototux.aare.dj.MixStyle
import net.prototux.aare.dj.Move
import net.prototux.aare.dj.Simple
import net.prototux.aare.dj.Thumbed
import net.prototux.aare.dj.Turn
import net.prototux.aare.dj.UpNext
import net.prototux.aare.ui.car.CarCall
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarNotice
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.PadWalkStates
import net.prototux.aare.ui.car.ScreenKeys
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

/** Auto DJ's driving screen, on ORBIT and DECK. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class AutoDjScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val asked = mutableListOf<String>()
    private val flow = MutableStateFlow(DjState())
    private val dj = object : DjControls {
        override val state = flow
        override fun start() { asked += "start" }
        override fun playPause() { asked += "playPause" }
        override fun mixNow() { asked += "mix" }
        override fun turnStyle(step: Int) { asked += "style:$step" }
        override fun thumb(up: Boolean) { asked += if (up) "up" else "down" }
        override fun choose(id: String) { asked += "choose:" + flow.value.upNext.first { it.song.id == id }.song.title }
        override fun notThis(id: String) { flow.value = flow.value.copy(upNext = flow.value.upNext.filter { it.song.id != id }); asked += "not" }
        override fun playNext(song: DjSong) { asked += "play:" + song.title }
        override fun browseNext(query: String, got: (List<net.prototux.aare.dj.DjPick>) -> Unit) = got(listOf(net.prototux.aare.dj.DjPick(song("Far Away"), 120.0, 3, net.prototux.aare.dj.DjPick.Match.GOOD)))
    }

    private fun song(t: String) = DjSong(Uri.parse("content://x/$t"), t, "", 240.0, "1")
    private fun art(a: Int, b: Int): ByteArray {
        val m = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        for (y in 0 until 300) for (x in 0 until 300) m.setPixel(x, y, if (x + y < 300) a else b)
        return ByteArrayOutputStream().also { m.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
    private val first = Turn(1, song("Night Drive"))
    private val second = Turn(2, song("Glass Harbour"))
    private val art1 = art(0xFF3D7DFF.toInt(), 0xFFFF8A3D.toInt())
    private val art2 = art(0xFF18B890.toInt(), 0xFF7B3DF0.toInt())
    private val playing = DjState(on = true, playing = true, now = first, next = second, nextReady = true, art = art1, nextArt = art2,
        position = 170.0, untilMix = 42.0, duration = 240.0, at = 1)
    private val mixing = playing.copy(last = first, lastArt = art1, now = second, art = art2, next = null, nextArt = null, nextReady = false,
        mixing = true, progress = 0.6, mixLeft = 6.4, untilMix = 0.0)

    private fun show(s: DjState, night: Boolean = true, deck: Boolean = false, withRoute: Boolean = false): CarUiState {
        flow.value = s
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
            enginePreview = true
            if (deck) engineLanguage = "deck"
            this.night = night
            djOpen = true
            if (withRoute) trip = route()
        }
        rule.setContent {
            CarTheme(night = state.night, theme = state.theme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                CompositionLocalProvider(LocalDjControls provides dj, LocalEngineSources provides remember(state) { EngineSources.of(state, PadWalkStates.NoActions, context) }) {
                    CarShell(state, PadWalkStates.NoActions, appContent = { _, m -> Box(m.background(Color.DarkGray)) },
                        navMap = { _, m -> Box(m.background(if (night) Color(0xFF0B1318) else Color(0xFFDCE3E8))) })
                }
            }
        }
        rule.waitForIdle()
        return state
    }

    private val engine get() = rule.onNodeWithTag(ENGINE_TAG)
    private fun shot(name: String) {
        rule.waitForIdle()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertEquals(1280 to 720, bmp.width to bmp.height)
        val dir = File("build/reports/myplay-screens/dj").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `turn is the style, push mixes, Back closes and nothing stops`() {
        val state = show(playing)
        engine.performKeyInput { pressKey(Key.Tab); withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) }; pressKey(Key.DirectionCenter); pressKey(Key.DirectionLeft) }
        assertEquals(listOf("style:1", "style:-1", "mix"), asked)
        rule.onNodeWithTag(djStyleTag(MixStyle.SMOOTH)).assertIsSelected()
        assertTrue("a push acts at once", ScreenKeys.plainPushes)
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertFalse(state.djOpen)
        rule.onNodeWithTag(AUTO_DJ_TAG).assertDoesNotExist()
        assertNull(ScreenKeys.top)
        assertEquals("the music goes on", 3, asked.size)
    }

    @Test fun `the move is named, and nothing more`() {
        show(playing.copy(move = Move.FILTER, moveBeats = 24))
        rule.onNodeWithText("to filter blend").assertExists()
        shot("move-coming")
        rule.runOnIdle { flow.value = mixing.copy(move = Move.BASS_SWAP, moveBeats = 48) }
        rule.waitForIdle()
        rule.onNodeWithText("Bass swap").assertExists()
        rule.onNodeWithText("12 bars").assertExists()
        shot("move-running")
        rule.runOnIdle { flow.value = mixing.copy(move = Move.ECHO_OUT, moveBeats = 12) }
        rule.waitForIdle()
        rule.onNodeWithText("Echo out").assertExists()
        rule.onNodeWithText("0:06 left").assertExists()
        rule.runOnIdle { flow.value = mixing.copy(move = null) }
        rule.waitForIdle()
        rule.onNodeWithText("Mixing").assertExists()
    }

    @Test fun `pushed, it counts down to the next song's turn`() {
        show(playing.copy(move = Move.BASS_SWAP, moveBeats = 12, asked = true, untilOver = 10.2, place = MixPlace.PHRASE))
        rule.onNodeWithText("10").assertExists()
        rule.onNodeWithText("to next phrase").assertExists()
        shot("pushed")
        // The next song creeps in already: the count goes on.
        rule.runOnIdle { flow.value = playing.copy(mixing = true, asked = true, progress = 0.4, move = Move.DROP, moveBeats = 16, untilOver = 4.4, place = MixPlace.DROP) }
        rule.waitForIdle()
        rule.onNodeWithText("4").assertExists()
        rule.onNodeWithText("to the drop").assertExists()
        shot("pushed-drop")
        engine.performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals("a second push goes through", listOf("mix"), asked)
        rule.runOnIdle { flow.value = mixing.copy(asked = true, move = Move.DROP, moveBeats = 16) }
        rule.waitForIdle()
        rule.onNodeWithText("Drop swap").assertExists()
        shot("drop-swap")
    }

    @Test fun `a simple mix says so, and why`() {
        show(playing.copy(simple = Simple.NOT_CHECKED))
        rule.onNodeWithText("to simple mix").assertExists()
        rule.runOnIdle { flow.value = mixing.copy(simple = Simple.NOT_CHECKED) }
        rule.waitForIdle()
        rule.onNodeWithText("Simple mix").assertExists()
        rule.onNodeWithText("not checked yet").assertExists()
        shot("simple-mix")
        rule.runOnIdle { flow.value = mixing.copy(simple = Simple.NO_BEAT) }
        rule.waitForIdle()
        rule.onNodeWithText("no clear beat").assertExists()
    }

    private val offered = playing.copy(move = Move.DROP, upNext = listOf("Glass Harbour" to Move.DROP, "Copper Sky" to Move.BASS_SWAP, "Low Tide" to Move.FILTER, "Paper Lanterns by the Long River" to null, "Northbound" to Move.CUT)
        .mapIndexed { i, (t, m) -> UpNext(if (i == 0) second.song else song(t), 120.0, 3 * i, m, planned = i == 0) })

    @Test fun `the pad is the thumbs, and says what they were for`() {
        show(playing.copy(new = true), withRoute = true)
        rule.onNodeWithTag(DJ_NEW_TAG).assertExists()
        shot("new-song")
        engine.performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionDown) }
        assertEquals(listOf("up", "down"), asked)
        rule.runOnIdle { flow.value = playing.copy(thumbed = Thumbed(up = false, move = null)) }
        rule.waitForIdle()
        rule.onNodeWithText("Song: less often").assertExists()
        rule.onNodeWithTag(DJ_NEW_TAG).assertDoesNotExist()
        shot("thumb-song")
        rule.runOnIdle { flow.value = mixing.copy(move = Move.BASS_SWAP, moveBeats = 32, thumbed = Thumbed(up = true, move = Move.BASS_SWAP)) }
        rule.waitForIdle()
        rule.onNodeWithText("Bass swap noted").assertExists()
        shot("thumb-mix")
        rule.runOnIdle { flow.value = mixing.copy(thumbed = Thumbed(up = true, move = Move.BASS_SWAP, undone = true)) }
        rule.waitForIdle()
        rule.onNodeWithText("Taken back").assertExists()
    }

    private fun badMix(night: Boolean, deck: Boolean, name: String) {
        show(mixing.copy(move = Move.BASS_SWAP, moveBeats = 16, thumbed = Thumbed(up = false, move = Move.BASS_SWAP, bad = true)), night = night, deck = deck, withRoute = true)
        rule.onNodeWithText("Bad mix noted · song kept").assertExists()
        shot(name)
    }
    @Test fun `a bad mix is noted, by night`() = badMix(true, false, "thumb-bad-mix")
    @Test fun `a bad mix is noted, by day`() = badMix(false, false, "thumb-bad-mix-day")
    @Test fun `a bad mix is noted on DECK, by night`() = badMix(true, true, "thumb-bad-mix-deck")
    @Test fun `a bad mix is noted on DECK, by day`() = badMix(false, true, "thumb-bad-mix-deck-day")

    @Test fun `next up - turn chooses, push takes it, down is not this one, Back leaves`() {
        val state = show(offered, withRoute = true)
        engine.performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        rule.onNodeWithTag(djNextTag(0)).assertIsSelected()
        engine.performKeyInput { pressKey(Key.Tab) }
        rule.waitForIdle()
        shot("next-up")
        rule.onNodeWithTag(DJ_ALL_TAG).assertDoesNotExist()
        engine.performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText("Copper Sky").assertDoesNotExist()
        rule.onNodeWithTag(djNextTag(1)).assertIsSelected()
        engine.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(listOf("not", "choose:Low Tide"), asked)
        rule.onNodeWithTag(DJ_NEXT_TAG).assertDoesNotExist()
        engine.performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithTag(DJ_NEXT_TAG).assertDoesNotExist()
        assertTrue("Back only leaves the list", state.djOpen)
    }

    @Test fun `next up on DECK, by touch, and with nothing found yet`() {
        show(offered, deck = true, withRoute = true)
        engine.performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        shot("next-up-deck")
        rule.onNodeWithTag(djNextTag(4)).performClick()
        assertEquals(listOf("choose:Northbound"), asked)
        rule.runOnIdle { flow.value = playing.copy(next = null) }
        engine.performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        rule.onNodeWithText("Looking for songs").assertExists()
        engine.performKeyInput { pressKey(Key.DirectionCenter); pressKey(Key.DirectionDown) }
        assertEquals(1, asked.size)
    }

    @Test fun `parked, next up leads to all songs, and moving off closes them`() {
        val state = show(offered, withRoute = true)
        rule.runOnIdle { state.videoParked = true }
        engine.performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        engine.performKeyInput { repeat(5) { pressKey(Key.Tab) } }
        rule.waitForIdle()
        rule.onNodeWithTag(DJ_ALL_TAG).assertIsSelected()
        shot("next-up-parked")
        engine.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithText("Far Away").assertExists()
        rule.runOnIdle { state.videoParked = false }
        rule.waitForIdle()
        rule.onNodeWithText("Far Away").assertDoesNotExist()
        rule.onNodeWithTag(DJ_ALL_TAG).assertDoesNotExist()
        rule.onNodeWithTag(djNextTag(4)).assertExists()
    }

    @Test fun `the move on DECK`() {
        show(mixing.copy(move = Move.FILTER, moveBeats = 32), night = false, deck = true)
        rule.onNodeWithText("Filter blend").assertExists()
        shot("move-running-deck")
    }

    @Test fun `opening it starts the music, only when it is off`() {
        show(DjState())
        assertEquals(listOf("start"), asked)
        rule.runOnIdle { flow.value = playing.copy(playing = false) }
        rule.waitForIdle()
        engine.performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals("paused: a push plays, it does not mix", listOf("start", "playPause"), asked)
        rule.runOnIdle { flow.value = DjState(problem = DjProblem.NO_SONGS) }
        rule.waitForIdle()
        engine.performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(listOf("start", "playPause", "start"), asked)
    }

    @Test fun `a call has the knob, and the screen waits`() {
        val state = show(playing)
        rule.runOnIdle { state.call = CarCall(ringing = false, name = "Anna K.", sinceMs = 1L) }
        rule.waitForIdle()
        assertNull(ScreenKeys.top)
        rule.onNodeWithTag(djStyleTag(MixStyle.SMOOTH)).assertDoesNotExist()
        engine.performKeyInput { pressKey(Key.Tab) }
        assertTrue(asked.isEmpty())
        rule.runOnIdle { state.call = null }
        rule.waitForIdle()
        engine.performKeyInput { pressKey(Key.Tab) }
        assertEquals(listOf("style:1"), asked)
    }

    @Test fun `a card with buttons has the knob first, a plain one does not`() {
        val state = show(playing)
        rule.runOnIdle { state.notices.add(0, CarNotice("n1", "Anna K.", "Running late", null)) }
        rule.waitForIdle()
        engine.performKeyInput { pressKey(Key.Tab) }
        assertEquals(listOf("style:1"), asked)
        var called = 0
        rule.runOnIdle { state.notices.add(0, CarNotice("n2", "Call back Anna?", "Missed at 14:32", null, listOf("Call" to { called++ }), asked = true)) }
        rule.waitForIdle()
        assertNull(ScreenKeys.top)
        engine.performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(1, called)
        assertEquals("the push was the card's, not a mix", listOf("style:1"), asked)
        assertTrue(state.djOpen)
    }

    @Test fun `closed again, the home's ring is on something that is there`() {
        val state = show(playing)
        rule.runOnIdle { state.notices.add(0, CarNotice("n", "Call back Anna?", "Missed at 14:32", null, listOf("Call" to {}), asked = true)) }
        rule.waitForIdle()
        rule.runOnIdle { state.notices.clear() }
        rule.waitForIdle()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertFalse(state.djOpen)
        // The first push may only bring the ring back; the next opens the dial.
        engine.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        if (rule.onAllNodesWithTag(SLOT_CHOOSER).fetchSemanticsNodes().isEmpty()) engine.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithTag(SLOT_CHOOSER).assertExists()
        assertTrue("no push reached the DJ", asked.isEmpty())
    }

    @Test fun `touch does the same`() {
        show(playing)
        rule.onNodeWithTag(DJ_MIDDLE_TAG).performClick()
        rule.onNodeWithTag(djStyleTag(MixStyle.LONG)).performClick()
        rule.onNodeWithTag(djStyleTag(MixStyle.QUICK)).performClick()
        assertEquals(listOf("mix", "style:1", "style:-1"), asked)
    }

    @Test fun `a world or an app closes it`() {
        val state = show(playing)
        rule.runOnIdle { state.engineOpenWorld = "calls" }
        rule.waitForIdle()
        assertFalse(state.djOpen)
        rule.runOnIdle { state.djOpen = true } // from a world: home, with the screen up
        rule.waitForIdle()
        rule.onNodeWithTag(AUTO_DJ_TAG).assertExists()
        rule.runOnIdle { state.screen = CarScreen.App(state.apps.first().id) }
        rule.waitForIdle()
        assertFalse(state.djOpen)
    }

    @Test fun `what it says`() {
        val v = DjView.of(playing)
        assertEquals(DjView.Middle.TO_MIX to 42, v.middle to v.seconds)
        assertEquals("0:42", DjView.clock(42))
        assertEquals((170f + 42) / 240, v.mixAt!!, 1e-4f)
        val m = DjView.of(mixing)
        assertEquals("both stay in place after the next has taken over", listOf("Night Drive", "Glass Harbour"), listOf(m.from!!.title, m.to!!.title))
        assertEquals(DjView.Middle.MIXING to 6, m.middle to m.seconds)
        assertNull(m.mixAt)
        assertEquals(DjView.Middle.TO_END to 70, DjView.of(playing.copy(next = null, untilMix = Double.NaN)).let { it.middle to it.seconds })
        assertEquals(DjView.Middle.SOON, DjView.of(playing.copy(asked = true)).middle)
        assertEquals(DjView.Middle.LOADING, DjView.of(DjState(on = true, playing = true, loading = true)).middle)
        assertEquals(DjView.Middle.PROBLEM, DjView.of(DjState(problem = DjProblem.NO_SPACE)).middle)
    }

    @Test fun driving_night() { show(playing, withRoute = true); shot("orbit-driving-night"); rule.onNodeWithText("0:42").assertExists() }
    @Test fun driving_day() { show(playing, night = false, withRoute = true); shot("orbit-driving-day") }
    @Test fun mixing_night() { show(mixing, withRoute = true); shot("orbit-mixing-night") }
    @Test fun mixing_day() { show(mixing, night = false, withRoute = true); shot("orbit-mixing-day") }
    @Test fun problem_night() { show(DjState(problem = DjProblem.NO_PERMISSION), withRoute = true); shot("orbit-problem-night") }
    @Test fun deck_driving_night() { show(playing, deck = true, withRoute = true); shot("deck-driving-night") }
    @Test fun deck_driving_day() { show(playing, night = false, deck = true, withRoute = true); shot("deck-driving-day") }
    @Test fun deck_mixing_night() { show(mixing, deck = true, withRoute = true); shot("deck-mixing-night") }
    @Test fun long_titles_night() {
        show(playing.copy(now = Turn(1, song("The Very Long Way Home Through The Rain (Extended Mix)")), next = Turn(2, song("Donaudampfschifffahrt")), art = null, nextArt = null), withRoute = true)
        shot("orbit-long-titles-night")
    }

    /** The turn with its lanes reaches lowest; nothing may run into it. */
    private fun clearOfTheTurn(deck: Boolean) {
        val state = show(playing, deck = deck)
        rule.runOnIdle { state.trip = route(lanes = true) }
        shot(if (deck) "deck-lanes-night" else "orbit-lanes-night")
        val turn = rule.onNodeWithTag(STOP_TURN).getUnclippedBoundsInRoot()
        val trip = if (deck) rule.onNodeWithTag(SLOT_TRIP).getUnclippedBoundsInRoot().bottom else turn.bottom
        val now = rule.onNodeWithText("NOW").getUnclippedBoundsInRoot()
        assertTrue("turn to ${maxOf(turn.bottom, trip)}, songs from ${now.top}", now.top >= maxOf(turn.bottom, trip))
    }
    @Test fun orbit_clear_of_the_turn() = clearOfTheTurn(deck = false)
    @Test fun deck_clear_of_the_turn() = clearOfTheTurn(deck = true)

    private companion object {
        fun estimate(metres: Double, seconds: Long) = TravelEstimate.Builder(
            Distance.create(if (metres < 1000) metres else metres / 1000, if (metres < 1000) Distance.UNIT_METERS else Distance.UNIT_KILOMETERS),
            DateTimeWithZone.create(1_700_000_000_000L + seconds * 1000, java.util.TimeZone.getTimeZone("UTC"))).setRemainingTimeSeconds(seconds).build()

        fun route(lanes: Boolean = false): Trip = Trip.Builder()
            .addStep(Step.Builder("Turn right").setRoad("Hauptstraße").setManeuver(Maneuver.Builder(Maneuver.TYPE_TURN_NORMAL_RIGHT).build()).apply {
                if (lanes) {
                    repeat(4) { i -> addLane(Lane.Builder().addDirection(LaneDirection.create(if (i > 1) LaneDirection.SHAPE_NORMAL_RIGHT else LaneDirection.SHAPE_STRAIGHT, i > 1)).build()) }
                    setLanesImage(CarIcon.Builder(IconCompat.createWithBitmap(Bitmap.createBitmap(200, 50, Bitmap.Config.ARGB_8888))).build())
                }
            }.build(), estimate(350.0, 40))
            .addDestination(Destination.Builder().setName("Home").build(), estimate(9_400.0, 1_080)).build()
    }
}

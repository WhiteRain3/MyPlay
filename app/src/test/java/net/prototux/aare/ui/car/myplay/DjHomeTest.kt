package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.SemanticsProperties
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import net.prototux.aare.car.SpeedReading
import net.prototux.aare.dj.DjHome
import net.prototux.aare.dj.DjPick
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.DjState
import net.prototux.aare.dj.Move
import net.prototux.aare.dj.Turn
import net.prototux.aare.dj.UpNext
import net.prototux.aare.lyrics.Lrc
import net.prototux.aare.lyrics.LyricsState
import net.prototux.aare.sub.SubState
import net.prototux.aare.ui.car.CarCall
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarNotice
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.NowPlaying
import net.prototux.aare.ui.car.PadWalkStates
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

/** DJ-5: Auto DJ on the car's home. Its pictures (1280x720) are in build/reports/myplay-screens/dj-home. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class DjHomeTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val did = mutableListOf<String>()
    private val flow = MutableStateFlow(DjState())
    private val dj = object : DjControls {
        override val state = flow
        override fun start() { did += "start" }
        override fun playPause() { did += "playPause" }
        override fun mixNow() { did += "mix" }
        override fun turnStyle(step: Int) { did += "style" }
        override fun choose(id: String) { did += "choose " + flow.value.upNext.first { it.song.id == id }.song.title }
        override fun notThis(id: String) { did += "not"; flow.value = flow.value.copy(upNext = flow.value.upNext.filter { it.song.id != id }) }
        override fun playNext(song: DjSong) { did += "play " + song.title }
        override fun find(playing: NowPlaying) = song(playing.title).takeIf { playing.title == "Night Drive" }
        override fun goOnWith(song: DjSong, playing: NowPlaying) { did += "go on ${song.title} ${playing.positionMs}" }
        override fun browseNext(query: String, got: (List<DjPick>) -> Unit) =
            got(listOf("Glass Harbour", "Far Away", "Low Tide").map { DjPick(song(it), 120.0, 3, if (it == "Low Tide") DjPick.Match.UNKNOWN else DjPick.Match.GOOD) })
    }

    private fun song(t: String, by: String = "Mira Sol") = DjSong(Uri.parse("content://x/$t"), t, by, 240.0, "1")
    private val first = Turn(1, song("Night Drive", "The Synthwaves"))
    private val second = Turn(2, song("Glass Harbour"))
    private val offered = listOf("Glass Harbour", "Copper Sky", "Far Away").mapIndexed { i, t -> UpNext(song(t), 120.0, 3, if (i == 2) null else Move.BASS_SWAP, i == 0) }
    /** 88 s before the next mix. */
    private val idle = DjState(on = true, playing = true, now = first, next = second, nextReady = true, upNext = offered, position = 100.0, untilMix = 88.0, duration = 240.0, at = 1)
    private val near = idle.copy(position = 170.0, untilMix = 18.0)
    private val pushed = near.copy(asked = true, untilOver = 6.2)
    private val mixing = near.copy(mixing = true, progress = 0.55, mixLeft = 5.0, untilMix = 0.0, position = 192.0)
    private val leads = mixing.copy(last = first, now = second, next = null, nextReady = false, upNext = emptyList(), progress = 0.8, mixLeft = 2.0)
    private val after = idle.copy(last = first, now = second, next = Turn(3, song("Copper Sky")), position = 9.0, untilMix = 190.0)

    private class Lyrics(lrc: String) : LyricsSource {
        var parked by mutableStateOf(true)
        private val found = LyricsState.Found(Lrc.parse(lrc), 0, "k", "lrclib")
        override val allowed get() = parked
        override val homeOn get() = true
        @Composable override fun state(): LyricsState = found
        override fun nudge(deltaMs: Long) = Unit
    }
    private val lyrics = Lyrics("[00:12.00]Under the harbour lights we were young\n[01:30.00]Every road we take is calling us home\n[03:40.00]And the radio keeps playing our song")

    private lateinit var state: CarUiState
    private var speed by mutableStateOf(52)

    private fun show(s: DjState, night: Boolean = true, deck: Boolean = false, words: Boolean = false, kmh: Int = 52, bell: Boolean = true, sub: Boolean = true, set: CarUiState.() -> Unit = {}) {
        flow.value = s
        lyrics.parked = words
        speed = kmh
        net.prototux.aare.ui.car.CarFocusVisibility.keyInput = true
        state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
            enginePreview = true
            if (deck) engineLanguage = "deck"
            this.night = night
            homePad = HomePad.DEFAULT
            videoParked = kmh == 0
            nowPlaying = NowPlaying("media:" + rule.activity.packageName, s.now?.song?.title ?: "x", s.now?.song?.artist ?: "The Synthwaves", null, playing = false,
                positionMs = (s.position * 1000).toLong(), durationMs = 240_000, updatedAtMs = android.os.SystemClock.elapsedRealtime())
            if (sub) { this.sub = SubState(SubState.Connection.CONNECTED, true, 62, false, true, 0, false, true, emptyList(), -1); subIndicator = true }
            if (bell) { history.add(CarNotice("h1", "Anna K.", "Running late", null, timeMs = System.currentTimeMillis() - 120_000)); unseen = 1 }
            set()
        }
        rule.setContent {
            CarTheme(night = state.night, theme = state.theme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                CompositionLocalProvider(LocalDjControls provides dj, LocalEngineSources provides remember(state, speed) {
                    EngineSources.of(state, PadWalkStates.NoActions, context).copy(lyrics = lyrics, speed = EngineSources.picture(state, PadWalkStates.NoActions, SpeedReading(speed, SpeedReading.From.CAR)).speed)
                }) { CarShell(state, PadWalkStates.NoActions, appContent = { _, m -> Box(m) }, navMap = { _, m -> Streets(night, m) }) }
            }
        }
        rule.waitForIdle()
    }

    @Composable private fun Streets(night: Boolean, modifier: Modifier) = Canvas(modifier.background(if (night) Color(0xFF1D2433) else Color(0xFFEDE8DC))) {
        val street = if (night) Color(0xFF39445A) else Color(0xFFFFFFFF)
        for (i in 0..12) drawRect(if (i % 4 == 1) (if (night) Color(0xFF1F3A2C) else Color(0xFFB9E3B0)) else if (night) Color(0xFF242C3D) else Color(0xFFE2DCCD), Offset(i * 120f - 40f, (i % 3) * 230f + 40f), Size(90f, 160f))
        for (i in 0..8) drawLine(street, Offset(0f, i * 95f), Offset(size.width, i * 95f + 60f), 14f)
        for (i in 0..12) drawLine(street, Offset(i * 120f, 0f), Offset(i * 120f - 80f, size.height), 10f)
        drawLine(Color(0xFF3D8BFF), Offset(size.width * 0.5f, size.height), Offset(size.width * 0.55f, size.height * 0.1f), 22f, StrokeCap.Round)
        drawLine(Color(0xFF3D8BFF), Offset(size.width * 0.55f, size.height * 0.1f), Offset(size.width, size.height * 0.08f), 22f, StrokeCap.Round)
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = File("build/reports/myplay-screens/dj-home").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun turn(step: Int = 1) { repeat(kotlin.math.abs(step)) { rule.onNodeWithTag(ENGINE_TAG).performKeyInput { if (step < 0) withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } else pressKey(Key.Tab) } }; rule.waitForIdle() }
    private fun key(k: Key) { rule.onNodeWithTag(ENGINE_TAG).performKeyInput { pressKey(k) }; rule.waitForIdle() }
    private fun push() = key(Key.DirectionCenter)
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun say(s: DjState) { flow.value = s; rule.waitForIdle() }
    /** The ring hidden, as Back hides it, and woken again by a turn. */
    private fun again() { hide(); turn() }
    private fun hide() { rule.runOnUiThread { net.prototux.aare.ui.car.CarOverlays.clearFocus!!() }; rule.waitForIdle() }
    private fun set(what: CarUiState.() -> Unit) { rule.runOnUiThread { state.what() }; rule.waitForIdle() }

    private fun nodes(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes()
    private fun text(tag: String): String? = nodes(tag).firstOrNull()?.config?.getOrElse(SemanticsProperties.Text) { emptyList<AnnotatedString>() }?.joinToString("") { it.text }
    private val title get() = text(DJ_STRIP_TITLE_TAG)
    private val line get() = text(DJ_STRIP_LINE_TAG)
    private val time get() = text(DJ_STRIP_TIME_TAG)
    private val box: Rect? get() = nodes(STOP_DJ).firstOrNull()?.boundsInRoot
    private val button get() = box != null && title == null
    private val ringed get() = rule.onAllNodes(hasTestTag(STOP_DJ).and(isSelected())).fetchSemanticsNodes().isNotEmpty()

    @Test fun `the button, the strip near a change, the mix, the new song, the button again`() {
        show(idle)
        assertTrue(button)
        assertEquals(72f, box!!.width, 1f)
        val right = box!!.right
        assertEquals("the corner says what is next", 1, rule.onAllNodes(androidx.compose.ui.test.hasText("Next: Glass Harbour")).fetchSemanticsNodes().size)
        say(idle.copy(untilMix = 20.6))
        assertTrue(button)
        say(near)
        assertEquals(listOf("Next: Glass Harbour", null, "0:18"), listOf(title, line, time))
        assertEquals("only its left edge moved", right, box!!.right, 1f)
        assertTrue("${box!!.width}", box!!.width > 400)
        say(pushed)
        assertEquals(listOf("Next: Glass Harbour", "Next again: change now", "0:06"), listOf(title, line, time))
        say(near.copy(asked = true, nextReady = false))
        assertEquals(listOf("Next: Glass Harbour", "Changes as soon as it is ready", null), listOf(title, line, time))
        say(mixing)
        assertEquals(listOf("Mixing: Glass Harbour", null, "0:05"), listOf(title, line, time))
        say(leads)
        assertEquals("Mixing: Glass Harbour", title)
        rule.mainClock.autoAdvance = false
        flow.value = after
        rule.mainClock.advanceTimeBy(500)
        assertEquals("Now: Glass Harbour", title)
        rule.mainClock.advanceTimeBy(3_000)
        assertEquals("Now: Glass Harbour", title)
        rule.mainClock.advanceTimeBy(1_500)
        assertTrue(button)
        rule.mainClock.autoAdvance = true
        say(after.copy(asked = true, next = null, nextReady = false))
        assertEquals("Looking for the next song", title)
        say(after.copy(playing = false, waiting = true, nextReady = false))
        assertEquals("Changes as soon as it is ready", line)
        assertTrue(did.isEmpty())
    }

    @Test fun `parked it adds the artist, and the lyrics take turns with it`() {
        show(idle, words = true, kmh = 0)
        assertEquals(1, nodes(LYRICS_STRIP_TAG).size)
        assertNull(title)
        say(near)
        assertEquals(listOf("Next: Glass Harbour", "Mira Sol", "0:18"), listOf(title, line, time))
        assertTrue(nodes(LYRICS_STRIP_TAG).isEmpty())
        say(idle)
        assertEquals(1, nodes(LYRICS_STRIP_TAG).size)
        assertNull(title)
        // A push on the lyrics opens the strip in their place.
        turn(); push()
        assertEquals("Glass Harbour", title)
        back()
        assertEquals(1, nodes(LYRICS_STRIP_TAG).size)
        // Off he drives: they go at once, as ever, and the button is there.
        rule.runOnUiThread { lyrics.parked = false; state.videoParked = false }
        rule.waitForIdle()
        assertTrue(nodes(LYRICS_STRIP_TAG).isEmpty())
        assertTrue(button)
    }

    @Test fun `turn, push, turn, push`() {
        show(idle)
        assertFalse(ringed)
        turn()
        assertTrue("the first turn wakes the ring on it", ringed)
        assertTrue(button)
        push()
        assertTrue(state.knobBusy)
        assertEquals("Glass Harbour" to "1 of 3 · push to play next", title to line)
        turn()
        assertEquals("Copper Sky", title)
        turn(5)
        assertEquals("it stops at the end", "Far Away" to "3 of 3 · not checked yet", title to line)
        key(Key.DirectionLeft)
        assertEquals("Copper Sky", title)
        key(Key.DirectionUp)
        assertEquals("Copper Sky", title)
        push()
        assertEquals(listOf("choose Copper Sky"), did)
        assertFalse(state.knobBusy)
        assertTrue(button && ringed)
        push()
        assertFalse("the second half of a double push", state.knobBusy)
        android.os.SystemClock.sleep(DJ_TWICE_MS)
        push()
        assertTrue(state.knobBusy)
        key(Key.DirectionDown)
        assertEquals("not that one", "Copper Sky" to listOf("choose Copper Sky", "not"), title to did)
        turn(-1)
        assertEquals("Open Auto DJ" to "Turn on for the songs", title to line)
        turn(-1)
        assertEquals("Open Auto DJ", title)
        push()
        assertTrue(state.djOpen)
        assertNull(box)
        // Back puts it in its place, where it shows for a moment.
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        repeat(3) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(32) }
        rule.mainClock.advanceTimeBy(600)
        assertFalse(state.djOpen)
        assertTrue("left: " + nodes(AUTO_DJ_TAG).map { it.boundsInRoot }, nodes(AUTO_DJ_TAG).isEmpty())
        assertEquals("Next: Glass Harbour" to "1:28", title to time)
        rule.mainClock.advanceTimeBy(4_500)
        assertTrue(button)
    }

    @Test fun `an open strip closes by itself, on Back, on next, and for what comes first`() {
        show(idle)
        turn()
        fun open() { android.os.SystemClock.sleep(DJ_TWICE_MS); push(); assertTrue(state.knobBusy) }
        fun closed(why: String) { rule.waitForIdle(); assertFalse(why, state.knobBusy) }
        rule.mainClock.autoAdvance = false
        fun step(ms: Long) = rule.mainClock.advanceTimeBy(ms)
        // What changed is drawn, before the time after it counts.
        fun land() = repeat(3) { rule.waitForIdle(); step(32) }
        rule.onNodeWithTag(ENGINE_TAG).performKeyInput { pressKey(Key.DirectionCenter) }; land(); step(7_000)
        assertTrue(state.knobBusy)
        rule.onNodeWithTag(ENGINE_TAG).performKeyInput { pressKey(Key.Tab) }; land(); step(7_000)
        assertTrue("a turn starts the time again", state.knobBusy)
        step(1_500); land()
        assertFalse(state.knobBusy)
        rule.mainClock.autoAdvance = true
        again(); open(); back(); closed("Back")
        assertTrue(ringed)
        open(); say(idle.copy(asked = true, untilOver = 8.0)); closed("next")
        assertEquals("Next again: change now", line)
        open(); say(idle.copy(asked = true, atOnce = true)); closed("next again")
        say(idle)
        open(); set { call = CarCall(false, "Anna", System.currentTimeMillis()) }; closed("a call")
        assertNull(box)
        set { call = null }
        assertTrue(button)
        again(); open(); set { notices.add(CarNotice("n", "Anna", "Hi", null, listOf("Reply" to {}))) }; closed("a notice with buttons")
        assertNull("it steps aside", box)
        set { notices.clear() }
        assertTrue(button)
        assertTrue(did.isEmpty())
    }

    @Test fun `during a mix the choice is for after it`() {
        show(mixing)
        turn(); push()
        assertEquals("not the one coming in", "Far Away" to "1 of 2 · push to play next", title to line)
        turn()
        assertEquals("2 of 2 · not checked yet", line)
        key(Key.DirectionDown)
        push()
        assertEquals(listOf("play Low Tide"), did)
        assertEquals("Mixing: Glass Harbour", title)
    }

    @Test fun `paused, it says so only with the ring on it`() {
        show(idle.copy(playing = false))
        assertTrue(button)
        turn()
        assertEquals(listOf("Next: Glass Harbour", "Paused", null), listOf(title, line, time))
        hide()
        assertTrue(button)
    }

    @Test fun `a touch opens it, moves it and takes the song`() {
        show(idle)
        rule.onNodeWithTag(STOP_DJ).performTouchInput { click() }
        rule.waitForIdle()
        assertEquals("Glass Harbour", title)
        rule.onNodeWithTag(STOP_DJ).performTouchInput { click(Offset(width - 10f, height / 2f)) }
        rule.waitForIdle()
        assertEquals("Copper Sky", title)
        rule.onNodeWithTag(STOP_DJ).performTouchInput { click(Offset(10f, height / 2f)) }
        rule.waitForIdle()
        rule.onNodeWithTag(STOP_DJ).performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(listOf("choose Glass Harbour"), did)
        assertFalse(state.knobBusy)
    }

    @Test fun `always and off`() {
        show(idle, words = true, kmh = 0) { djHome = DjHome.ALWAYS }
        assertEquals("Next: Glass Harbour" to "1:28", title to time)
        assertTrue(nodes(LYRICS_STRIP_TAG).isEmpty())
        set { djHome = DjHome.OFF }
        say(near)
        assertNull(box)
        assertEquals(1, nodes(LYRICS_STRIP_TAG).size)
        assertEquals(1, rule.onAllNodes(androidx.compose.ui.test.hasText("The Synthwaves")).fetchSemanticsNodes().size)
    }

    @Test fun `without Auto DJ, or with another player, the home is as it was, to the pixel`() {
        show(DjState())
        val was = rule.onRoot().captureToImage().asAndroidBitmap()
        fun same(why: String) { rule.waitForIdle(); assertNull(why, box); assertTrue(why, was.sameAs(rule.onRoot().captureToImage().asAndroidBitmap())) }
        set { nowPlaying = nowPlaying!!.let { NowPlaying("music", "x", it.subtitle, null, false, it.positionMs, it.durationMs, it.updatedAtMs) } }
        same("nothing of Auto DJ's")
        say(near)
        same("another player")
        turn()
        assertFalse(ringed)
    }

    @Test fun `the home pad as it is set, and the information-only home`() {
        val pad = HomePadKey.entries.associateWith { HomePadAction.NOTHING } + (HomePadKey.UP to HomePadAction.DIAL)
        show(near) { homePad = pad; infoHome = true }
        assertEquals("Next: Glass Harbour", title)
        turn(); push()
        assertFalse(state.knobBusy)
        rule.onNodeWithTag(STOP_DJ).performTouchInput { click() }
        rule.waitForIdle()
        assertTrue(state.djOpen)
    }

    @Test fun `the outline follows the strip as the bell and the sub come and go`() {
        show(near)
        turn()
        assertTrue(ringed)
        val both = box!!
        shot("ring-both")
        set { unseen = 0 }
        val one = box!!
        assertTrue("$one against $both", one.right > both.right + 60)
        assertTrue(ringed)
        set { sub = null }
        assertTrue(box!!.right > one.right + 60)
        assertTrue(ringed)
        shot("ring-alone")
        set { unseen = 1 }
        assertEquals(one.right, box!!.right, 1f)
    }

    @Test fun `on DECK beside the clock, one more stop for the knob`() {
        show(near, deck = true)
        assertEquals("Next: Glass Harbour" to "0:18", title to time)
        assertEquals(84f, box!!.height, 1f)
        assertFalse(ringed)
        var n = 0
        while (!ringed && n++ < 12) turn()
        assertTrue(ringed)
        push()
        assertEquals("1 of 3 · push to play next", line)
        shot("choosing-deck-night")
        back()
        say(idle)
        assertTrue(button)
        assertEquals(68f, box!!.width, 1f)
    }

    @Test fun `a long title gets smaller and is cut, the time is not`() {
        show(near.copy(next = Turn(2, song("The Very Long Night Of The Endless Harbour Lights And Other Stories"))))
        val t = nodes(DJ_STRIP_TIME_TAG).single().boundsInRoot
        assertEquals("0:18", time)
        assertTrue(t.right <= box!!.right && t.width > 60)
        shot("long-title")
    }

    @Config(sdk = [35], qualifiers = "w400dp-h300dp-land-mdpi")
    @Test fun `too narrow for the strip, the button stays and opens the page`() {
        show(near)
        assertTrue("$title $box", button)
        turn()
        assertTrue(ringed && button)
        push()
        assertTrue(state.djOpen)
        assertFalse(state.knobBusy)
    }

    /** Everything the strip draws, on its own glass over white, black and a map. */
    @Test fun `its text can be read, by night and day, on both looks`() {
        val looks = ArrayList<Pair<String, DjStripLook>>()
        rule.setContent {
            for (night in listOf(true, false)) {
                looks += "orbit $night" to net.prototux.aare.ui.car.myplay.orbit.OrbitSkin.djStripLook(night)
                looks += "deck $night" to net.prototux.aare.ui.car.myplay.deck.DeckSkin.djStripLook(night)
            }
        }
        rule.waitForIdle()
        for ((name, l) in looks) {
            for (under in listOf(Color.White, Color.Black, Color(0xFF3D8BFF))) for ((what, c) in listOf("title" to l.text, "small" to l.dim, "strong" to l.next))
                LyricsStripGlass.contrast(c, l.back.compositeOver(under)).let { assertTrue("$name $what on $under: $it", it >= 4.5) }
            LyricsStripGlass.contrast(l.onNow, l.now).let { assertTrue("$name open: $it", it >= 4.5) }
        }
    }

    private fun other(title: String) { nowPlaying(NowPlaying("music", title, "The Synthwaves · Neon", null, false, 61_000, 240_000, android.os.SystemClock.elapsedRealtime())) }
    private fun nowPlaying(p: NowPlaying) = set { nowPlaying = p }
    private fun settled(ok: () -> Boolean) = rule.waitUntil(5_000) { ok() }

    @Test fun `the music panel offers Auto DJ for a song it has too, and no other`() {
        show(DjState())
        other("Somewhere Else")
        rule.onNodeWithTag(STOP_SONG).performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(1, nodes(PANEL_PLAY).size)
        assertTrue(nodes(PANEL_DJ).isEmpty())
        other("Night Drive")
        settled { nodes(PANEL_DJ).isNotEmpty() }
        shot("panel-orbit-night")
        turn(3)
        assertTrue("the last one for the knob", rule.onAllNodes(hasTestTag(PANEL_DJ).and(isSelected())).fetchSemanticsNodes().isNotEmpty())
        shot("panel-ringed-orbit-night")
        push()
        assertEquals(listOf("go on Night Drive 61000"), did)
        assertTrue(nodes(PANEL_PLAY).isEmpty())
        // Auto DJ's own song: it is there already.
        nowPlaying(NowPlaying("media:" + rule.activity.packageName, "Night Drive", "The Synthwaves", null, false, 0, 240_000, 0))
        say(idle)
        rule.onNodeWithTag(STOP_SONG).performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(1, nodes(PANEL_PLAY).size)
        assertTrue(nodes(PANEL_DJ).isEmpty())
    }

    private fun pictures(night: Boolean, deck: Boolean) {
        val tail = (if (deck) "deck" else "orbit") + if (night) "-night" else "-day"
        show(idle, night, deck)
        shot("driving-1-idle-$tail")
        say(near); shot("driving-2-coming-$tail")
        say(pushed); shot("driving-3-next-$tail")
        say(mixing); shot("driving-4-mixing-$tail")
        say(idle)
        var n = 0
        while (!ringed && n++ < 12) turn()
        push(); turn(); shot("driving-5-choosing-$tail")
        back(); back()
        rule.runOnUiThread { lyrics.parked = true; state.videoParked = true; speed = 0 }
        shot("parked-1-lyrics-$tail")
        say(near); shot("parked-2-coming-$tail")
        rule.mainClock.autoAdvance = false
        flow.value = leads; rule.mainClock.advanceTimeBy(500)
        flow.value = after; rule.mainClock.advanceTimeBy(700)
        val dir = File("build/reports/myplay-screens/dj-home")
        File(dir, "parked-3-new-$tail.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun picturesOrbitNight() = pictures(true, false)
    @Test fun picturesOrbitDay() = pictures(false, false)
    @Test fun picturesDeckNight() = pictures(true, true)
    @Test fun picturesDeckDay() = pictures(false, true)
}

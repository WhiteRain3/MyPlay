package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import java.io.File
import net.prototux.aare.lyrics.Lrc
import net.prototux.aare.lyrics.LyricsState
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * LY-3: the home's lyrics card: at the top corner and clear of everything there, the song keeping
 * its title, the line sung never cut while it can shrink, the gap's dots, gone with a notice or
 * with the lyrics off. Its pictures (1280x720) are in build/reports/myplay-screens/lyrics-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class HomeLyricsCardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private class Lyrics(lrc: String) : LyricsSource {
        var home by mutableStateOf(true)
        var parked by mutableStateOf(true)
        var lrc by mutableStateOf(lrc)
        override val allowed get() = parked
        override val homeOn get() = home
        @Composable override fun state(): LyricsState = LyricsState.Found(Lrc.parse(lrc), 0, "k", "lrclib")
        override fun nudge(deltaMs: Long) = Unit
    }

    private val song = "[00:12.00]Under the harbour lights we were young\n" +
        "[01:30.00]Every road we take is calling us home\n" +
        "[01:40.00]And the radio keeps playing our song"

    /** A night cover: deep navy to black, a red-orange sun low on it. */
    private fun darkCover() = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
        for (x in 0 until 256) for (y in 0 until 256) {
            val d = (x - 128) * (x - 128) + (y - 170) * (y - 170)
            setPixel(x, y, when {
                d < 46 * 46 -> android.graphics.Color.rgb(240, 82 + y / 8, 48)
                else -> android.graphics.Color.rgb(8 + y / 24, 10 + y / 20, 28 + y / 10)
            })
        }
    }

    /** A daytime cover: pale cream, a teal circle and a pink stripe. */
    private fun brightCover() = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
        for (x in 0 until 256) for (y in 0 until 256) {
            val d = (x - 150) * (x - 150) + (y - 100) * (y - 100)
            setPixel(x, y, when {
                d < 60 * 60 -> android.graphics.Color.rgb(24, 178, 166)
                y in 196..214 -> android.graphics.Color.rgb(244, 114, 160)
                else -> android.graphics.Color.rgb(255, 244, 206)
            })
        }
    }

    /** LY-2: on ORBIT the lyrics are the top row's strip; DECK keeps the card beside the clock. */
    private var cardTag = LYRICS_STRIP_TAG


    private fun show(lyrics: Lyrics, art: Bitmap?, positionMs: Long = 95_000, deck: Boolean = false, bell: Boolean = false, night: Boolean = true,
                     sub: Boolean = false, map: Boolean = true, streets: Boolean = false): CarUiState {
        cardTag = if (deck) LYRICS_CARD_TAG else LYRICS_STRIP_TAG
        val state = PadWalkStates.state(CarLayout.MAP_BEHIND, CarScreen.Dashboard).apply {
            if (!map) activeNavAppId = null
            enginePreview = true
            if (deck) engineLanguage = "deck"
            this.night = night
            nowPlaying = NowPlaying("music", PadWalkStates.SONG_TITLE, "The Synthwaves", art, playing = false,
                positionMs = positionMs, durationMs = 240_000, updatedAtMs = android.os.SystemClock.elapsedRealtime())
            if (sub) {
                this.sub = net.prototux.aare.sub.SubState(net.prototux.aare.sub.SubState.Connection.CONNECTED, true, 62, false, true, 0, false, true, emptyList(), -1)
                subIndicator = true
            }
            if (bell) {
                history.add(CarNotice("h1", "Anna K.", "Running late", null, timeMs = System.currentTimeMillis() - 120_000))
                unseen = 1
            }
        }
        rule.setContent {
            CarTheme(night = state.night, theme = state.theme) {
                val context = androidx.compose.ui.platform.LocalContext.current
                CompositionLocalProvider(LocalEngineSources provides remember(state) {
                    EngineSources.of(state, PadWalkStates.NoActions, context).copy(lyrics = lyrics)
                }) {
                    CarShell(state, PadWalkStates.NoActions, appContent = { _, m -> Box(m.background(Color.DarkGray)) },
                        navMap = { _, m -> if (streets) Streets(night, m) else Box(m.background(if (night) Color(0xFF0B1318) else Color(0xFFDCE3E8))) })
                }
            }
        }
        rule.waitForIdle()
        return state
    }

    /** LY-2 (the dispatcher): a busy, real-looking map behind: blocks, streets and the route, night or day. */
    @Composable
    private fun Streets(night: Boolean, modifier: androidx.compose.ui.Modifier) = androidx.compose.foundation.Canvas(
        modifier.background(if (night) Color(0xFF1D2433) else Color(0xFFEDE8DC))) {
        val street = if (night) Color(0xFF39445A) else Color(0xFFFFFFFF)
        val block = if (night) Color(0xFF242C3D) else Color(0xFFE2DCCD)
        val park = if (night) Color(0xFF1F3A2C) else Color(0xFFB9E3B0)
        for (i in 0..12) drawRect(if (i % 4 == 1) park else block, androidx.compose.ui.geometry.Offset(i * 120f - 40f, (i % 3) * 230f + 40f), androidx.compose.ui.geometry.Size(90f, 160f))
        for (i in 0..8) drawLine(street, androidx.compose.ui.geometry.Offset(0f, i * 95f), androidx.compose.ui.geometry.Offset(size.width, i * 95f + 60f), 14f)
        for (i in 0..12) drawLine(street, androidx.compose.ui.geometry.Offset(i * 120f, 0f), androidx.compose.ui.geometry.Offset(i * 120f - 80f, size.height), 10f)
        drawLine(Color(0xFF3D8BFF), androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height), androidx.compose.ui.geometry.Offset(size.width * 0.55f, size.height * 0.1f), 22f, androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(Color(0xFF3D8BFF), androidx.compose.ui.geometry.Offset(size.width * 0.55f, size.height * 0.1f), androidx.compose.ui.geometry.Offset(size.width, size.height * 0.08f), 22f, androidx.compose.ui.graphics.StrokeCap.Round)
    }

    private fun bounds(tag: String): Rect = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    private fun present(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** The card is at the top right and clear of every other part on the home. */
    private fun assertClear() {
        val card = bounds(cardTag)
        val root = rule.onNodeWithTag(ENGINE_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue("in the top half: $card", card.bottom < root.height / 2)
        assertTrue("at the right: $card", card.right > root.width * 0.8f)
        for (tag in listOf(STOP_TURN, STOP_SONG, STOP_HUB, STOP_BELL, SLOT_STATUS, SLOT_SPEED)) {
            if (!present(tag)) continue
            val other = bounds(tag)
            assertFalse("the card overlaps $tag: $card / $other", card.overlaps(other))
        }
    }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(1_000)
        val bmp = rule.onNodeWithTag(ENGINE_TAG).captureToImage().asAndroidBitmap()
        val dir = File("build/reports/myplay-screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aDarkCoverOnOrbitWithTheBell() {
        show(Lyrics(song), darkCover(), bell = true)
        rule.onNodeWithText("Every road we take is calling us home").assertExists()
        rule.onNodeWithText("And the radio keeps playing our song").assertExists()
        // The song keeps its title and artist.
        rule.onNodeWithText(PadWalkStates.SONG_TITLE).assertExists()
        rule.onNodeWithText("The Synthwaves").assertExists()
        assertClear()
        // LY-2: in the bell's row, left of it, its middle at the bell's.
        val strip = bounds(cardTag); val bell = bounds(STOP_BELL)
        assertTrue("left of the bell", strip.right <= bell.left)
        assertTrue("same row: $strip / $bell", kotlin.math.abs(strip.center.y - bell.center.y) < 4f)
        shot("lyrics-dark-cover-1280x720")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aBrightCoverByDay() {
        show(Lyrics(song), brightCover(), night = false)
        assertClear()
        shot("lyrics-bright-cover-1280x720-day")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun noArtworkUsesTheThemesColours() {
        show(Lyrics(song), null)
        assertClear()
        shot("lyrics-no-artwork-1280x720")
    }

    /** LY-2 (the owner's choice c): a line too long even at 18 sp carries on in the next line's slot, split between words. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aVeryLongLineCarriesIntoTheNextSlotBetweenWords() {
        val long = "And I still remember every word you said to me that summer night beside the water"
        show(Lyrics("[01:30.00]$long\n[01:40.00]Hold on"), darkCover(), bell = true, sub = true)
        fun text(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") { it.text }
        val first = text(HOME_LYRIC_TAG)
        val second = text(LYRICS_NEXT_TAG)
        assertTrue("a part of it: $first", long.startsWith(first) && first.length < long.length)
        assertTrue("split between words", long[first.length] == ' ')
        val rest = long.substring(first.length + 1)
        val carried = second.removeSuffix(" \u2026")
        assertTrue("the rest carries on: $second", rest.startsWith(carried) && (carried.length == rest.length || rest[carried.length] == ' '))
        for (tag in listOf(HOME_LYRIC_TAG, LYRICS_NEXT_TAG)) {
            val result = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            text(tag)
            rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(result)
            val r = result.single()
            assertEquals("$tag on one line", 1, r.lineCount)
            assertTrue("$tag not cut", r.multiParagraph.intrinsics.maxIntrinsicWidth <= r.size.width + 1)
        }
        assertClear()
        shot("lyrics-long-line-1280x720")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun anInstrumentalShowsTheNoteAndDots() {
        show(Lyrics("[00:10.00]First words\n[01:00.00]\n[02:00.00]Back again"), darkCover(), positionMs = 95_000)
        assertTrue(present(LYRICS_GAP_TAG))
        rule.onNodeWithText("♪ ♪ ♪").assertExists()
        rule.onNodeWithText("Back again").assertExists()
        assertClear()
        shot("lyrics-instrumental-1280x720")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun lyricsOffMeansNoCardAndTheHomeAsBefore() {
        val l = Lyrics(song).apply { home = false }
        show(l, darkCover())
        assertFalse(present(cardTag))
        rule.onNodeWithText(PadWalkStates.SONG_TITLE).assertExists()
        shot("lyrics-off-1280x720")
        // On again (the toggle): the card comes.
        rule.runOnIdle { l.home = true }
        rule.waitForIdle()
        assertTrue(present(cardTag))
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun drivingOffOrANoticeHidesTheCard() {
        val l = Lyrics(song)
        val state = show(l, darkCover())
        assertTrue(present(cardTag))
        rule.runOnIdle { state.notices.add(0, CarNotice("n1", "Anna K.", "Running late", null)) }
        rule.waitForIdle()
        assertFalse("a notice has the top", present(cardTag))
        rule.runOnIdle { state.notices.clear() }
        rule.waitForIdle()
        assertTrue("back after the notice", present(cardTag))
        rule.runOnIdle { l.parked = false }
        rule.waitForIdle()
        assertFalse("never while driving", present(cardTag))
    }

    /** The Reviewer (LY-3): driving off, the card goes in the very next frame, with no fade showing its words. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun drivingOffRemovesTheCardAtOnceWithoutAFade() {
        val l = Lyrics(song)
        show(l, darkCover())
        assertTrue(present(cardTag))
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { l.parked = false; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeByFrame()
        assertFalse("the card", present(cardTag))
        assertFalse("its words", present(HOME_LYRIC_TAG))
        rule.mainClock.autoAdvance = true
    }

    /** LY-2: at most 560 wide; the bell and the sub beside it, the row's right edge fixed; glass over a map, solid on the wallpaper. */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theStripBesideTheBellAndSub() {
        show(Lyrics(song), darkCover(), bell = true, sub = true)
        val strip = bounds(cardTag)
        assertTrue("at most 560: ${strip.width}", strip.width <= 560f + 1f)
        val bell = bounds(STOP_BELL); val sub = bounds(STOP_SUB)
        assertTrue("[strip][bell][sub]", strip.right <= bell.left && bell.right <= sub.left)
        assertTrue("one row", kotlin.math.abs(strip.center.y - sub.center.y) < 4f)
        assertClear()
        shot("ly2-strip-bell-sub-over-map-1280x720")
    }

    /** LY-2 (the dispatcher): over a busy map, night and day, a white cover's wash (the hardest case). */
    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theGlassOverABusyMapNight() {
        show(Lyrics(song), brightCover(), bell = true, sub = true, streets = true)
        assertClear()
        shot("ly2-glass-over-streets-1280x720-night")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theGlassOverABusyMapDay() {
        show(Lyrics(song), darkCover(), night = false, bell = true, sub = true, streets = true)
        assertClear()
        shot("ly2-glass-over-streets-1280x720-day")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theStripOnTheWallpaperByDay() {
        show(Lyrics(song), brightCover(), night = false, bell = true, map = false)
        assertClear()
        shot("ly2-strip-wallpaper-1280x720-day")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theStripAloneAtTheTopRight() {
        show(Lyrics(song), darkCover())
        val strip = bounds(cardTag)
        val root = rule.onNodeWithTag(ENGINE_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue("at the right edge (ORBIT keeps 44 dp): $strip", root.right - strip.right < 70f)
        assertClear()
        shot("ly2-strip-alone-1280x720")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun aRecycledArtworkFallsBackToTheTheme() {
        val art = darkCover().also { it.recycle() }
        assertEquals(null, ArtPalette.of(art))
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun noLyricsForTheSongMeansNoCard() {
        show(Lyrics(""), darkCover())
        assertFalse(present(cardTag))
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun onDeckBesideTheClockAndSpeed() {
        show(Lyrics(song), darkCover(), deck = true)
        assertClear()
        val card = bounds(cardTag)
        assertTrue("left of the clock", card.right <= bounds(SLOT_STATUS).left)
        assertTrue("at the top", card.top < bounds(SLOT_STATUS).bottom)
        shot("lyrics-deck-dark-cover-1280x720")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun clearOfTheOpenMusicPanel() {
        val state = show(Lyrics(song), darkCover(), bell = true)
        rule.runOnIdle { state.transport = net.prototux.aare.media.MediaTransport(canSeek = true, canPrevious = true, canNext = true) }
        val engine = rule.onNodeWithTag(ENGINE_TAG)
        engine.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Tab) }
        engine.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionCenter) }
        rule.waitForIdle()
        assertTrue(present(SLOT_MUSIC_PANEL))
        assertClear()
        assertFalse(bounds(cardTag).overlaps(bounds(SLOT_MUSIC_PANEL)))
        shot("lyrics-with-music-panel-1280x720")
    }

    @Test @Config(qualifiers = "w901dp-h543dp-land-mdpi")
    fun aSmallerScreenStillFits() {
        show(Lyrics(song), brightCover(), bell = true)
        assertClear()
        shot("lyrics-bright-cover-901x543")
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    fun theFitShrinksStepByStepThenStops() {
        var measurer: TextMeasurer? = null
        rule.setContent { measurer = rememberTextMeasurer() }
        rule.waitForIdle()
        val m = measurer!!
        val style = TextStyle(fontWeight = FontWeight.Bold)
        val w = 340
        assertEquals("short: the largest size", LyricsFit.MAX_SP, LyricsFit.size(m, "Hold on", style, w, 2, LyricsFit.MAX_SP, LyricsFit.MIN_SP))
        val mid = LyricsFit.size(m, "And I still remember every word you said to me that night", style, w, 2, LyricsFit.MAX_SP, LyricsFit.MIN_SP)
        assertTrue("longer: smaller ($mid)", mid in LyricsFit.MIN_SP until LyricsFit.MAX_SP)
        assertEquals("far too long: the smallest, then cut", LyricsFit.MIN_SP,
            LyricsFit.size(m, "word ".repeat(80), style, w, 2, LyricsFit.MAX_SP, LyricsFit.MIN_SP))
    }
}

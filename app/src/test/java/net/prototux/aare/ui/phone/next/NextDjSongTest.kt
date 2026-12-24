package net.prototux.aare.ui.phone.next

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.prototux.aare.dj.BeatGrid
import net.prototux.aare.dj.CantMix
import net.prototux.aare.dj.DjEntry
import net.prototux.aare.dj.DjFacts
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.DjSongFix
import net.prototux.aare.dj.Part
import net.prototux.aare.dj.SongAnalysis
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** DJ-APP stage 2: one song's picture, its numbers and the owner's fixes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextDjSongTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val song = DjSong(Uri.parse("content://media/1"), "Harbour Lights", "The Night Shift", 240.0, "1")
    private val entry = DjEntry(song, DjEntry.Status.READY, facts = DjFacts(120.0, true, 21, 7, -9f, 240.0))
    // 120 BPM from 0 s: 480 beats in 240 s.
    private val grid = BeatGrid(doubleArrayOf(0.0, 240.0), 480, 4, 16)
    private val analysis = SongAnalysis(240.0, 0.0, 240.0, grid, 0.9f, 21, 7, -9f, emptyList(), ByteArray(240 * 50 * 2) { 120 },
        parts = listOf(Part(Part.Kind.INTRO, 0, 32, 3), Part(Part.Kind.PEAK, 32, 64, 9)))

    private fun waitFor(t: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(t)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theNumbersAndParts() {
        rule.setDjContent { NextDjSongPage(entry, { _, _ -> analysis }, { _, _ -> DjSongFix() }, { _, _, _ -> }) }
        waitFor("8A")
        rule.onNodeWithText("Harbour Lights").assertExists()
        rule.onNodeWithText("The Night Shift · 4:00").assertExists()
        rule.onNodeWithText("120").assertExists()
        rule.onNodeWithText("Am").assertExists()
        rule.onNodeWithText("−9").assertExists()
        rule.onNodeWithText("Intro").assertExists()
        rule.onNodeWithText("Peak").assertExists()
    }

    @Test fun tempoAndNeverAreSaved() {
        val saved = mutableListOf<DjSongFix>()
        rule.setDjContent { NextDjSongPage(entry, { _, _ -> analysis }, { _, _ -> saved.lastOrNull() ?: DjSongFix() }, { _, _, f -> saved += f }) }
        waitFor("Tempo")
        rule.onNode(hasText("Tempo") and hasClickAction()).performClick()
        rule.onNodeWithText("Double: 240").performClick()
        rule.waitUntil(5_000) { saved.isNotEmpty() }
        assertEquals(2.0, saved.last().tempoFactor, 0.0)
        rule.onNode(hasText("How often") and hasClickAction()).performClick()
        rule.onNodeWithText("Never").performClick()
        rule.waitUntil(5_000) { saved.last().weight == DjSongFix.Weight.NEVER }
        rule.onNode(hasText("How often") and hasClickAction()).performClick()
        rule.onNodeWithText("More often").performClick()
        rule.waitUntil(5_000) { saved.last().weight == DjSongFix.Weight.MORE }
    }

    @Test fun mixPointsFromTheParts() {
        val saved = mutableListOf<DjSongFix>()
        rule.setDjContent { NextDjSongPage(entry, { _, _ -> analysis }, { _, _ -> saved.lastOrNull() ?: DjSongFix() }, { _, _, f -> saved += f }) }
        waitFor("Mix in from")
        rule.onNode(hasText("Mix in from") and hasClickAction()).performClick()
        rule.onNodeWithText("Peak at 0:16").performClick()
        rule.waitUntil(5_000) { saved.lastOrNull()?.mixIn == 16.0 }
        rule.onNode(hasText("Mix out from") and hasClickAction()).performClick()
        rule.onNodeWithText("Intro at 0:00").performClick()
        rule.waitUntil(5_000) { saved.last().mixOut == 0.0 && saved.last().mixIn == 16.0 }
    }

    @Test fun singingIsShownAsAnEstimate() {
        // Bars 4 to 11 sung (byte 5 of each bar), the rest not.
        val bars = net.prototux.aare.dj.Bars(0, ByteArray(120 * net.prototux.aare.dj.Bars.WIDTH) { i ->
            if (i % net.prototux.aare.dj.Bars.WIDTH == 5 && i / net.prototux.aare.dj.Bars.WIDTH in 4..11) 255.toByte() else 0
        })
        val sung = SongAnalysis(240.0, 0.0, 240.0, grid, 0.9f, 21, 7, -9f, emptyList(), ByteArray(240 * 50 * 2) { 120 }, bars, analysis.parts)
        assertEquals(listOf(8.0..24.0), sung.sung())
        rule.setDjContent { NextDjSongPage(entry, { _, _ -> sung }, { _, _ -> DjSongFix() }, { _, _, _ -> }) }
        waitFor("Singing (estimate)")
    }

    @Test fun noSingingNoLegend() {
        rule.setDjContent { NextDjSongPage(entry, { _, _ -> analysis }, { _, _ -> DjSongFix() }, { _, _, _ -> }) }
        waitFor("Intro")
        rule.onNodeWithText("Singing (estimate)").assertDoesNotExist()
    }

    @Test fun hearItMixedIntoAnother() {
        val other = DjEntry(DjSong(Uri.parse("content://media/2"), "Overpass", null, 200.0, "2"), DjEntry.Status.READY)
        val heard = mutableListOf<Pair<DjSong, DjSong>>()
        rule.setDjContent {
            NextDjSongPage(entry, { _, _ -> analysis }, { _, _ -> DjSongFix() }, { _, _, _ -> }, { listOf(entry, other) },
                kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjPreviewState()), { _, a, b -> heard += a to b }, {})
        }
        waitFor("Hear it mixed into")
        rule.onNode(hasText("Hear it mixed into") and hasClickAction()).performClick()
        // The song itself isn't offered.
        rule.onAllNodes(hasText("Harbour Lights")).fetchSemanticsNodes().size.let { assertEquals(1, it) }
        rule.onNodeWithText("Overpass").performClick()
        rule.waitUntil(5_000) { heard.isNotEmpty() }
        assertEquals(song to other.song, heard.single())
    }

    @Test fun aThumbForTheSongAndPlayNext() {
        val rated = mutableListOf<net.prototux.aare.dj.DjMix.Rating>()
        val next = mutableListOf<DjSong>()
        rule.setDjContent {
            NextDjSongPage(entry, { _, _ -> analysis }, { _, _ -> DjSongFix() }, { _, _, _ -> }, { emptyList() },
                kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjPreviewState()), { _, _, _ -> }, {},
                { _, _ -> rated.lastOrNull() ?: net.prototux.aare.dj.DjMix.Rating.NONE }, { _, _, r -> rated += r },
                kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjState(on = true)), { next += it; true })
        }
        rule.onNodeWithTag("dj-song-up").performClick()
        rule.waitUntil(5_000) { rated.lastOrNull() == net.prototux.aare.dj.DjMix.Rating.UP }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Plays more often")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Play next").performClick()
        assertEquals(listOf(song), next)
    }

    @Test fun noPlayNextWhileAutoDjIsOff() {
        rule.setDjContent {
            NextDjSongPage(entry, { _, _ -> analysis }, { _, _ -> DjSongFix() }, { _, _, _ -> }, { emptyList() },
                kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjPreviewState()), { _, _, _ -> }, {},
                { _, _ -> net.prototux.aare.dj.DjMix.Rating.NONE }, { _, _, _ -> }, kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjState()), { true })
        }
        rule.onNodeWithTag("dj-song-thumbs").assertExists()
        rule.onNodeWithText("Play next").assertDoesNotExist()
    }

    @Test fun aRoughSongSaysSafeMixesOnly() {
        val rough = entry.copy(facts = entry.facts!!.copy(rough = true))
        rule.setDjContent { NextDjSongPage(rough, { _, _ -> analysis }, { _, _ -> DjSongFix() }, { _, _, _ -> }) }
        rule.onNodeWithText("Safe mixes only until re-checked").assertExists()
    }

    @Test fun noSongPicked() {
        rule.setDjContent { NextDjSongPage(null) }
        rule.onNodeWithText("Pick a song in Your songs").assertExists()
    }

    @Test fun aSongThatCantBeMixedSaysWhy() {
        rule.setDjContent { NextDjSongPage(DjEntry(song, DjEntry.Status.CANT_MIX, CantMix.PROTECTED), { _, _ -> null }, { _, _ -> DjSongFix() }, { _, _, _ -> }) }
        rule.onNodeWithText("Protected file: the phone can't open it").assertExists()
        rule.onNodeWithText("Tempo").assertDoesNotExist()
    }

    @Test fun pureRules() {
        assertEquals(listOf(DjSpan(Part.Kind.INTRO, 0.0, 16.0), DjSpan(Part.Kind.PEAK, 16.0, 48.0)), djSpans(analysis))
        assertEquals("5:48", djClock(348.4))
        assertEquals("0:00", djClock(-1.0))
        assertEquals(62.0, djFoundBpm(124.0, 2.0), 0.0)
        assertEquals(listOf(0.0 to Part.Kind.INTRO, 16.0 to Part.Kind.PEAK), djPoints(analysis))
    }
}

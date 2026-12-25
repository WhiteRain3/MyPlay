package net.prototux.aare.ui.phone.next

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import net.prototux.aare.dj.DjHistory
import net.prototux.aare.dj.DjMix
import net.prototux.aare.dj.DjPreviewState
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.Move
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** DJ-APP stage 5: the mixes that played, with thumbs, hearing one again, and clearing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextDjHistoryTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val tmp = TemporaryFolder()

    private fun song(n: String) = DjSong(Uri.parse("content://media/$n"), n, null, 200.0, n)
    private val a = song("Harbour Lights")
    private val b = song("Overpass")
    private val songs = listOf(a, b).associateBy { it.id }

    private fun history(): DjHistory = DjHistory(File(tmp.root, "history")).apply {
        add(System.currentTimeMillis() - 60_000, a.id, b.id, Move.BASS_SWAP, 64)
        add(System.currentTimeMillis(), b.id, "gone", Move.FADE, 0)
    }

    private fun waitFor(t: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(t)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun eachMixWithItsMove() {
        val h = history()
        rule.setDjContent { NextDjHistoryPage({ h }, { songs }, MutableStateFlow(DjPreviewState()), { _, _, _ -> }, {}) }
        waitFor("Harbour Lights → Overpass")
        rule.onNodeWithText("Today").assertExists()
        rule.onNodeWithText("Overpass → A song no longer here").assertExists()
        rule.onNode(hasText("Bass swap · 16 bars", substring = true)).assertExists()
        rule.onNode(hasText("Fade", substring = true)).assertExists()
    }

    @Test fun thumbsAreSaved() {
        val h = history()
        val first = h.recent().last()
        rule.setDjContent { NextDjHistoryPage({ h }, { songs }, MutableStateFlow(DjPreviewState()), { _, _, _ -> }, {}) }
        waitFor("Harbour Lights → Overpass")
        rule.onNodeWithTag("dj-up-${first.id}").performClick()
        rule.waitUntil(5_000) { h.recent().last().rating == DjMix.Rating.UP }
        rule.onNodeWithTag("dj-down-${first.id}").performClick()
        rule.waitUntil(5_000) { h.recent().last().rating == DjMix.Rating.DOWN }
    }

    @Test fun badlyMadeIsItsOwnKind() {
        val h = history()
        val first = h.recent().last()
        rule.setDjContent { NextDjHistoryPage({ h }, { songs }, MutableStateFlow(DjPreviewState()), { _, _, _ -> }, {}) }
        rule.onNodeWithTag("dj-bad-${first.id}").performClick()
        rule.waitUntil(5_000) { h.recent().last().rating == DjMix.Rating.BAD_MIX }
        // Said in a word, not by colour alone.
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Badly made")).fetchSemanticsNodes().isNotEmpty() }
        // A thumb up afterwards replaces it; the same button again clears it.
        rule.onNodeWithTag("dj-up-${first.id}").performClick()
        rule.waitUntil(5_000) { h.recent().last().rating == DjMix.Rating.UP }
        rule.onNodeWithTag("dj-bad-${first.id}").performClick()
        rule.waitUntil(5_000) { h.recent().last().rating == DjMix.Rating.BAD_MIX }
        rule.onNodeWithTag("dj-bad-${first.id}").performClick()
        rule.waitUntil(5_000) { h.recent().last().rating == DjMix.Rating.NONE }
    }

    @Test fun aMixCanBeHeardAgain() {
        val h = history()
        val heard = mutableListOf<Pair<DjSong, DjSong>>()
        rule.setDjContent { NextDjHistoryPage({ h }, { songs }, MutableStateFlow(DjPreviewState()), { _, x, y -> heard += x to y }, {}) }
        waitFor("Harbour Lights → Overpass")
        rule.onNodeWithText("Harbour Lights → Overpass").performClick()
        assertEquals(listOf(a to b), heard)
        // A song no longer here can't be heard.
        rule.onNodeWithText("Overpass → A song no longer here").performClick()
        assertEquals(1, heard.size)
    }

    @Test fun thePreviewCard() {
        val flow = MutableStateFlow(DjPreviewState(DjPreviewState.What.PREPARING, a.id, b.id))
        var stopped = 0
        rule.setDjContent { NextDjHistoryPage({ history() }, { songs }, flow, { _, _, _ -> }, { stopped++ }) }
        waitFor("Getting the two ready…")
        flow.value = DjPreviewState(DjPreviewState.What.PLAYING, a.id, b.id, Move.LONG, 128, 0.4)
        waitFor("Playing on the phone")
        rule.onNode(hasText("Long blend · 32 bars", substring = true)).assertExists()
        rule.onNodeWithText("Stop").performClick()
        assertTrue(stopped >= 1)
        flow.value = DjPreviewState(DjPreviewState.What.BUSY)
        waitFor("Not while Auto DJ plays or a car is connected")
    }

    @Test fun clearingAsksFirst() {
        val h = history()
        rule.setDjContent { NextDjHistoryPage({ h }, { songs }, MutableStateFlow(DjPreviewState()), { _, _, _ -> }, {}) }
        waitFor("Clear mix history")
        rule.onNodeWithText("Clear mix history").performClick()
        rule.onNodeWithText("Clear").performClick()
        rule.waitUntil(5_000) { h.recent().isEmpty() }
        waitFor("No mixes yet: they show here after Auto DJ plays")
    }

    @Test fun moveWords() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        assertEquals("Quick cut · 2 beats", djMoveLine(ctx, Move.CUT, 2))
        assertEquals("Echo out · 1 bar", djMoveLine(ctx, Move.ECHO_OUT, 4))
        assertEquals("Fade", djMoveLine(ctx, Move.FADE, 0))
        Move.entries.forEach { djMoveRes(it) }
        val noon = java.util.Calendar.getInstance().apply { set(2026, 11, 23, 12, 0) }.timeInMillis
        assertEquals("Today", djDay(ctx, noon - 3_600_000, noon))
        assertEquals("Yesterday", djDay(ctx, noon - 86_400_000, noon))
    }
}

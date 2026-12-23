package net.prototux.aare.ui.phone.next

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import net.prototux.aare.dj.DjEntry
import net.prototux.aare.dj.DjFacts
import net.prototux.aare.dj.DjMix
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.Move
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** DJ-APP item 7: the spread of tempos and keys, and the songs mixed most. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextDjStatsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun e(n: String, bpm: Double?, key: Int, sure: Boolean = true) =
        DjEntry(DjSong(Uri.parse("content://media/$n"), n, "Artist", 200.0, n), DjEntry.Status.READY, facts = DjFacts(bpm, sure, key, 5, -9f, 200.0))
    private val songs = listOf(e("A", 124.0, 21), e("B", 85.0, 16), e("C", 150.0, 21), e("D", 120.0, -1, sure = false),
        DjEntry(DjSong(Uri.parse("content://media/E"), "E", null, 200.0, "E"), DjEntry.Status.TO_CHECK))
    private val mixes = listOf(DjMix(1, 0, songs[0].song.id, songs[1].song.id, Move.LONG, 64), DjMix(2, 0, songs[1].song.id, songs[0].song.id, Move.CUT, 4),
        DjMix(3, 0, songs[0].song.id, "gone", Move.FADE, 0))

    @Test fun counts() {
        val s = djStats(songs, mixes)
        // 85 → <90, 124 → 120, 150 → 140+; D's beat isn't sure, E isn't checked.
        assertEquals(listOf(1, 0, 0, 0, 1, 0, 1), s.bpm)
        // Key 21 is 8A (twice), 16 is 9A; -1 is unknown.
        assertEquals(2, s.keys[7]); assertEquals(1, s.keys[8]); assertEquals(3, s.keys.sum())
        assertEquals(listOf("A" to 3, "B" to 2), s.most.map { it.first.song.title to it.second })
    }

    @Test fun thePage() {
        rule.setDjContent { NextDjStatsPage({ songs }, { mixes }) }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Mixed most")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Speed (BPM)").assertExists()
        rule.onNodeWithText("3 mixes").assertExists()
    }

    @Test fun nothingChecked() {
        rule.setDjContent { NextDjStatsPage({ emptyList() }, { emptyList() }) }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Numbers show once songs are checked")).fetchSemanticsNodes().isNotEmpty() }
    }
}

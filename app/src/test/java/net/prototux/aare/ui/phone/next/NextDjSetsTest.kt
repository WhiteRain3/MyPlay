package net.prototux.aare.ui.phone.next

import android.content.Context
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.flow.MutableStateFlow
import net.prototux.aare.dj.DjEntry
import net.prototux.aare.dj.DjPlan
import net.prototux.aare.dj.DjPreviewState
import net.prototux.aare.dj.DjProfile
import net.prototux.aare.dj.DjSet
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.Move
import net.prototux.aare.dj.PlannedMix
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** DJ-APP stage 4: sets planned in order, with their changes, locks, moves, hearing, saving and playing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextDjSetsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun song(n: String) = DjSong(Uri.parse("content://media/$n"), n, "Artist", 200.0, n)
    private val a = song("Harbour Lights")
    private val b = song("Paper Satellites")
    private val c = song("Overpass")

    private fun planOf(songs: List<DjSong>) = DjPlan(songs, songs.zipWithNext { x, y -> PlannedMix(x.id, y.id, Move.BASS_SWAP, 64, 21, 16) }, 60.0 * 12)

    private inner class Fake : DjSetsData {
        val planned = mutableListOf<Triple<DjProfile, Int, Map<Int, String>>>()
        val again = mutableListOf<List<DjSong>>()
        val heard = mutableListOf<Pair<DjSong, DjSong>>()
        val played = mutableListOf<DjSet>()
        val saved = mutableListOf<String>()
        var sets = listOf(DjSet("1", "Friday drive", "all", listOf(a.id, b.id), 600.0))
        override fun all(ctx: Context) = sets
        override fun songs(ctx: Context, set: DjSet) = listOf(a, b)
        override fun ready(ctx: Context) = listOf(a, b, c).map { DjEntry(it, DjEntry.Status.READY) }
        override fun plan(ctx: Context, profile: DjProfile, minutes: Int, locked: Map<Int, String>, stop: () -> Boolean): DjPlan {
            planned += Triple(profile, minutes, locked); return planOf(listOf(a, b, c))
        }
        override fun again(ctx: Context, songs: List<DjSong>): DjPlan { again += songs; return planOf(songs) }
        override fun save(ctx: Context, name: String, plan: DjPlan, id: String?): DjSet { saved += name; return DjSet("2", name, "all", plan.songs.map { it.id }, plan.seconds) }
        override fun delete(ctx: Context, set: DjSet) { sets = sets - set }
        override fun play(ctx: Context, set: DjSet) { played += set }
        override val preview = MutableStateFlow(DjPreviewState())
        override fun hear(ctx: Context, from: DjSong, to: DjSong) { heard += from to to }
        override fun stopHearing() {}
    }

    private fun waitFor(t: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(t, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theSavedSets() {
        val f = Fake()
        rule.setDjContent { NextDjSetsPage(f) }
        waitFor("Friday drive")
        rule.onNodeWithText("2 songs · 10 min").assertExists()
        rule.onNodeWithText("Play").performClick()
        assertEquals("1", f.played.single().id)
    }

    @Test fun planWithAMoodAndALength() {
        val f = Fake()
        rule.setDjContent { NextDjSetPage(f, null) }
        rule.onNodeWithText("Party").performClick()
        rule.onNodeWithText("2 hours").performClick()
        rule.onNodeWithText("Plan a set").performClick()
        waitFor("3. Overpass")
        assertEquals(Triple(DjProfile.PARTY, 120, emptyMap<Int, String>()), f.planned.single())
        rule.onNodeWithText("3 songs · 12 min").assertExists()
        rule.onAllNodes(hasText("Bass swap · 16 bars · 8A → 9A")).fetchSemanticsNodes().size.let { assertEquals(2, it) }
    }

    @Test fun locksMovesAndHearing() {
        val f = Fake()
        rule.setDjContent { NextDjSetPage(f, null) }
        rule.onNodeWithText("Plan a set").performClick()
        waitFor("3. Overpass")
        // Lock the second song, plan again: it is kept at place 1.
        rule.onNodeWithTag("dj-lock-1").performClick()
        rule.onNodeWithText("Plan again").performClick()
        rule.waitUntil(5_000) { f.planned.size == 2 }
        assertEquals(mapOf(1 to b.id), f.planned[1].third)
        // Move the first song down: the changes are worked out again for the new order.
        waitFor("1. Harbour Lights")
        rule.onAllNodesWithContentDescription("Move down")[0].performClick()
        rule.waitUntil(5_000) { f.again.isNotEmpty() }
        assertEquals(listOf(b, a, c), f.again.single())
        waitFor("1. Paper Satellites")
        rule.onAllNodesWithContentDescription("Hear this change")[0].performClick()
        assertEquals(b to a, f.heard.single())
    }

    // Saving goes through NextTextDialog, whose field never lets Robolectric's clock rest (no test of the app drives one);
    // the save itself is DjSets.save. Playing a saved set is checked here.
    @Test fun aSavedSetPlays() {
        val f = Fake()
        rule.setDjContent { NextDjSetPage(f, f.sets.single()) }
        waitFor("2. Paper Satellites")
        rule.onNodeWithText("Play").performClick()
        assertEquals("1", f.played.single().id)
    }

    @Test fun anOpenSetShowsItsOrder() {
        val f = Fake()
        rule.setDjContent { NextDjSetPage(f, f.sets.single()) }
        waitFor("2. Paper Satellites")
        rule.onNodeWithText("Friday drive").assertExists()
        assertEquals(listOf(a, b), f.again.single())
        rule.onNodeWithText("Delete set").assertExists()
    }

    @Test fun theSetsEnergyCurve() {
        val f = object : DjSetsData by Fake() {
            override fun ready(ctx: Context) = listOf(a to 3, b to 6, c to 9).map { (s, e) ->
                DjEntry(s, DjEntry.Status.READY, facts = net.prototux.aare.dj.DjFacts(120.0, true, 21, e, -9f, 200.0))
            }
        }
        rule.setDjContent { NextDjSetPage(f, null) }
        rule.onNodeWithText("Plan a set").performClick()
        waitFor("3. Overpass")
        rule.onNodeWithTag("dj-energy").assertExists()
    }

    @Test fun moved() {
        assertEquals(listOf(2, 1, 3), djMoved(listOf(1, 2, 3), 0, 1))
        assertEquals(listOf(1, 2, 3), djMoved(listOf(1, 2, 3), 2, 3))
    }
}

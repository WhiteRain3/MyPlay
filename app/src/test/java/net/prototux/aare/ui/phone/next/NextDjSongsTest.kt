package net.prototux.aare.ui.phone.next

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import net.prototux.aare.Settings
import net.prototux.aare.dj.CantMix
import net.prototux.aare.dj.DjCheckState
import net.prototux.aare.dj.DjEntry
import net.prototux.aare.dj.DjFacts
import net.prototux.aare.dj.DjSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** DJ-APP stage 1: Apps › DJ › Your songs lists each song, where it stands and why it can't be mixed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextDjSongsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun song(n: String, artist: String? = "Kite District") = DjSong(Uri.parse("content://media/$n"), n, artist, 200.0, n)
    private val ready = DjEntry(song("Overpass"), DjEntry.Status.READY, facts = DjFacts(126.4, true, 21, 8, -9f, 200.0))
    private val fade = DjEntry(song("Field Recording"), DjEntry.Status.READY, facts = DjFacts(null, false, -1, 3, -20f, 200.0))
    private val toCheck = DjEntry(song("Slow Weather", "Juno Park"), DjEntry.Status.TO_CHECK)
    private val locked = DjEntry(song("Lantern Room"), DjEntry.Status.CANT_MIX, CantMix.PROTECTED)
    private val long = DjEntry(song("Sunday Long Mix"), DjEntry.Status.CANT_MIX, CantMix.TOO_LONG)
    private val failed = DjEntry(song("Voice Memo"), DjEntry.Status.CANT_MIX, CantMix.FAILED)
    private val all = listOf(ready, fade, toCheck, locked, long, failed)

    private fun waitFor(t: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(t)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun eachSongSaysWhereItStands() {
        rule.setDjContent { NextDjSongsPage({ all }, MutableStateFlow(DjCheckState()), { _, _ -> }, {}) }
        waitFor("Overpass")
        rule.onNodeWithText("Kite District · 126 BPM · 8A · energy 8").assertExists()
        rule.onNodeWithText("No clear beat: it plays, faded in and out").assertExists()
        rule.onNodeWithText("Protected file: the phone can't open it").assertExists()
        rule.onNodeWithText("Over 20 minutes: too long to prepare").assertExists()
        rule.onNodeWithText("The check broke off: it plays, faded only").assertExists()
    }

    @Test fun theCantMixFilterTryAgainAndHide() {
        val retried = mutableListOf<String>()
        rule.setDjContent { NextDjSongsPage({ all }, MutableStateFlow(DjCheckState()), { _, id -> retried += id }, {}) }
        waitFor("Can't mix 3")
        rule.onNodeWithText("Can't mix 3").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Overpass").assertDoesNotExist()
        rule.onNodeWithText("Slow Weather").assertDoesNotExist()
        // Only the failed check is worth trying again; protected and too long offer Hide.
        rule.onAllNodes(hasText("Try again")).assertCountEquals(1)
        rule.onNodeWithText("Try again").performClick()
        rule.waitUntil(5_000) { retried.isNotEmpty() }
        assertEquals(failed.song.id, retried.single())
        rule.onAllNodes(hasText("Hide"))[0].performClick()
        rule.waitForIdle()
        assertEquals(setOf(locked.song.id), Settings(ApplicationProvider.getApplicationContext()).djHidden)
        rule.onNodeWithText("Lantern Room").assertDoesNotExist()
        rule.onNodeWithText("Hidden 1").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Show again").performClick()
        rule.waitForIdle()
        assertTrue(Settings(ApplicationProvider.getApplicationContext()).djHidden.isEmpty())
    }

    @Test fun searchByTitleOrArtist() {
        rule.setDjContent { NextDjSongsPage({ all }, MutableStateFlow(DjCheckState()), { _, _ -> }, {}) }
        waitFor("Overpass")
        rule.onNodeWithTag("dj-search").performTextInput("juno")
        rule.waitForIdle()
        rule.onNodeWithText("Slow Weather").assertExists()
        rule.onNodeWithText("Overpass").assertDoesNotExist()
    }

    @Test fun theNewFilter() {
        rule.setDjContent { NextDjSongsPage({ all }, MutableStateFlow(DjCheckState()), { _, _ -> }, {}, { _, _ -> setOf(ready.song.id) }) }
        rule.onNodeWithText("New 1").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Overpass").assertExists()
        rule.onNodeWithText("Slow Weather").assertDoesNotExist()
        // A new song says so in its tag.
        rule.onNodeWithText("New", substring = false).assertExists()
    }

    @Test fun duplicatesAreShownAsGroups() {
        val a = song("Overpass"); val b = DjSong(Uri.parse("content://media/Overpass2"), "Overpass", "Kite District", 0.0, "o2")
        var only: String? = null
        val picked = mutableListOf<String?>()
        rule.setDjContent {
            NextDjSongsPage({ all }, MutableStateFlow(DjCheckState()), { _, _ -> }, {}, { _, _ -> emptySet() },
                { listOf(net.prototux.aare.dj.DjTwinGroup(listOf(a, b), only)) },
                { _, _, s -> only = s.id; picked += s.id }, { _, _ -> only = null; picked += null })
        }
        rule.onNodeWithText("Duplicates 1").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("In 2 files").assertExists()
        // No length for a file with none yet.
        rule.onNode(hasText("0:00", substring = true)).assertDoesNotExist()
        rule.onNodeWithText("The other files stay on your phone").assertExists()
        rule.onNode(hasText("plays now", substring = true)).assertExists()
        // Pick the second file: Auto DJ uses only it now; the first stays, only not played, and nothing is deleted.
        rule.onAllNodes(hasText("Use only this one"))[1].performClick()
        rule.waitUntil(5_000) { picked == listOf(b.id) }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("not played by Auto DJ", substring = true)).fetchSemanticsNodes().size == 1 }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Only this one")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Use all").performClick()
        rule.waitUntil(5_000) { picked.size == 2 && picked[1] == null }
    }

    @Test fun aSongNotListenedToAgainSaysSafeMixesOnly() {
        val rough = DjEntry(song("Glass Engine"), DjEntry.Status.READY, facts = DjFacts(124.0, true, 21, 7, -9f, 200.0, rough = true))
        rule.setDjContent { NextDjSongsPage({ listOf(rough, ready) }, MutableStateFlow(DjCheckState()), { _, _ -> }, {}) }
        rule.onNode(hasText("Safe mixes only until re-checked", substring = true)).assertExists()
        // Only on that one.
        rule.onAllNodes(hasText("Safe mixes only until re-checked", substring = true)).assertCountEquals(1)
    }

    @Test fun pureRules() {
        assertTrue(djFadeOnly(fade))
        assertFalse(djFadeOnly(ready))
        assertFalse(djFadeOnly(toCheck))
        assertEquals(listOf(ready), djShown(all, DjFilter.READY, ""))
        assertEquals(listOf(fade), djShown(all, DjFilter.FADE_ONLY, ""))
        assertEquals(listOf(toCheck), djShown(all, DjFilter.TO_CHECK, ""))
        assertEquals(3, djShown(all, DjFilter.CANT_MIX, "").size)
        assertEquals(listOf(long), djShown(all, DjFilter.ALL, "SUNDAY"))
        // Every reason has words.
        CantMix.entries.forEach { djReasonRes(it) }
        assertFalse(djCanRetry(CantMix.PROTECTED))
        assertFalse(djCanRetry(CantMix.TOO_LONG))
        assertTrue(djCanRetry(CantMix.FAILED))
        assertTrue(djCanRetry(CantMix.UNREADABLE))
        // A hidden song leaves every list but Hidden.
        assertEquals(listOf(locked), djShown(all, DjFilter.HIDDEN, "", setOf(locked.song.id)))
        assertEquals(2, djShown(all, DjFilter.CANT_MIX, "", setOf(locked.song.id)).size)
        assertEquals(listOf(fade), djShown(all, DjFilter.NEW, "", emptySet(), setOf(fade.song.id)))
    }
}

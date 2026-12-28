package net.prototux.aare.ui.phone.next

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import net.prototux.aare.Settings
import net.prototux.aare.dj.DjCheckState
import net.prototux.aare.dj.DjSong
import net.prototux.aare.dj.DjSongs
import net.prototux.aare.dj.DjSource
import net.prototux.aare.dj.KEY_DJ_FOLDERS
import net.prototux.aare.dj.MixStyle
import net.prototux.aare.dj.SongOrder
import net.prototux.aare.dj.djOrder
import net.prototux.aare.dj.djSource
import net.prototux.aare.dj.djStyle
import net.prototux.aare.dj.djHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Apps › DJ: the source, order and style write the DJ's settings; the status line; music asked for only when needed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextDjTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val settings get() = Settings(ApplicationProvider.getApplicationContext())

    private class FakeSongs(var ok: Boolean = true) : DjSongs {
        override fun allowed() = ok
        override fun sources(picked: List<Uri>) = listOf(
            DjSource(DjSource.ALL, null, 255), DjSource(DjSource.FOLDER + "/storage/Music/Party", "Party", 40),
        ) + picked.map { DjSource(DjSource.PICKED + it, "Road trip", 12) }
        override fun songs(source: String) = emptyList<DjSong>()
        override fun art(song: DjSong): ByteArray? = null
    }

    private fun show(songs: DjSongs = FakeSongs(), state: DjCheckState = DjCheckState(), refreshed: MutableList<String>? = null) {
        rule.setDjContent { NextDjPage(songs, MutableStateFlow(state), { refreshed?.add(settings.djSource) }, {}, {}) }
    }

    @Test fun theStatusLineCountsWhatIsChecked() {
        show(state = DjCheckState(known = true, ready = 212, toCheck = 40, cantMix = 3))
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("215 of 255 checked") > 0 }
        rule.onNodeWithText("3 can't be mixed · the rest while charging").assertExists()
        rule.onNodeWithText("Check now uses the battery; while charging it's free").assertExists()
    }

    @Test fun allChecked() {
        show(state = DjCheckState(known = true, ready = 1))
        rule.onNodeWithText("1 of 1 checked").assertExists()
        rule.onNodeWithText("all checked").assertExists()
        rule.onNodeWithText("Check now").assertDoesNotExist()
    }

    @Test fun checkNowAndStop() {
        val asked = mutableListOf<String>()
        val flow = MutableStateFlow(DjCheckState(known = true, ready = 2, toCheck = 3))
        rule.setDjContent { NextDjPage(FakeSongs(), flow, {}, { asked += "now" }, { asked += "stop" }) }
        rule.onNodeWithText("Check now").performClick()
        assertEquals(listOf("now"), asked)
        // Stop during any check: asked for, or because the phone charges.
        flow.value = flow.value.copy(running = true, asked = true)
        rule.onNodeWithText("Stop").performClick()
        assertEquals(listOf("now", "stop"), asked)
        flow.value = flow.value.copy(asked = false)
        rule.waitForIdle()
        rule.onNodeWithText("Stop").performClick()
        assertEquals(listOf("now", "stop", "stop"), asked)
        rule.onNodeWithText("Check now").assertDoesNotExist()
        rule.onNodeWithText("checking now").assertExists()
        // With the time left known.
        flow.value = flow.value.copy(secondsLeft = 7_200)
        rule.waitForIdle()
        rule.onNodeWithText("about 2 h left").assertExists()
    }

    @Test fun nextUpWhileAutoDjPlays() {
        val songs = listOf("Glass Harbour", "Copper Sky", "Low Tide").map { net.prototux.aare.dj.DjSong(Uri.parse("content://media/$it"), it, null, 200.0, it) }
        val playing = net.prototux.aare.dj.DjState(on = true, now = net.prototux.aare.dj.Turn(1, songs[0]), upNext = listOf(
            net.prototux.aare.dj.UpNext(songs[1], 124.0, 21, net.prototux.aare.dj.Move.DROP, planned = true),
            net.prototux.aare.dj.UpNext(songs[2], 120.0, 16, null),
        ))
        val chosen = mutableListOf<String>()
        val refused = mutableListOf<String>()
        rule.setDjContent {
            NextDjPage(FakeSongs(), MutableStateFlow(DjCheckState()), {}, {}, {}, { emptyList() }, { _, _ -> },
                MutableStateFlow(playing), { chosen += it }, { refused += it })
        }
        rule.onNodeWithText("Glass Harbour").assertExists()
        rule.onNodeWithText("Drop swap · 8A").assertExists()
        rule.onNodeWithText("Planned").assertExists()
        rule.onNodeWithText("not checked yet · 9A").assertExists()
        rule.onNodeWithText("Low Tide").performClick()
        assertEquals(listOf(songs[2].id), chosen)
        rule.onNodeWithTag("dj-not-${songs[1].id}").performClick()
        assertEquals(listOf(songs[1].id), refused)
    }

    @Test fun noNextUpWhileAutoDjIsOff() {
        show()
        rule.onNodeWithTag("dj-next-up").assertDoesNotExist()
    }

    @Test fun improvingBeatTiming() {
        // All looked at once; 1,180 of 1,300 ready ones still to be listened to again.
        val flow = MutableStateFlow(DjCheckState(known = true, ready = 1_300, toImprove = 1_180, running = true, secondsLeft = 3_600))
        rule.setDjContent { NextDjPage(FakeSongs(), flow, {}, {}, {}, { emptyList() }) }
        rule.onNodeWithText("Improving beat timing").assertExists()
        rule.onNodeWithText("120 of 1,300 · about 1 h left").assertExists()
        rule.onNodeWithText("Songs already play meanwhile, with safe mixes").assertExists()
        rule.onNodeWithText("Stop").assertExists()
        // Not running: Check now can start it.
        flow.value = flow.value.copy(running = false, secondsLeft = null)
        rule.waitForIdle()
        rule.onNodeWithText("Check now").assertExists()
    }

    @Test fun autoDjOnTheHomeScreenWritesItsSetting() {
        // DJ-5: Near a change by default; the choice is the DJ builder's Settings.djHome.
        assertEquals(net.prototux.aare.dj.DjHome.NEAR, settings.djHome)
        show()
        rule.onNodeWithText("Shows the mix coming up, in the lyrics' place").assertExists()
        rule.onNode(hasText("Auto DJ on the home screen") and hasClickAction()).performClick()
        rule.onNodeWithText("Off").performClick()
        rule.waitForIdle()
        assertEquals(net.prototux.aare.dj.DjHome.OFF, settings.djHome)
        rule.onNode(hasText("Auto DJ on the home screen") and hasClickAction()).performClick()
        rule.onNodeWithText("Always").performClick()
        rule.waitForIdle()
        assertEquals(net.prototux.aare.dj.DjHome.ALWAYS, settings.djHome)
    }

    @Test fun pauseChecking() {
        val paused = mutableListOf<Boolean>()
        val flow = MutableStateFlow(DjCheckState(known = true, ready = 70, toCheck = 1_230))
        rule.setDjContent { NextDjPage(FakeSongs(), flow, {}, {}, {}, { emptyList() }, { _, on -> paused += on; flow.value = flow.value.copy(paused = on) }) }
        rule.onNodeWithText("70 of 1,300 checked").assertExists()
        rule.onNodeWithText("Auto DJ may still check the next song it plays").assertExists()
        rule.onNode(androidx.compose.ui.test.isToggleable() and hasText("Pause checking")).performClick()
        assertEquals(listOf(true), paused)
        rule.waitForIdle()
        rule.onNodeWithText("paused", substring = false).assertExists()
        // Paused: no battery note for checking while charging.
        rule.onNodeWithText("Check now uses the battery; while charging it's free").assertDoesNotExist()
    }

    @Test fun theStatusPartsRule() {
        val w = DjStatusWords({ "$it bad" }, "all checked", "checking now", "the rest while charging", { "last checked $it" })
        assertEquals(listOf("2 bad", "the rest while charging", "last checked 5 min. ago"),
            djStatusParts(DjCheckState(known = true, ready = 1, toCheck = 1, cantMix = 2), w, "5 min. ago"))
        assertEquals(listOf("checking now"), djStatusParts(DjCheckState(known = true, toCheck = 1, running = true), w, "now"))
        assertEquals(listOf("all checked"), djStatusParts(DjCheckState(known = true, ready = 3), w, null))
        assertEquals(listOf("about 1 h 20 min left"), djStatusParts(DjCheckState(known = true, toCheck = 9, running = true, secondsLeft = 4_800), w, "now"))
        assertEquals(listOf("paused", "last checked 1 h ago"), djStatusParts(DjCheckState(known = true, toCheck = 9, paused = true), w, "1 h ago"))
        assertEquals(listOf("120 of 1300", "checking now"), djStatusParts(DjCheckState(known = true, ready = 1_300, toImprove = 1_180, running = true), w, null))
        assertEquals("under a minute", djDuration(20, w))
        assertEquals("15 min", djDuration(14 * 60 + 5, w))
        assertEquals("2 h", djDuration(7_200, w))
        assertEquals("12 h", djDuration(12 * 3_600 + 600, w))
    }

    @Test fun notCountedYet() {
        show()
        rule.onNodeWithText("Counting the songs…").assertExists()
    }

    @Test fun theOrderAndStyleWriteTheirSettings() {
        show()
        rule.onNode(hasText("Song order") and hasClickAction()).performClick()
        rule.onNodeWithText("Energy first").performClick()
        rule.waitForIdle()
        assertEquals(SongOrder.Lead.ENERGY, settings.djOrder)
        rule.onNode(hasText("Mix style") and hasClickAction()).performClick()
        rule.onNodeWithText("Long blend").performClick()
        rule.waitForIdle()
        assertEquals(MixStyle.LONG, settings.djStyle)
    }

    @Test fun theSourceListsTheFoldersWithTheirSongs() {
        val refreshed = mutableListOf<String>()
        show(refreshed = refreshed)
        rule.onNode(hasText("Music to play") and hasClickAction()).performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Party (40)") > 0 }
        rule.onNodeWithText("Party (40)").performClick()
        rule.waitForIdle()
        assertEquals(DjSource.FOLDER + "/storage/Music/Party", settings.djSource)
        // Counted again for the new source.
        rule.waitUntil(5_000) { refreshed.lastOrNull() == DjSource.FOLDER + "/storage/Music/Party" }
    }

    @Test fun musicIsAskedForOnlyWhenTheSourceNeedsIt() {
        show(FakeSongs(ok = false))
        rule.onNodeWithText("Allow music files").assertExists()
        rule.onNodeWithText("Counting the songs…").assertDoesNotExist()
        // Not counted without the permission: no "(255)" by All music.
        rule.waitForIdle()
        rule.onNodeWithText("All music").assertExists()
        rule.onNodeWithText("All music (255)").assertDoesNotExist()
    }

    @Test fun aPickedFolderPlaysWithoutTheMusicPermission() {
        val tree = "content://com.android.externalstorage.documents/tree/primary%3ARoad"
        settings.prefs.edit().putStringSet(KEY_DJ_FOLDERS, setOf(tree)).apply()
        settings.djSource = DjSource.PICKED + tree
        show(FakeSongs(ok = false))
        rule.onNodeWithText("Allow music files").assertDoesNotExist()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Road trip") > 0 }
        rule.onNodeWithText("Remove").performClick()
        rule.waitForIdle()
        assertTrue(settings.prefs.getStringSet(KEY_DJ_FOLDERS, null).orEmpty().isEmpty())
        assertEquals(DjSource.ALL, settings.djSource)
    }

    @Test fun aSavedSetCanBeTheMusicToPlay() {
        val set = net.prototux.aare.dj.DjSet("7", "Friday drive", DjSource.ALL, listOf("a", "b"), 600.0)
        rule.setDjContent { NextDjPage(FakeSongs(), MutableStateFlow(DjCheckState()), {}, {}, {}, { listOf(set) }) }
        rule.onNode(hasText("Music to play") and hasClickAction()).performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Set: Friday drive (2)") > 0 }
        rule.onNodeWithText("Set: Friday drive (2)").performClick()
        rule.waitForIdle()
        assertEquals(set.playId, settings.djSource)
    }

    @Test fun pureRules() {
        assertTrue(djNeedsMusicPermission(DjSource.ALL))
        assertTrue(djNeedsMusicPermission(DjSource.FOLDER + "/x"))
        assertFalse(djNeedsMusicPermission(DjSource.PICKED + "content://t"))
        assertEquals("Party", djFallbackSource(DjSource.FOLDER + "/storage/Music/Party").name)
        assertEquals(null, djFallbackSource(DjSource.ALL).name)
    }

    @Test fun theDjKeysHaveTheirOwnBackupArea() {
        assertEquals(BackupArea.DJ, backupAreaOf("myplay_dj_order"))
        assertEquals(BackupArea.DJ, backupAreaOf("myplay_dj_style"))
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(t: String) =
        onAllNodes(hasText(t)).fetchSemanticsNodes().size
}

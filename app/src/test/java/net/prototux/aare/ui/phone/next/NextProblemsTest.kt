package net.prototux.aare.ui.phone.next

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.io.File
import net.prototux.aare.ProblemSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** BG-1: the saved problem reports: listed newest first with version and screen, read, shared, deleted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextProblemsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private class Fake(n: Int) : ProblemStore {
        val reports = (0 until n).associate { i ->
            ProblemSnapshot.Saved(File("myplay-problem-2026121${i}-120000.txt"), 1_800_000_000_000L - i * 86_400_000L) to
                "MyPlay problem snapshot\nTaken: …\nMyPlay: 0.1.8$i (8$i)\nAndroid: 15\nCar screen: Music\n\nLog …\nline $i"
        }.toMutableMap()
        val shared = mutableListOf<String>()
        override fun list() = reports.keys.sortedByDescending { it.atMs }
        override fun read(saved: ProblemSnapshot.Saved) = reports[saved].orEmpty()
        override fun delete(saved: ProblemSnapshot.Saved) = reports.remove(saved) != null
        override fun share(saved: ProblemSnapshot.Saved) { shared += saved.name }
    }

    // The page reads on a dispatcher the tests run at once (Unconfined), so nothing waits on the IO threads,
    // which a loaded full-suite run could hold up past any timeout (the flake, seen three times).
    private fun page(f: Fake) = rule.setContent { NextProblemsPage(f, io = kotlinx.coroutines.Dispatchers.Unconfined) }

    private fun waitFor(text: String, substring: Boolean = false) =
        rule.waitUntil(20_000) { runCatching { rule.onAllNodesWithText(text, substring = substring)[0].assertExists() }.isSuccess }

    @Test fun theSummaryComesFromTheHeader() {
        assertEquals("0.1.81 (81)" to "Settings", problemSummary("MyPlay problem snapshot\nTaken: x\nMyPlay: 0.1.81 (81)\nCar screen: Settings\nLog"))
        assertEquals(null to null, problemSummary("something else"))
    }

    @Test fun noneYetSaysHowToSaveOne() {
        page(Fake(0))
        waitFor("No problem reports yet")
        rule.onNodeWithText("Set a button to Something went wrong on the Buttons page").assertExists()
    }

    @Test fun aReportOpensSharesAndDeletes() {
        val f = Fake(2)
        page(f)
        waitFor("MyPlay 0.1.80 (80) · Music")
        rule.onNodeWithText("MyPlay 0.1.81 (81) · Music").assertExists()
        rule.onNodeWithText("MyPlay 0.1.80 (80) · Music").performClick()
        waitFor("line 0", substring = true)
        rule.onNode(hasText("Share") and hasClickAction()).performClick()
        assertEquals(listOf("myplay-problem-20261210-120000.txt"), f.shared)
        rule.onNode(hasText("Delete") and hasClickAction()).performClick()
        rule.waitUntil(20_000) { f.reports.size == 1 }
        rule.waitUntil(20_000) { runCatching { rule.onNodeWithText("MyPlay 0.1.80 (80) · Music").assertDoesNotExist() }.isSuccess }
    }

    @Test fun deleteAllAsksFirst() {
        val f = Fake(3)
        page(f)
        waitFor("Delete all reports")
        rule.onNodeWithText("Delete all reports").performClick()
        assertEquals(3, f.reports.size) // asked, nothing deleted yet
        rule.onNode(hasText("Delete") and hasClickAction()).performClick()
        rule.waitUntil(20_000) { f.reports.isEmpty() }
        waitFor("No problem reports yet")
    }

    @Test fun aReportIsSharedAsAFileNotAsText() {
        // Review: a long log in EXTRA_TEXT can pass the Binder limit; the file goes through the FileProvider.
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val saved = ProblemSnapshot.save(ctx, "home, parked", List(2_000) { "01:55:${it % 60} a line of the log, number $it" }, System.currentTimeMillis())
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + PROBLEMS_AUTHORITY, saved.file)
        assertEquals("content", uri.scheme)
        val i = problemShareIntent(uri, saved.name)
        assertEquals(uri, i.getParcelableExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java))
        assertEquals(null, i.getStringExtra(android.content.Intent.EXTRA_TEXT))
        assertTrue(i.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(i.getStringExtra(android.content.Intent.EXTRA_SUBJECT)!!.startsWith("MyPlay problem "))
        ProblemSnapshot.delete(saved)
    }

    @Test fun whatLooksPersonalIsScrubbedBeforeItIsSaved() {
        val now = System.currentTimeMillis()
        val text = ProblemSnapshot.text("Music", listOf(
            "anna@example.com wrote", "call +44 20 7946 0958 back", "at 51.50735, -0.12776", "paired AA:BB:CC:DD:EE:FF",
        ), now)
        listOf("anna@example.com", "7946", "51.50735", "AA:BB:CC").forEach { assertFalse("$it survived", text.contains(it)) }
        assertTrue(text.contains("Car screen: Music"))
    }
}

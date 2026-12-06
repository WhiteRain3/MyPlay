package net.prototux.aare.ui.phone.next

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** AB-1: the car's audiobooks on the phone: the same tree, search, play, the credit. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextBooksTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun waitFor(text: String) = rule.waitUntil(5_000) { runCatching { rule.onNodeWithText(text).assertExists() }.isSuccess }

    private class Fake(var fail: Boolean = false) : BooksSource {
        val asked = mutableListOf<String>()
        val played = mutableListOf<String>()
        override suspend fun children(parentId: String): List<BookItem> {
            asked += parentId
            if (fail) throw java.io.IOException("offline")
            return when (parentId) {
                "books" -> listOf(
                    BookItem("continue", "Continue listening", null, browsable = true, playable = false),
                    BookItem("languages", "Languages", null, browsable = true, playable = false),
                )
                "continue" -> listOf(BookItem("resume:42", "Moby Dick", "Herman Melville", browsable = false, playable = true))
                "languages" -> listOf(BookItem("lang:English", "English", null, browsable = true, playable = false))
                else -> emptyList()
            }
        }
        override suspend fun search(query: String): List<BookItem> {
            asked += "search:$query"
            return listOf(BookItem("book:7", "Emma", "Jane Austen", browsable = true, playable = false))
        }
        override fun play(item: BookItem) { played += item.id }
    }

    @Test fun browseDownAndBack() {
        val f = Fake()
        rule.setContent { NextBooksPage(f) }
        waitFor("Continue listening")
        rule.onNodeWithText("Languages").performClick()
        waitFor("English")
        rule.activity.onBackPressedDispatcher.onBackPressed()
        waitFor("Continue listening")
    }

    @Test fun continueListeningPlays() {
        val f = Fake()
        rule.setContent { NextBooksPage(f) }
        waitFor("Continue listening")
        rule.onNodeWithText("Continue listening").performClick()
        waitFor("Moby Dick")
        rule.onNodeWithText("Moby Dick").performClick()
        rule.waitForIdle()
        assertEquals(listOf("resume:42"), f.played)
        rule.onNodeWithText("Playing: Moby Dick").assertExists()
    }

    @Test fun searchByTitleOrAuthor() {
        val f = Fake()
        rule.setContent { NextBooksPage(f) }
        rule.onNodeWithTag("books-search").performTextReplacement("Austen")
        rule.onNodeWithTag("books-search").performImeAction()
        waitFor("Emma")
        rule.onNodeWithText("Emma").assertExists()
        rule.onNodeWithText("Jane Austen").assertExists()
    }

    @Test fun offlineSaysSoAndTriesAgain() {
        val f = Fake(fail = true)
        rule.setContent { NextBooksPage(f) }
        waitFor("Couldn't reach LibriVox")
        f.fail = false
        rule.onNodeWithText("Try again").performClick()
        waitFor("Languages")
    }

    @Test fun theCreditIsShown() {
        rule.setContent { NextBooksPage(Fake()) }
        rule.onNodeWithText("Free public-domain readings from LibriVox", substring = true).assertExists()
    }
}

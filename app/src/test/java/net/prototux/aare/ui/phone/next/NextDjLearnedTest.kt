package net.prototux.aare.ui.phone.next

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.prototux.aare.dj.DjLearned
import net.prototux.aare.dj.Habit
import net.prototux.aare.dj.Learnt
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What Auto DJ learned (drawing 5): likes and dislikes in plain words, the songs, and starting again (asks first). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextDjLearnedTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val learned = DjLearned(34, listOf(Learnt(Habit.DROP_SWAP, 0.9f), Learnt(Habit.SHORT_MIXES, 0.5f)),
        listOf(Learnt(Habit.ECHO_OUT, 0.7f), Learnt(Habit.SPEED_JUMPS, 0.4f)), 6, 1)

    @Test fun whatItLearned() {
        rule.setDjContent { NextDjLearnedPage({ learned }, {}) }
        rule.onNodeWithText("From 34 thumbs. It stays on this phone.").assertExists()
        rule.onNodeWithText("You like").assertExists()
        rule.onNodeWithText("Drop swaps").assertExists()
        rule.onNodeWithText("You like less").assertExists()
        rule.onNodeWithText("Big jumps in speed").assertExists()
        rule.onNodeWithText("6 play more often").assertExists()
        rule.onNodeWithText("1 plays less often").assertExists()
    }

    @Test fun startingAgainAsksFirst() {
        var now = learned
        var unlearned = 0
        rule.setDjContent { NextDjLearnedPage({ now }, { unlearned++; now = DjLearned(0, emptyList(), emptyList(), 0, 0) }) }
        rule.onNodeWithText("Start again from nothing").performClick()
        assertEquals(0, unlearned)
        rule.onNodeWithText("Start again").performClick()
        rule.waitUntil(5_000) { unlearned == 1 }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Nothing yet: give a mix or a song a thumb")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun badlyMadeMixesHaveTheirOwnLine() {
        rule.setDjContent { NextDjLearnedPage({ learned.copy(thumbs = 37, badMixes = 3) }, {}) }
        rule.onNodeWithText("3 badly made mixes").assertExists()
        rule.onNodeWithText("About the mixing only: the songs kept their thumbs").assertExists()
    }

    @Test fun noBadMixLineWithoutAny() {
        rule.setDjContent { NextDjLearnedPage({ learned }, {}) }
        rule.onNodeWithText("3 badly made mixes").assertDoesNotExist()
    }

    @Test fun everyHabitHasWords() {
        Habit.entries.forEach { djHabitRes(it) }
    }
}

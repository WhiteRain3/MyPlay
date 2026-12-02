package net.prototux.aare.ui.phone.next

import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.prototux.aare.mirror.A11yRoot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/** KF-2: the card that asks for MyPlay's accessibility; root only on a tap, with its description first. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h900dp-xxhdpi")
class NextA11yTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val runs = AtomicInteger()
    private var ons = 0

    private fun show(su: Boolean, outcome: A11yRoot.Outcome = A11yRoot.Outcome.On) = rule.setContent {
        NextA11yTurnOnCard("Allow touch on phone screen", "Turn on MyPlay in Accessibility", { ons++ },
            suPresent = { su }, enable = { runs.incrementAndGet(); outcome })
    }

    @Test fun withoutSuOnlyTheSettings() {
        show(su = false)
        rule.onNodeWithText("Turn on with root").assertDoesNotExist()
        rule.onNodeWithText("never the phone's own screen", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Accessibility settings").performClick()
        assertEquals(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(rule.activity).nextStartedActivity?.action)
        assertEquals(0, runs.get())
    }

    @Test fun rootSaysWhatItDoesAndRunsOnlyOnATap() {
        show(su = true)
        // Root skips Android's consent screen, so the card carries the whole disclosure before the tap.
        listOf("replays the car's touches on the phone's screen", "checks which app is in front",
            "text, buttons and fields of the phone app shown on the car", "no other app", "never the phone's own screen",
            "Keeps and sends nothing", "Turn off in Accessibility settings")
            .forEach { rule.onNodeWithText(it, substring = true).assertExists() }
        rule.waitForIdle()
        assertEquals(0, runs.get()) // never on its own
        rule.onNodeWithText("Turn on with root").performClick()
        rule.waitUntil(5_000) { ons == 1 }
        assertEquals(1, runs.get())
        assertEquals(null, shadowOf(rule.activity).nextStartedActivity)
    }

    @Test fun whenRootCantItSaysWhyAndOpensTheSettings() {
        show(su = true, outcome = A11yRoot.Outcome.Failed("su refused"))
        rule.onNodeWithText("Turn on with root").performClick()
        rule.waitUntil(5_000) { shadowOf(rule.activity).peekNextStartedActivity() != null }
        assertEquals(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(rule.activity).nextStartedActivity?.action)
        rule.onNodeWithText("Root couldn't: su refused").assertExists()
        assertEquals(0, ons)
    }
}

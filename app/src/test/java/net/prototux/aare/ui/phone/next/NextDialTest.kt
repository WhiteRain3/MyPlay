package net.prototux.aare.ui.phone.next

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import net.prototux.aare.Settings
import net.prototux.aare.host.CarAppInfo
import net.prototux.aare.host.PhoneApp
import net.prototux.aare.ui.car.myplay.Dial
import net.prototux.aare.ui.car.myplay.DialSlot
import net.prototux.aare.ui.car.myplay.DialTarget
import net.prototux.aare.ui.car.myplay.World
import net.prototux.aare.ui.car.myplay.dialLabel
import net.prototux.aare.ui.car.myplay.myplayDial
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** DE-1: Car › Dial sets each place, swaps two, resets, and offers the apps by the car's own ids. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextDialTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val settings get() = Settings(ApplicationProvider.getApplicationContext())

    @Test fun aPlaceTakesATarget() {
        rule.setContent { NextDialPage() }
        rule.onNodeWithText("Up").performClick()
        rule.onNodeWithText("Audiobooks").performClick()
        rule.waitForIdle()
        assertEquals(DialTarget.Audiobooks, settings.myplayDial[DialSlot.UP])
        assertEquals(DialTarget.Of(World.CALLS), settings.myplayDial[DialSlot.RIGHT])
    }

    @Test fun twoPlacesSwap() {
        rule.setContent { NextDialPage() }
        rule.onNodeWithText("Swap two places").performClick()
        // The sheet's rows sit over the page's, with the same names: the last of each is the sheet's.
        rule.onAllNodesWithTextLast("Up")
        rule.onAllNodesWithTextLast("Push (middle)")
        rule.waitForIdle()
        assertEquals(DialTarget.Of(World.APPS), settings.myplayDial[DialSlot.UP])
        assertEquals(DialTarget.Of(World.NAVIGATE), settings.myplayDial[DialSlot.CENTRE])
    }

    @Test fun resetPutsTheDialBack() {
        settings.myplayDial = Dial.swap(Dial.DEFAULT, DialSlot.LEFT, DialSlot.RIGHT)
        rule.setContent { NextDialPage() }
        rule.onNodeWithText("Reset to defaults").performClick()
        rule.onAllNodesWithTextLast("Reset to defaults")
        rule.waitForIdle()
        assertEquals(Dial.DEFAULT, settings.myplayDial)
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTextLast(text: String) {
        // The dialog's button carries the same words as the page's: the last one is the dialog's.
        val nodes = onAllNodes(androidx.compose.ui.test.hasText(text) and androidx.compose.ui.test.hasClickAction())
        nodes[nodes.fetchSemanticsNodes().size - 1].performClick()
    }

    @Test fun anAppIsNeverMissingWhileTheListsLoad() {
        // Review low on 9260503: before loadLists answers, an app place reads "Loading…", then its name.
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val app = DialTarget.App("media:com.spotify.music")
        assertEquals("Loading…", dialTargetName(ctx, app, null, "Loading…"))
        assertEquals("Spotify", dialTargetName(ctx, app, listOf("media:com.spotify.music" to "Spotify"), "Loading…"))
        assertEquals(dialLabel(ctx, app, null), dialTargetName(ctx, app, emptyList(), "Loading…")) // loaded, and not there
        assertEquals(dialLabel(ctx, DialTarget.Home), dialTargetName(ctx, DialTarget.Home, null, "Loading…"))
    }

    @Test fun appsCarryTheCarsIds() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val l = Lists(
            listOf(CarAppInfo(ComponentName("com.waze", "com.waze.CarService"), "Waze", null, emptySet(), 1, emptySet())),
            listOf(PhoneApp("com.spotify.music", "Spotify", null), PhoneApp(ctx.packageName, "Audiobooks", null)),
            listOf(PhoneApp("org.thoughtcrime.securesms", "Signal", null), PhoneApp("com.whatsapp", "WhatsApp", null)),
        )
        // hidden_apps holds package names, as the car's grid reads it (review low on 3ad04e3).
        val got = dialApps(ctx, l, hidden = setOf("org.thoughtcrime.securesms", "com.hidden.app"), standalone = true,
            allowed = setOf("com.example.app", "com.hidden.app"))
        assertEquals(listOf("car:com.waze/.CarService", "media:com.spotify.music", "messages:com.whatsapp", "standalone:com.example.app"), got.map { it.first })
    }
}

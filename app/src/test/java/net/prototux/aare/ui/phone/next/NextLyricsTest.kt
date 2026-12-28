package net.prototux.aare.ui.phone.next

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import net.prototux.aare.Settings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** LY-1: Car › Lyrics writes its two settings, asks for the music files in context, and credits LRCLIB. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xxhdpi")
class NextLyricsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val prefs get() = Settings(ApplicationProvider.getApplicationContext()).prefs

    @Test fun theSwitchesWriteTheirKeys() {
        rule.setContent { NextLyricsPage() }
        rule.onNode(isToggleable() and hasText("Lyrics on the car")).performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.getBoolean("myplay_lyrics", true))
        rule.onNode(isToggleable() and hasText("Only local lyrics files")).assertIsNotEnabled()
        rule.onNode(isToggleable() and hasText("Lyrics on the car")).performClick()
        rule.onNode(isToggleable() and hasText("Only local lyrics files")).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.getBoolean("myplay_lyrics", false))
        assertEquals(true, prefs.getBoolean("myplay_lyrics_local_only", false))
    }

    @Test fun showOnHomeScreenWritesItsKey() {
        // LY-2: myplay_lyrics_home, off by default; greyed while lyrics are off.
        rule.setContent { NextLyricsPage() }
        rule.onNode(isToggleable() and hasText("Show on home screen")).performClick()
        rule.waitForIdle()
        assertEquals(true, prefs.getBoolean("myplay_lyrics_home", false))
        rule.onNode(isToggleable() and hasText("Lyrics on the car")).performClick()
        rule.onNode(isToggleable() and hasText("Show on home screen")).assertIsNotEnabled()
    }

    @Test fun localOnlyWithoutMusicFilesAsksForThem() {
        rule.setContent { NextLyricsPage() }
        rule.onNodeWithText("Allow music files").assertExists()
        rule.onNode(isToggleable() and hasText("Only local lyrics files")).performClick()
        rule.waitForIdle()
        val asked = shadowOf(rule.activity).lastRequestedPermission?.requestedPermissions?.toList()
        assertEquals(listOf(MUSIC_PERMISSION), asked)
    }

    @Test fun noAskOnceAllowed() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(MUSIC_PERMISSION)
        rule.setContent { NextLyricsPage() }
        rule.onNodeWithText("Allow music files").assertDoesNotExist()
    }

    @Test fun theMicrophoneIsAskedForTheCarsSyncWhileLyricsAreOn() {
        // LS-1: Measure in the car's lyrics view listens about 6 s; the car's notice opens this page.
        rule.setContent { NextLyricsPage() }
        rule.onNodeWithText("Allow the microphone").assertExists()
        rule.onNode(isToggleable() and hasText("Lyrics on the car")).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Allow the microphone").assertDoesNotExist()
    }

    @Test fun noMicrophoneCardOnceAllowed() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        rule.setContent { NextLyricsPage() }
        rule.onNodeWithText("Allow the microphone").assertDoesNotExist()
    }

    @Test fun theAutoDjStripNoteIsShown() {
        rule.setContent { NextLyricsPage() }
        rule.onNodeWithText("Near an Auto DJ mix, the car shows the next song instead").assertExists()
    }

    @Test fun theCreditIsShown() {
        rule.setContent { NextLyricsPage() }
        rule.onNodeWithText("Lyrics from LRCLIB (lrclib.net), a free and open lyrics database").assertExists()
    }
}

package net.prototux.aare.ui.car

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** SO-1: the sound-only tile says what plays, plays and pauses, and asks for the picture. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SoundOnlyTileTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun itsButtonsDoTheirJobs() {
        var plays = 0
        var pictures = 0
        rule.setContent {
            SoundOnlyTile(title = "Rick and Morty clip", playing = true, parked = false, onPlayPause = { plays++ }, onShowPicture = { pictures++ })
        }
        rule.onNodeWithText("Rick and Morty clip").assertExists()
        rule.onNodeWithText("Sound only while driving").assertExists()
        rule.onNodeWithTag(SOUND_ONLY_PLAY_TAG).performClick()
        rule.onNodeWithText("Rick and Morty clip").performClick()
        // SO-3: a stop on every tile.
        rule.onNodeWithTag(SOUND_ONLY_STOP_TAG).assertExists()
        assertEquals(1, plays)
        assertEquals(1, pictures)
    }

    @Test fun parkedItOffersThePicture() {
        rule.setContent { SoundOnlyTile(title = null, playing = false, parked = true, onPlayPause = {}, onShowPicture = {}) }
        rule.onNodeWithText("Show the picture").assertExists()
    }

    /** SO-2: an app with no media session of its own: its name, and no play or pause. */
    @Test fun noControlsWithoutASession() {
        var stops = 0
        rule.setContent { SoundOnlyTile(title = "MovieBox Pro", playing = false, parked = false, controls = false, onPlayPause = {}, onShowPicture = {}, onStop = { stops++ }) }
        rule.onNodeWithText("MovieBox Pro").assertExists()
        rule.onNodeWithTag(SOUND_ONLY_PLAY_TAG).assertDoesNotExist()
        // SO-3: a stop instead, so its sound can always be ended while moving.
        rule.onNodeWithTag(SOUND_ONLY_STOP_TAG).performClick()
        assertEquals(1, stops)
    }
}

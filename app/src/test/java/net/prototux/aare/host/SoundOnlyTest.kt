package net.prototux.aare.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.prototux.aare.Settings
import net.prototux.aare.media.MediaApp
import net.prototux.aare.media.MediaHub
import net.prototux.aare.media.PlaybackInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** SO-1: a phone app's video picture follows the car alone: unknown is moving, nothing lifts it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SoundOnlyTest {
    private class FakeMedia : MediaHub {
        override val apps = MutableStateFlow<List<MediaApp>>(emptyList())
        override val playback: StateFlow<PlaybackInfo?> = MutableStateFlow(null)
        override fun select(app: MediaApp) {}
        override fun playPause() {}
        override fun next() {}
        override fun previous() {}
        override fun pause() {}
        @Composable override fun Screen(app: MediaApp, driving: Boolean, modifier: Modifier) {}
        override fun release() {}
    }

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val settings = Settings(context)
    private val runtime by lazy { CarRuntime(context, CoroutineScope(Dispatchers.Unconfined), settings, FakeMedia(), ownsMedia = false, primary = false) }

    @Test fun unknownCountsAsMoving() {
        assertFalse("no word from the car yet", runtime.ui.videoParked)
        runtime.carDriving(false)
        assertTrue(runtime.ui.videoParked)
        runtime.carDriving(true)
        assertFalse(runtime.ui.videoParked)
    }

    /** The owner: no setting, toggle or hidden switch shows the picture while moving; passenger mode lifts only the rest. */
    @Test fun passengerModeNeverShowsThePictureWhileMoving() {
        settings.ignoreDriving = true
        runtime.carDriving(true)
        assertFalse("passenger mode lifts the other limits", runtime.ui.drivingRestricted)
        assertFalse("but never the video picture", runtime.ui.videoParked)
    }

    @Test fun thePictureComesBackOnlyWhenParked() {
        runtime.ui.soundOnly = "com.example.video"
        runtime.carDriving(true)
        assertFalse(runtime.showSoundOnlyPicture())
        // Parked: no app entry for it here, so still nothing opens, but it is no longer refused for moving.
        runtime.carDriving(false)
        assertTrue(runtime.ui.videoParked)
        assertNull(runtime.ui.apps.firstOrNull { it.packageName == "com.example.video" })
    }
}

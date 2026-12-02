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
    /** A car session's runtime: the car's word decides. */
    private val runtime by lazy { CarRuntime(context, CoroutineScope(Dispatchers.Unconfined), settings, FakeMedia(), ownsMedia = false, primary = true) }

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

    /** SO-3: with no driving status from the car, its own speed decides: 0 held 3 s is parked. */
    @Test fun withNoDrivingStatusTheCarsSpeedDecides() {
        runtime.carSpeedKmh(0f)
        assertFalse("not yet 3 s", runtime.ui.videoParked)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(3_100))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(3_100))
        assertTrue(runtime.ui.videoParked)
        runtime.carSpeedKmh(12f)
        assertFalse(runtime.ui.videoParked)
        // The car's driving status, once it sends one, wins over the speed.
        runtime.carSpeedKmh(0f)
        runtime.carDriving(true)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(3_100))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(3_100))
        assertFalse(runtime.ui.videoParked)
    }

    /** SO-2: the phone's Preview is parked until its pretend speed says otherwise. */
    @Test fun thePreviewStartsParked() {
        val preview = CarRuntime(context, CoroutineScope(Dispatchers.Unconfined), settings, FakeMedia(), ownsMedia = false, primary = false)
        assertTrue(preview.ui.videoParked)
        preview.pretendSpeed(30f)
        assertFalse(preview.ui.videoParked)
    }

    /** ST-1: a web link sent to the car that no phone app opens goes to the car's browser, its picture only while parked. */
    /** refreshApps builds the list off the main thread: wait for it (at most 5 s). */
    private fun appsBuilt(has: (List<net.prototux.aare.ui.car.CarAppEntry>) -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!has(runtime.ui.apps) && System.currentTimeMillis() < until) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    @Test fun aLinkNoPhoneAppOpensGoesToTheCarsBrowser() {
        settings.browser = true
        runtime.refreshApps()
        appsBuilt { apps -> apps.any { it.id == CarRuntime.BROWSER_ID } }
        assertTrue(runtime.openVideo("https://example.com/page"))
        org.junit.Assert.assertEquals("https://example.com/page", runtime.ui.browserLink)
        org.junit.Assert.assertEquals(net.prototux.aare.ui.car.CarScreen.App(CarRuntime.BROWSER_ID), runtime.ui.screen)
    }

    @Test fun withoutTheBrowserItSaysSo() {
        settings.browser = false
        runtime.refreshApps()
        appsBuilt { apps -> apps.isNotEmpty() }
        assertFalse(runtime.openVideo("https://example.com/page"))
        assertNull(runtime.ui.browserLink)
    }
}

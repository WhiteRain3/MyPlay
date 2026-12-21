package net.prototux.aare.ui.car

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import net.prototux.aare.car.MirroredKeys
import net.prototux.aare.ui.theme.CarTheme
import net.prototux.aare.ui.theme.CarThemes
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * YT-1 (the owner: "a bluish overlay on top of" YouTube, "filter maybe"): the knob's stop over a phone
 * app on the car screen holds the car focus the whole time the app is open; its focus look must not
 * tint the app's picture, only ring it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MirroredStopTintTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @After fun touchAgain() { CarFocusVisibility.keyInput = false }

    /** A stand-in for a video frame: black, white, red and a mid grey, side by side. */
    private val stripes = listOf(Color.Black, Color.White, Color(0xFFE53935), Color(0xFF808080))

    private fun show(night: Boolean) {
        CarFocusVisibility.keyInput = true // the knob was used: the car focus shows
        rule.setContent {
            CarTheme(night = night, theme = CarThemes.byId("aare")) {
                Box(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxSize()) { stripes.forEach { c -> Box(Modifier.weight(1f).fillMaxHeight().background(c)) } }
                    MirroredKeyStop(MirroredKeys.TurnMode.UP_DOWN, send = { _, _ -> }, takeRing = true, hintOnce = { false })
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
    }

    /** The picture in the middle of each stripe, as drawn with the stop over it. */
    private fun sample(name: String): List<Int> {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/reports/myplay-screens/yt1").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return stripes.indices.map { i -> bmp.getPixel(bmp.width * (2 * i + 1) / (2 * stripes.size), bmp.height / 2) }
    }

    private fun assertUntinted(night: Boolean) {
        show(night)
        val seen = sample("mirrored-stop-${if (night) "night" else "day"}")
        stripes.zip(seen).forEach { (want, got) ->
            assertTrue("the app's picture is drawn as it is: wanted ${Integer.toHexString(want.toArgb())}, got ${Integer.toHexString(got)}", want.toArgb() == got)
        }
    }

    @Test fun noTintAtNight() = assertUntinted(night = true)
    @Test fun noTintByDay() = assertUntinted(night = false)
}

package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** LY-3: the card's colours from artwork, and their contrast. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricsCardColoursTest {
    private val nightTheme = LyricsTheme(Color(0xFF0B1318), Color(0xFFEEF1F7), Color(0xFFA78BFA))
    private val dayTheme = LyricsTheme(Color(0xFFE9EEF2), Color(0xFF0E121B), Color(0xFF7C5CE0))

    private fun art(paint: (x: Int, y: Int) -> Int) = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
        for (x in 0 until 64) for (y in 0 until 64) setPixel(x, y, paint(x, y))
    }

    /** A night-time cover: near black with a red band. */
    private val dark = art { _, y -> if (y in 40..48) 0xFFE0343A.toInt() else 0xFF0A0A12.toInt() }
    /** A bright cover: pale yellow with a teal sun. */
    private val bright = art { x, y -> if ((x - 32) * (x - 32) + (y - 28) * (y - 28) < 180) 0xFF13B5A8.toInt() else 0xFFFFF1B0.toInt() }
    /** A black-and-white photo. */
    private val grey = art { x, _ -> android.graphics.Color.rgb(x * 4, x * 4, x * 4) }

    private fun contrast(a: Color, b: Color) = ColorUtils.calculateContrast(a.toArgb(), b.copy(alpha = 1f).toArgb())

    /** The text reads on both ends of the background, and where the accent's glow is (its worst place). */
    private fun assertReads(c: LyricsCardColours) {
        val glowed = Color(ColorUtils.compositeColors(c.glow.toArgb(), c.top.toArgb()))
        for (bg in listOf(c.top, c.bottom, glowed)) {
            assertTrue("line ${contrast(c.line, bg)}", contrast(c.line, bg) >= LyricsColours.MIN_CONTRAST)
            assertTrue("next ${contrast(c.next, bg)}", contrast(c.next, bg) >= LyricsColours.MIN_CONTRAST)
            assertTrue("accent ${contrast(c.accent, bg)}", contrast(c.accent, bg) >= LyricsColours.MIN_CONTRAST)
        }
    }

    @Test fun aDarkCoverGivesADarkCardWithItsRedAsAccent() {
        val s = ArtPalette.of(dark)!!
        val accent = FloatArray(3).also { ColorUtils.colorToHSL(s.accent!!, it) }
        assertTrue("red accent ${accent[0]}", accent[0] < 15f || accent[0] > 345f)
        assertReads(LyricsColours.of(s, nightTheme))
    }

    @Test fun aBrightCoverStillGivesReadableText() {
        val s = ArtPalette.of(bright)!!
        val base = FloatArray(3).also { ColorUtils.colorToHSL(s.base, it) }
        assertTrue("the base is dark: ${base[2]}", base[2] <= 0.2f)
        assertNotNull("the teal is the accent", s.accent)
        assertReads(LyricsColours.of(s, nightTheme))
    }

    @Test fun greyArtHasNoAccentAndUsesTheTheme() {
        val s = ArtPalette.of(grey)!!
        assertNull(s.accent)
        val c = LyricsColours.of(s, nightTheme)
        assertReads(c)
    }

    @Test fun noArtworkUsesTheThemeByNightAndByDay() {
        assertReads(LyricsColours.of(null, nightTheme))
        val day = LyricsColours.of(null, dayTheme)
        assertReads(day)
        assertTrue("day: a light card", ColorUtils.calculateLuminance(day.top.toArgb()) > 0.5)
    }

    @Test fun aMostlyTransparentArtworkGivesNoSwatch() {
        assertNull(ArtPalette.of(art { x, _ -> if (x < 10) 0xFFFF0000.toInt() else 0 }))
    }

    @Test fun theSwatchIsKeptPerSong() {
        val a = ArtPalette.cached("song-a", dark)
        assertEquals(a, ArtPalette.cached("song-a", bright))
    }

    @Test fun aPoorThemeIsMadeToRead() {
        // A theme whose text barely differs from its surface: the surface moves until it reads.
        assertReads(LyricsColours.of(null, LyricsTheme(Color(0xFF666666), Color(0xFF888888), Color(0xFF7777AA))))
    }
}

package net.prototux.aare.ui.car.myplay

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils

/** LY-3: what the home's lyrics card shows: its lines, and the song's artwork for its colours. */
data class HomeLyricCard(val lyric: HomeLyric, val art: Bitmap?, val songKey: String)

/** LY-3: the card (its test tag), the gap's note and dots, and the next line. */
const val LYRICS_CARD_TAG = "home_lyrics_card"
const val LYRICS_GAP_TAG = "home_lyrics_gap"
const val LYRICS_NEXT_TAG = "home_lyrics_next"

/** LY-3: the colours a skin's theme gives the card when the artwork gives none. */
data class LyricsTheme(val surface: Color, val text: Color, val accent: Color)

/**
 * LY-3: the card's colours. [top] to [bottom] is its background; [edge] its thin border; [accent]
 * the bar by the line sung and the gap's note and dots; [line] the line sung, [next] the next.
 * Every text colour reads at [LyricsColours.MIN_CONTRAST] or better on the background, glow included.
 */
@Immutable
data class LyricsCardColours(val top: Color, val bottom: Color, val edge: Color, val accent: Color, val line: Color, val next: Color, val glow: Color)

/**
 * LY-3: the artwork's own tones, from a small sample of it: [base], a dark muted tone of its
 * dominant colour (or a near-neutral dark for grey art), and [accent], its most vivid colour
 * (null when it has none). Plain arithmetic on 576 pixels: no library, cheap enough per song.
 */
object ArtPalette {
    data class Swatch(val base: Int, val accent: Int?)

    private const val SIDE = 24
    private const val BUCKETS = 12

    /**
     * Null when the artwork is mostly transparent (nothing to take colours from), or can't be read
     * (a recycled bitmap, say): the theme's colours then.
     */
    fun of(art: Bitmap): Swatch? = runCatching { sample(art) }.getOrNull()

    private fun sample(art: Bitmap): Swatch? {
        if (art.isRecycled || art.width <= 0 || art.height <= 0) return null
        val src = if (art.config == Bitmap.Config.HARDWARE) art.copy(Bitmap.Config.ARGB_8888, false) ?: return null else art
        val small = Bitmap.createScaledBitmap(src, SIDE, SIDE, true)
        val px = IntArray(SIDE * SIDE).also { small.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) }
        if (small !== src) small.recycle()
        val hsl = FloatArray(3)
        var opaque = 0
        // Per hue bucket: how many colourful pixels, and their summed hue, saturation and lightness.
        val count = IntArray(BUCKETS); val hue = FloatArray(BUCKETS); val sat = FloatArray(BUCKETS); val light = FloatArray(BUCKETS)
        val vivid = IntArray(BUCKETS); val vHue = FloatArray(BUCKETS); val vSat = FloatArray(BUCKETS)
        var colourful = 0
        for (c in px) {
            if (android.graphics.Color.alpha(c) < 128) continue
            opaque++
            ColorUtils.colorToHSL(c, hsl)
            val (h, s, l) = Triple(hsl[0], hsl[1], hsl[2])
            if (s < 0.15f || l < 0.08f || l > 0.95f) continue
            colourful++
            val b = ((h / 360f) * BUCKETS).toInt().coerceIn(0, BUCKETS - 1)
            count[b]++; hue[b] += h; sat[b] += s; light[b] += l
            if (s >= 0.35f && l in 0.25f..0.85f) { vivid[b]++; vHue[b] += h; vSat[b] += s }
        }
        if (opaque < px.size / 2) return null
        // The accent: the bucket with the most vivid colour (how many times how saturated).
        val best = vivid.indices.maxBy { if (vivid[it] == 0) 0f else vivid[it] * (vSat[it] / vivid[it]) }
        val accentHue = if (vivid[best] < px.size / 40) null else vHue[best] / vivid[best]
        val accent = accentHue?.let { h ->
            val s = (vSat[best] / vivid[best]).coerceIn(0.55f, 0.9f)
            ColorUtils.HSLToColor(floatArrayOf(h, s, 0.62f))
        }
        // The base: the dominant hue, dark and muted; grey art gives a near-neutral dark. A pale
        // dominant colour (cream, pastel) darkens to mud, so the accent's hue is taken then.
        val dom = count.indices.maxBy { count[it] }
        val base = if (colourful < opaque / 7 || count[dom] == 0) {
            ColorUtils.HSLToColor(floatArrayOf(accentHue ?: 220f, if (accentHue != null) 0.22f else 0.08f, 0.13f))
        } else {
            val pale = light[dom] / count[dom] > 0.72f
            val h = if (pale && accentHue != null) accentHue else hue[dom] / count[dom]
            val s = (sat[dom] / count[dom] * 0.6f).coerceIn(0.18f, 0.45f)
            ColorUtils.HSLToColor(floatArrayOf(h, s, 0.15f))
        }
        return Swatch(base, accent)
    }

    /** The last songs' swatches (the artwork is the same while a song plays): a sample per song, not per frame. */
    private val cache = LruCache<String, Optional>(24)
    private class Optional(val swatch: Swatch?)

    fun cached(key: String, art: Bitmap): Swatch? =
        (cache.get(key) ?: Optional(of(art)).also { cache.put(key, it) }).swatch
}

/** LY-3, pure: the card's colours from the artwork's [swatch], or [theme]'s when there is none. */
object LyricsColours {
    const val MIN_CONTRAST = 4.5
    private val LIGHT_TEXT = 0xFFF4F6FA.toInt()
    private val DARK_TEXT = 0xFF0E121B.toInt()
    /** How much of the accent glows at the card's corner. */
    private const val GLOW = 0.16f

    fun of(swatch: ArtPalette.Swatch?, theme: LyricsTheme): LyricsCardColours {
        val themeAccent = theme.accent.toArgb()
        var text: Int
        var top: Int
        if (swatch != null) {
            text = LIGHT_TEXT
            top = swatch.base
        } else {
            text = opaque(theme.text.toArgb())
            top = opaque(theme.surface.toArgb())
        }
        val accentRaw = swatch?.accent ?: themeAccent
        // The background darkens (light text) or lightens (dark text) until the text reads on it,
        // with the accent's glow at its corner taken into account. A text too grey for any
        // background gives way to near white or near black, whichever reads better.
        fun reads() = ColorUtils.calculateContrast(text, worstBackground(top, accentRaw)) >= MIN_CONTRAST
        fun settle() { var n = 0; while (!reads() && n++ < 50) top = shift(top, if (isLight(text)) -0.02f else 0.02f) }
        settle()
        if (!reads()) {
            text = if (ColorUtils.calculateContrast(LIGHT_TEXT, top) >= ColorUtils.calculateContrast(DARK_TEXT, top)) LIGHT_TEXT else DARK_TEXT
            settle()
        }
        val bottom = shift(top, if (isLight(text)) -0.05f else 0.03f)
        val worst = worstBackground(top, accentRaw)
        // The accent, as text (the gap's note), reads too: lighter on dark, darker on light.
        var accent = accentRaw
        var n = 0
        while (ColorUtils.calculateContrast(accent, worst) < MIN_CONTRAST && n++ < 40) accent = shift(accent, if (isLight(text)) 0.03f else -0.03f)
        // The line sung: the text tinted with the accent, as much as still reads (at most a quarter).
        var tint = 0.25f
        var line = ColorUtils.blendARGB(text, accent, tint)
        while (ColorUtils.calculateContrast(line, worst) < MIN_CONTRAST && tint > 0f) {
            tint = (tint - 0.05f).coerceAtLeast(0f); line = ColorUtils.blendARGB(text, accent, tint)
        }
        // The next line: dimmer, but never below the contrast.
        var share = 0.62f
        var next = ColorUtils.blendARGB(worst, text, share)
        while (ColorUtils.calculateContrast(next, worst) < MIN_CONTRAST && share < 1f) {
            share = (share + 0.04f).coerceAtMost(1f); next = ColorUtils.blendARGB(worst, text, share)
        }
        return LyricsCardColours(
            top = Color(top), bottom = Color(bottom), edge = Color(accent).copy(alpha = 0.55f), accent = Color(accent),
            line = Color(line), next = Color(next), glow = Color(accentRaw).copy(alpha = GLOW),
        )
    }

    /** The background where it is lightest for light text (darkest for dark text): the glow's corner. */
    private fun worstBackground(top: Int, accent: Int): Int =
        ColorUtils.compositeColors(ColorUtils.setAlphaComponent(accent, (GLOW * 255).toInt()), top)

    private fun opaque(c: Int) = ColorUtils.setAlphaComponent(c, 255)
    private fun isLight(c: Int) = ColorUtils.calculateLuminance(c) > 0.5
    private fun shift(c: Int, dl: Float): Int {
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(c, it) }
        hsl[2] = (hsl[2] + dl).coerceIn(0f, 1f)
        return ColorUtils.HSLToColor(hsl)
    }
}

/** LY-3: the sizes the line sung may take, largest first: wrap to two lines, then shrink, then (only then) "…". */
object LyricsFit {
    const val MAX_SP = 26
    const val MIN_SP = 18
    const val STEP_SP = 2
    const val LINES = 2
    // KA-3 (#9): the next line readable at a glance (it was 14-17).
    const val NEXT_MAX_SP = 20
    const val NEXT_MIN_SP = 16

    /** The largest size from [maxSp] down to [minSp] at which [text] fits [maxLines] lines of [widthPx]; [minSp] when none does. */
    fun size(measurer: TextMeasurer, text: String, style: TextStyle, widthPx: Int, maxLines: Int, maxSp: Int, minSp: Int): Int {
        var sp = maxSp
        while (sp > minSp) {
            val r = measurer.measure(text, style.copy(fontSize = sp.sp, lineHeight = (sp * 1.18f).sp), overflow = TextOverflow.Clip,
                maxLines = maxLines, constraints = Constraints(maxWidth = widthPx.coerceAtLeast(1)))
            if (!r.hasVisualOverflow) return sp
            sp -= STEP_SP
        }
        return minSp
    }
}

/** LY-3: [text] at the largest size that fits (see [LyricsFit]), cut with "…" only at the smallest. */
@Composable
private fun FitText(text: String, color: Color, weight: FontWeight, maxSp: Int, minSp: Int, maxLines: Int, tag: String, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val base = TextStyle(fontWeight = weight)
        val width = constraints.maxWidth
        val sp = remember(text, width, maxSp, minSp) { LyricsFit.size(measurer, text, base, width, maxLines, maxSp, minSp) }
        Text(text, style = base.copy(color = color, fontSize = sp.sp, lineHeight = (sp * 1.18f).sp), maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag(tag))
    }
}

/**
 * LY-3: the home's lyrics card. The line sung (up to two lines, shrinking before it is ever cut)
 * by a thin bar in the artwork's accent, the next line under it, smaller and dimmer; in a gap a
 * note and three dots that fill as the next line nears. Its height never changes with its lines,
 * so nothing round it moves. Calm motion only: lines slide a little and fade (260 ms), colours
 * ease over 600 ms when the song changes.
 */
@Composable
fun LyricsCard(card: HomeLyricCard, theme: LyricsTheme, width: Dp, modifier: Modifier = Modifier) {
    val swatch = remember(card.songKey, card.art) { card.art?.let { ArtPalette.cached(card.songKey + "#" + System.identityHashCode(it), it) } }
    val target = remember(swatch, theme) { LyricsColours.of(swatch, theme) }
    val ease = tween<Color>(600)
    val top by animateColorAsState(target.top, ease, label = "lyrics top")
    val bottom by animateColorAsState(target.bottom, ease, label = "lyrics bottom")
    val edge by animateColorAsState(target.edge, ease, label = "lyrics edge")
    val accent by animateColorAsState(target.accent, ease, label = "lyrics accent")
    val lineColour by animateColorAsState(target.line, ease, label = "lyrics line")
    val nextColour by animateColorAsState(target.next, ease, label = "lyrics next")
    val glow by animateColorAsState(target.glow, ease, label = "lyrics glow")
    val shape = RoundedCornerShape(22.dp)
    val lineArea = (LyricsFit.MAX_SP * 1.18f * LyricsFit.LINES).let { with(LocalDensity.current) { it.sp.toDp() } }
    Box(
        modifier.width(width).shadow(14.dp, shape, clip = false).clip(shape)
            .background(Brush.verticalGradient(listOf(top, bottom)))
            // A soft glow of the accent from the top corner.
            .drawBehind { drawRect(Brush.radialGradient(listOf(glow, Color.Transparent), center = Offset(size.width, 0f), radius = size.width * 0.8f)) }
            .border(1.5.dp, edge, shape)
            .padding(start = 18.dp, end = 20.dp, top = 16.dp, bottom = 16.dp)
            .testTag(LYRICS_CARD_TAG),
    ) {
        Column {
            Row(Modifier.fillMaxWidth().height(lineArea), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(4.dp).fillMaxHeight(0.78f).clip(RoundedCornerShape(2.dp)).background(accent))
                Spacer(Modifier.width(14.dp))
                AnimatedContent(
                    targetState = card.lyric.gap to card.lyric.current,
                    transitionSpec = {
                        (fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 6 }) togetherWith
                            (fadeOut(tween(200)) + slideOutVertically(tween(200)) { -it / 6 })
                    },
                    contentAlignment = Alignment.CenterStart,
                    label = "lyrics line",
                ) { (gap, text) ->
                    if (gap) GapDots(card.lyric.dots, accent, nextColour)
                    else FitText(text, lineColour, FontWeight.Bold, LyricsFit.MAX_SP, LyricsFit.MIN_SP, LyricsFit.LINES,
                        HOME_LYRIC_TAG, Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(8.dp))
            Crossfade(card.lyric.next, animationSpec = tween(260), label = "lyrics next") { next ->
                Box(Modifier.fillMaxWidth().height(with(LocalDensity.current) { (LyricsFit.NEXT_MAX_SP * 1.18f).sp.toDp() }).padding(start = 18.dp)) {
                    if (next.isNotBlank()) FitText(next, nextColour, FontWeight.Medium, LyricsFit.NEXT_MAX_SP, LyricsFit.NEXT_MIN_SP, 1,
                        LYRICS_NEXT_TAG, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** LY-3: a gap (the intro, an instrumental): a note and [HomeLyric.GAP_DOTS] dots, [lit] of them lit. */
@Composable
private fun GapDots(lit: Int, accent: Color, dim: Color) {
    Row(Modifier.testTag(LYRICS_GAP_TAG), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("♪", style = TextStyle(color = accent, fontSize = 26.sp, fontWeight = FontWeight.Bold))
        repeat(HomeLyric.GAP_DOTS) { i ->
            val on by animateFloatAsState(if (i < lit) 1f else 0f, tween(400), label = "gap dot")
            Box(Modifier.size(9.dp).clip(CircleShape).background(androidx.compose.ui.graphics.lerp(dim.copy(alpha = 0.35f), accent, on)))
        }
    }
}

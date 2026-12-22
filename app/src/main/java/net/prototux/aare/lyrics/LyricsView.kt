package net.prototux.aare.lyrics

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.prototux.aare.R

/**
 * LY-1: the lyrics over the music screen, parked only (the caller's gate): the line sung now large
 * and bright, the next one dimmer, the ones before faded, scrolling smoothly; plain lyrics scroll
 * with the song and say they're not synced. [shownLine] is the line the knob shows (browsing or
 * following); [nudgeShownAt] shows the timing nudge for a moment.
 */
@Composable
fun LyricsView(
    state: LyricsState,
    clock: LyricsClock?,
    knob: LyricsKnob,
    accent: Color,
    text: Color,
    modifier: Modifier = Modifier,
    nudgeShownAt: Long = 0,
) {
    // Its own tag on an inner box: the caller's modifier may carry the slot's tag.
    Box(modifier.fillMaxSize()) { Box(Modifier.fillMaxSize().testTag(LYRICS_VIEW_TAG)) {
        val f = state as? LyricsState.Found
        if (f == null || clock == null) {
            Text(
                stringResource(
                    when (state) {
                        LyricsState.Off -> R.string.myplay_lyrics_off
                        LyricsState.Looking, LyricsState.Idle -> R.string.myplay_lyrics_looking
                        LyricsState.Instrumental -> R.string.myplay_lyrics_instrumental
                        LyricsState.Unreachable -> R.string.myplay_lyrics_unreachable
                        else -> R.string.myplay_lyrics_none
                    },
                ),
                color = text, fontSize = 34.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(48.dp),
            )
            return@Box
        }
        val lines = f.lyrics.lines
        var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(clock) { while (true) { now = SystemClock.elapsedRealtime(); delay(TICK_MS) } }
        val pos = clock.at(now)
        // LS-1: later by the route's delay (glided).
        val current = if (f.lyrics.synced) Lrc.current(f.lyrics, pos, f.offsetMs + LyricsSync.offsetMs(now)) else Lrc.proportional(f.lyrics, pos, clock.durationMs)
        val shown = knob.shown(current, SystemClock.uptimeMillis())
        val list = rememberLazyListState()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val half = maxHeight / 2
            LaunchedEffect(shown) { if (shown >= 0) list.animateScrollToItem(shown) }
            LazyColumn(
                state = list, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = half - 40.dp, bottom = half),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                itemsIndexed(lines) { i, line ->
                    val d = i - shown.coerceAtLeast(0)
                    val alpha by animateFloatAsState(
                        when { shown < 0 -> 0.55f; d == 0 -> 1f; d == 1 -> 0.6f; d > 1 -> 0.4f; else -> 0.28f }, label = "lyric",
                    )
                    Text(
                        line.text.ifBlank { "♪" },
                        color = if (d == 0 && shown >= 0) accent else text,
                        fontSize = if (d == 0) 46.sp else 34.sp,
                        fontWeight = if (d == 0) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 64.dp).alpha(alpha),
                    )
                }
            }
        }
        if (!f.lyrics.synced) Tag(stringResource(R.string.myplay_lyrics_not_synced), text, Modifier.align(Alignment.TopEnd))
        val showNudge = nudgeShownAt > 0 && SystemClock.uptimeMillis() - nudgeShownAt < NUDGE_SHOWN_MS
        if (showNudge) Tag("%+.2f s".format(f.offsetMs / 1000.0), accent, Modifier.align(Alignment.TopCenter))
    } }
}

@Composable
private fun Tag(label: String, color: Color, modifier: Modifier) {
    Text(
        label, color = color, fontSize = 24.sp,
        modifier = modifier.padding(24.dp).clip(MaterialTheme.shapes.medium).background(Color.Black.copy(alpha = 0.35f))
            .padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

private const val TICK_MS = 100L
private const val NUDGE_SHOWN_MS = 1_500L
const val LYRICS_VIEW_TAG = "lyrics_view"

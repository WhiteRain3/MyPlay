package net.prototux.aare.ui.phone.next

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.dj.DjHistory
import net.prototux.aare.dj.DjLearned
import net.prototux.aare.dj.Habit
import net.prototux.aare.dj.Learnt

/** Plain words for each habit Auto DJ can learn. */
internal fun djHabitRes(h: Habit): Int = when (h) {
    Habit.DROP_SWAP -> R.string.next_dj_habit_drop_swap_label
    Habit.BASS_SWAP -> R.string.next_dj_habit_bass_swap_label
    Habit.FILTER_BLEND -> R.string.next_dj_habit_filter_label
    Habit.LONG_BLEND -> R.string.next_dj_habit_long_blend_label
    Habit.ECHO_OUT -> R.string.next_dj_habit_echo_label
    Habit.QUICK_CUT -> R.string.next_dj_habit_cut_label
    Habit.FADE -> R.string.next_dj_habit_fade_label
    Habit.SHORT_MIXES -> R.string.next_dj_habit_short_label
    Habit.MIDDLE_MIXES -> R.string.next_dj_habit_middle_label
    Habit.LONG_MIXES -> R.string.next_dj_habit_long_label
    Habit.AT_PHRASE -> R.string.next_dj_habit_phrase_label
    Habit.AT_OUTRO -> R.string.next_dj_habit_outro_label
    Habit.AT_BAR -> R.string.next_dj_habit_bar_label
    Habit.SPEED_JUMPS -> R.string.next_dj_habit_speed_label
    Habit.FAR_KEYS -> R.string.next_dj_habit_keys_label
    Habit.MORE_ENERGY -> R.string.next_dj_habit_up_label
    Habit.LESS_ENERGY -> R.string.next_dj_habit_down_label
    Habit.TWO_VOICES -> R.string.next_dj_habit_voices_label
}

/**
 * Apps › DJ › What Auto DJ learned (drawing 5): what the owner's thumbs taught it, likes and dislikes
 * with how strongly, the songs to play more or less often, and starting again from nothing (asks first;
 * the list of mixes stays). Read off the main thread; [learned] and [unlearn] are only replaced in tests.
 */
@Composable
fun NextDjLearnedPage(
    learned: (Context) -> DjLearned = { DjHistory.of(it).learned() },
    unlearn: (Context) -> Unit = { DjHistory.of(it).unlearn() },
) {
    val ctx = LocalContext.current
    val io = LocalDjIo.current
    val scope = rememberCoroutineScope()
    var again by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf(false) }
    val l by produceState<DjLearned?>(null, again) { value = withContext(io) { runCatching { learned(ctx) }.getOrNull() } }

    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-apps/dj/learned"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
    ) {
        val s = l
        if (s == null) { item { NextNote(stringResource(R.string.next_dj_songs_loading_help)) }; return@LazyColumn }
        if (s.thumbs == 0) { item { NextEmpty(stringResource(R.string.next_dj_learned_empty_help)) }; return@LazyColumn }
        item {
            Text(pluralStringResource(R.plurals.next_dj_learned_from_help, s.thumbs, s.thumbs), style = NextType.Value, color = NextColors.Text2,
                modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
        }
        if (s.likes.isNotEmpty()) item {
            Habits(stringResource(R.string.next_dj_learned_likes_label), true, s.likes)
            Spacer(Modifier.height(12.dp))
        }
        if (s.dislikes.isNotEmpty()) item {
            Habits(stringResource(R.string.next_dj_learned_dislikes_label), false, s.dislikes)
            Spacer(Modifier.height(12.dp))
        }
        if (s.moreOften > 0 || s.lessOften > 0) item {
            NextCard {
                NextRow(stringResource(R.string.next_dj_learned_songs_label))
                NextDivider(16.dp)
                NextRow(pluralStringResource(R.plurals.next_dj_learned_more_label, s.moreOften, s.moreOften))
                NextDivider(16.dp)
                NextRow(pluralStringResource(R.plurals.next_dj_learned_less_label, s.lessOften, s.lessOften))
            }
        }
        // Badly made mixes are about the mixing, not the songs: their own line.
        if (s.badMixes > 0) item {
            Spacer(Modifier.height(12.dp))
            NextCard(Modifier.testTag("dj-bad-mixes")) {
                NextRow(pluralStringResource(R.plurals.next_dj_learned_bad_label, s.badMixes, s.badMixes),
                    note = RowNote.Help(stringResource(R.string.next_dj_learned_bad_help)))
            }
        }
        item {
            NextNote(stringResource(R.string.next_dj_learned_explore_help))
            Spacer(Modifier.height(16.dp))
            NextButton(stringResource(R.string.next_dj_unlearn_label), { asking = true }, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST)
        }
    }
    if (asking) NextConfirm(
        stringResource(R.string.next_dj_unlearn_label), stringResource(R.string.next_dj_unlearn_help), stringResource(R.string.next_dj_unlearn_button_label),
        onConfirm = { asking = false; scope.launch(io) { runCatching { unlearn(ctx) } }.invokeOnCompletion { again++ } },
        onDismiss = { asking = false }, danger = true,
    )
}

@Composable
private fun Habits(title: String, like: Boolean, items: List<Learnt>) {
    val tone = if (like) NextColors.Ok else NextColors.Warn
    NextCard(Modifier.testTag(if (like) "dj-likes" else "dj-dislikes")) {
        NextRow(title, lead = {
            Box(Modifier.width(NextSpace.IconDisc), contentAlignment = androidx.compose.ui.Alignment.Center) {
                androidx.compose.material3.Icon(if (like) Icons.Rounded.ThumbUp else Icons.Rounded.ThumbDown, null, tint = tone)
            }
        })
        items.forEach { t ->
            NextDivider(16.dp)
            val name = stringResource(djHabitRes(t.habit))
            val pct = Math.round(t.strength.coerceIn(0f, 1f) * 100)
            val words = stringResource(R.string.next_dj_learned_strength_help, pct)
            NextRow(name, modifier = Modifier.semantics { contentDescription = "$name, $words" }) {
                Strength(t.strength, tone)
            }
        }
    }
}

@Composable
private fun Strength(v: Float, tone: Color) {
    Box(Modifier.width(96.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(NextColors.Track)) {
        Box(Modifier.fillMaxWidth(v.coerceIn(0.04f, 1f)).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(tone))
    }
}

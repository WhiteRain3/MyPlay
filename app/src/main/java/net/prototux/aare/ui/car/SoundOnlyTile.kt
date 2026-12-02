package net.prototux.aare.ui.car

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.prototux.aare.R

/**
 * SO-1: while a phone app's video plays as sound only (driving), a small, see-through tile in a
 * corner says what plays, with play and pause. A press on the tile asks for the picture back
 * ([onShowPicture]: only while parked, the runtime decides). Never the picture itself.
 */
@Composable
internal fun SoundOnlyTile(
    title: String?,
    playing: Boolean,
    parked: Boolean,
    /** SO-2: false for an app with no media session of its own: no play or pause to offer. */
    controls: Boolean = true,
    onPlayPause: () -> Unit,
    onShowPicture: () -> Unit,
    modifier: Modifier = Modifier,
    /** SO-3: with no controls, a stop instead (the app goes), so its sound can always be ended while moving. */
    onStop: () -> Unit = {},
) {
    Row(
        modifier.widthIn(max = 300.dp).alpha(0.85f).clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .testTag(SOUND_ONLY_TILE_TAG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f, fill = false).carFocusHighlight(MaterialTheme.shapes.medium).clickable(onClick = onShowPicture).padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                title ?: stringResource(R.string.myplay_sound_only_tile), style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(if (parked) R.string.myplay_sound_only_show else R.string.myplay_sound_only_tile),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            )
        }
        if (!controls) IconButton(onClick = onStop, modifier = Modifier.padding(end = 4.dp).carFocusHighlight(androidx.compose.foundation.shape.CircleShape).testTag(SOUND_ONLY_STOP_TAG)) {
            Icon(Icons.Rounded.Stop, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(28.dp))
        }
        if (controls) IconButton(onClick = onPlayPause, modifier = Modifier.padding(end = 4.dp).carFocusHighlight(androidx.compose.foundation.shape.CircleShape).testTag(SOUND_ONLY_PLAY_TAG)) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(28.dp))
        }
    }
}

internal const val SOUND_ONLY_TILE_TAG = "sound_only_tile"
internal const val SOUND_ONLY_PLAY_TAG = "sound_only_play"
internal const val SOUND_ONLY_STOP_TAG = "sound_only_stop"

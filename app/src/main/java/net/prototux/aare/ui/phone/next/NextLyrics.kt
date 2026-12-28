package net.prototux.aare.ui.phone.next

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.lyrics.myplayLyrics
import net.prototux.aare.lyrics.myplayLyricsLocalOnly
import net.prototux.aare.lyrics.myplayLyricsHome

/** LY-1: the permission the lyrics in or beside the owner's music files need (READ_EXTERNAL_STORAGE before 13). */
internal val MUSIC_PERMISSION: String =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
private fun Page(route: String, content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-$route"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
        content = content,
    )
}

internal fun musicGranted(ctx: Context): Boolean =
    ContextCompat.checkSelfPermission(ctx, MUSIC_PERMISSION) == PackageManager.PERMISSION_GRANTED

/**
 * Car › Lyrics (LY-1): the song's words on the car, parked only. The switch, "Only local lyrics files",
 * and the music permission, asked in context: on Allow, or when the owner turns on local-only without it
 * (local-only would then find nothing). The LRCLIB credit at the foot.
 */
@Composable
fun NextLyricsPage() {
    val ctx = LocalContext.current
    val settings = remember { Settings(ctx) }
    val on by rememberSetting("myplay_lyrics") { myplayLyrics }
    val localOnly by rememberSetting("myplay_lyrics_local_only") { myplayLyricsLocalOnly }
    val home by rememberSetting("myplay_lyrics_home") { myplayLyricsHome } // LY-2
    val ticks = rememberResumeTicks()
    val musicOk = remember(ticks) { musicGranted(ctx) }
    val askMusic = rememberPermission(MUSIC_PERMISSION)
    // LS-1: the car's lyrics sync measures the delay with the phone's microphone (about 6 s, on Measure).
    val micOk = remember(ticks) { micGranted(ctx) }
    val askMic = rememberMicPermission()
    Page("car/lyrics") {
        item {
            NextGroup(listOf(
                {
                    NextSwitchRow(stringResource(R.string.next_lyrics_switch_label), on, { settings.myplayLyrics = it }, Icons.Outlined.Lyrics,
                        note = RowNote.Help(stringResource(R.string.next_lyrics_switch_help)), info = stringResource(R.string.next_lyrics_switch_info))
                },
                {
                    // LY-2: the line sung and the next by the song on the car's home, parked only.
                    NextSwitchRow(stringResource(R.string.next_lyrics_home_label), home, { settings.myplayLyricsHome = it }, Icons.Outlined.Home,
                        note = RowNote.Help(stringResource(R.string.next_lyrics_home_help)), info = stringResource(R.string.next_lyrics_home_info), enabled = on)
                },
                {
                    NextSwitchRow(stringResource(R.string.next_lyrics_local_label), localOnly, { v ->
                        settings.myplayLyricsLocalOnly = v
                        if (v && !musicOk) askMusic()
                    }, Icons.Outlined.CloudOff, note = RowNote.Help(stringResource(R.string.next_lyrics_local_help)), enabled = on)
                },
            ))
        }
        if (on && !musicOk) item {
            Spacer(Modifier.height(12.dp))
            NextCard(warn = localOnly) {
                NextRow(stringResource(R.string.next_lyrics_music_label), icon = Icons.Outlined.LibraryMusic,
                    disc = if (localOnly) DiscTone.WARN else DiscTone.PLAIN,
                    note = RowNote.Help(stringResource(R.string.next_lyrics_music_help))) {
                    NextButton(stringResource(R.string.next_upd_allow_button_label), askMusic, small = true)
                }
            }
        }
        if (on && !micOk) item {
            Spacer(Modifier.height(12.dp))
            NextCard(Modifier.testTag("lyrics-mic")) {
                NextRow(stringResource(R.string.next_lyrics_mic_label), icon = Icons.Outlined.Mic,
                    note = RowNote.Help(stringResource(R.string.next_lyrics_mic_help))) {
                    NextButton(stringResource(R.string.next_upd_allow_button_label), askMic, small = true)
                }
            }
        }
        // DJ-5: near a change, Auto DJ's strip takes the lyrics' place on the car's home.
        item { NextNote(stringResource(R.string.next_lyrics_dj_note_help)) }
        item {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.myplay_lyrics_credit), style = NextType.Help, color = NextColors.Text3,
                // At the notes' left edge (NextNote's 4 dp), so the two lines under the card line up.
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).testTag("lyrics-credit"))
        }
    }
}

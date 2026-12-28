package net.prototux.aare.dj

import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Auto DJ as the media session sees it: a player with the last song, the one playing and the next. "Next" is a
 * mix into the next song, and once more a change to it at once; the place and the real speed are the song's own, so lyrics can follow.
 */
class DjPlayer(private val dj: DjPlayback, looper: Looper = Looper.getMainLooper()) : SimpleBasePlayer(looper) {
    private val listen: (DjState) -> Unit = { invalidateState() }

    init { dj.changed += listen }

    private fun item(t: Turn, state: DjState): MediaItemData {
        val now = t == state.now
        val meta = MediaMetadata.Builder().setTitle(t.song.title).setArtist(t.song.artist).setIsPlayable(true).setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        if (now) state.art?.let { meta.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
        val seconds = if (now && state.duration > 0) state.duration else t.song.seconds
        return MediaItemData.Builder(t.number)
            .setMediaItem(MediaItem.Builder().setMediaId(PREFIX + "song:" + t.song.id).setUri(t.song.uri).setMediaMetadata(meta.build()).build())
            .setMediaMetadata(meta.build())
            .setDurationUs(if (seconds > 0) (seconds * 1e6).toLong() else C.TIME_UNSET)
            .setIsSeekable(true).build()
    }

    override fun getState(): State {
        val s = dj.state
        val b = State.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build())
            .setMaxSeekToPreviousPositionMs((DjPlayback.BACK_SECONDS * 1000).toLong())
        val now = s.now
        val can = Player.Commands.Builder().addAll(ALWAYS)
        if (now == null) {
            return b.setAvailableCommands(can.build()).setPlayWhenReady(s.on && s.playing, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(STATE_IDLE).build()
        }
        val free = !s.mixing && s.decks == null
        if (free) can.addAll(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS)
        // Also while a mix runs, or before the next song is chosen: it is wanted then, too.
        if (s.decks == null) can.addAll(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        if (free && s.last != null) can.add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        val turns = listOfNotNull(s.last, now, s.next)
        val ms = (dj.heard(s) * 1000).toLong()
        return b.setAvailableCommands(can.build())
            .setPlaylist(turns.map { item(it, s) }).setCurrentMediaItemIndex(turns.indexOf(now))
            .setPlayWhenReady(s.playing, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).setPlaybackState(STATE_READY)
            .setPlaybackParameters(PlaybackParameters(s.speed.toFloat()))
            .setContentPositionMs(if (s.playing) PositionSupplier.getExtrapolating(ms, s.speed.toFloat()) else PositionSupplier.getConstant(ms))
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (!playWhenReady) dj.pause()
        // Play, after the DJ was stopped (or paused for long): from the beginning.
        else if (dj.state.on) dj.resume() else if (dj.state.problem == null) dj.start(default())
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()
    override fun handleStop(): ListenableFuture<*> { dj.stop(); return Futures.immediateVoidFuture() }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val s = dj.state
        val now = if (s.last == null) 0 else 1
        when {
            // Without a next song in the list yet, there is no index either.
            seekCommand == COMMAND_SEEK_TO_NEXT || seekCommand == COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> dj.mixNow()
            mediaItemIndex == C.INDEX_UNSET -> Unit
            mediaItemIndex > now -> dj.mixNow()
            mediaItemIndex < now -> dj.previous()
            else -> dj.seek(if (positionMs == C.TIME_UNSET) 0.0 else positionMs / 1000.0)
        }
        return Futures.immediateVoidFuture()
    }

    /** `dj:play` starts what is set on the phone, `dj:play:<source>` something else; `dj:take:<n>` goes on with another player's song ([Dj.goOnWith]). */
    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        mediaItems.firstOrNull()?.let { item ->
            val source = source(item.mediaId) ?: return@let
            val over = Dj.takeOver(item.mediaId)
            dj.start(source.ifEmpty { default() }, over?.song, over?.let { o -> { o.at(SystemClock.elapsedRealtime()) } })
        }
        return Futures.immediateVoidFuture()
    }

    /** What to play when the id does not say. */
    var default: () -> String = { DjSource.ALL }

    override fun handleRelease(): ListenableFuture<*> { dj.changed -= listen; dj.stop(); return Futures.immediateVoidFuture() }

    companion object {
        /** Media ids that are the DJ's, not the audiobooks'. */
        const val PREFIX = "dj:"
        const val PLAY = "dj:play"
        const val TAKE = "dj:take"

        fun isDj(mediaId: String) = mediaId.startsWith(PREFIX)

        /** The source in a [PLAY] or [TAKE] id, "" when it names none, null when it is no such id. */
        internal fun source(id: String): String? = when {
            id == PLAY || id.startsWith("$TAKE:") -> ""
            id.startsWith("$PLAY:") -> id.removePrefix("$PLAY:")
            else -> null
        }

        private val ALWAYS = Player.Commands.Builder().addAll(
            COMMAND_PLAY_PAUSE, COMMAND_PREPARE, COMMAND_STOP, COMMAND_SET_MEDIA_ITEM, COMMAND_CHANGE_MEDIA_ITEMS, COMMAND_GET_CURRENT_MEDIA_ITEM,
            COMMAND_GET_TIMELINE, COMMAND_GET_METADATA, COMMAND_GET_AUDIO_ATTRIBUTES, COMMAND_RELEASE,
        ).build()
    }
}

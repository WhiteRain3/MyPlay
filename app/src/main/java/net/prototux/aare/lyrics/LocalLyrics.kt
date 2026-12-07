package net.prototux.aare.lyrics

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File

/**
 * LY-1: lyrics on the phone for a song a local player (Poweramp) plays: a .lrc file of the same
 * name beside the song, else lyrics inside the song file ([EmbeddedLyrics]). The song is found by
 * the file the player names, else in the phone's music library by its title, artist and length.
 * Needs the music permission; without it, nothing (the lookup goes on to LRCLIB). Blocking.
 */
internal class LocalLyrics(private val context: Context) {
    fun find(song: LyricsLookup.Song): LyricsCache.Entry? {
        if (!permitted()) return null
        val (uri, path) = locate(song) ?: return null
        path?.let { sidecar(it) }?.let { return it }
        return embedded(uri)
    }

    private fun permitted(): Boolean {
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        return context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    }

    /** The song's content uri and, when known, its path. */
    private fun locate(song: LyricsLookup.Song): Pair<Uri, String?>? {
        val given = song.uri
        if (given != null && given.startsWith("content://media/")) {
            val u = Uri.parse(given)
            return u to query(u, null, null)?.second
        }
        if (given != null && (given.startsWith("/") || given.startsWith("file://"))) {
            val path = Uri.parse(given).path ?: given
            return Uri.fromFile(File(path)) to path
        }
        // By title and artist, the length within 3 s.
        val sel = "${MediaStore.Audio.Media.TITLE} = ? AND ${MediaStore.Audio.Media.ARTIST} = ?"
        return query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, sel, arrayOf(song.title, song.artist), song.durationMs)
            ?.let { (id, path) -> ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id) to path }
    }

    @Suppress("DEPRECATION") // DATA: the path, for the .lrc beside it
    private fun query(uri: Uri, sel: String?, args: Array<String>?, durationMs: Long = 0): Pair<Long, String?>? = runCatching {
        context.contentResolver.query(
            uri, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.DURATION), sel, args, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val d = c.getLong(2)
                if (durationMs > 0 && d > 0 && kotlin.math.abs(d - durationMs) > 3_000) continue
                return@runCatching c.getLong(0) to c.getString(1)
            }
            null
        }
    }.getOrNull()

    /** "Song.mp3" → "Song.lrc" (or ".LRC"), when readable. */
    private fun sidecar(path: String): LyricsCache.Entry? {
        val base = path.substringBeforeLast('.', path)
        for (ext in listOf(".lrc", ".LRC")) {
            val f = File(base + ext)
            val text = runCatching { if (f.canRead() && f.length() in 1..MAX_LRC) f.readText() else null }.getOrNull() ?: continue
            val l = Lrc.parse(text)
            if (l.isEmpty) continue
            return if (l.synced) LyricsCache.Entry(synced = text) else LyricsCache.Entry(plain = text)
        }
        return null
    }

    private fun embedded(uri: Uri): LyricsCache.Entry? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val first = ByteArray(10)
            val n = input.readNBytesCompat(first)
            val total = EmbeddedLyrics.tagSize(first.copyOf(n))
            val head = first.copyOf(n) + ByteArray(total - n).let { rest -> rest.copyOf(input.readNBytesCompat(rest)) }
            EmbeddedLyrics.read(head)?.let { LyricsCache.Entry(synced = it.synced, plain = it.plain.takeIf { _ -> it.synced == null }) }
        }
    }.getOrNull()

    private fun java.io.InputStream.readNBytesCompat(buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val r = read(buf, off, buf.size - off)
            if (r < 0) break
            off += r
        }
        return off
    }

    private companion object {
        const val MAX_LRC = 512L * 1024
    }
}

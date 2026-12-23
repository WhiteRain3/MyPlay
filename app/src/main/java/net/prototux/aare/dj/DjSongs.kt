package net.prototux.aare.dj

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/** A music file on the phone. [stamp] changes when the file does. */
data class DjSong(val uri: Uri, val title: String, val artist: String?, val seconds: Double, val stamp: String) {
    /** When the file last changed, as clock time in ms: about when it came to the phone. Media files say seconds, picked ones ms. */
    val changed: Long get() = (stamp.substringBefore('/').toLongOrNull() ?: 0).let { if (it < 100_000_000_000) it * 1000 else it }

    /** It came to the phone within the last month. */
    fun isNew(now: Long = System.currentTimeMillis()): Boolean = now - changed in 0..30L * 24 * 60 * 60_000

    /** Names the song in the queue and its analysis on disk, without saying what it is. */
    val id: String by lazy {
        MessageDigest.getInstance("SHA-256").digest("$uri|$stamp".toByteArray()).take(16).joinToString("") { "%02x".format(it) }
    }
}

/** Something to play from: all music, a folder of the phone's music, a folder picked by the owner, or a set made on the phone. */
data class DjSource(val id: String, val name: String?, val songs: Int) {
    companion object {
        const val ALL = "all"
        const val FOLDER = "folder:"
        const val PICKED = "picked:"
        /** A set saved on the phone: played in its own order. */
        const val SET = "set:"

        /** Whether [source] needs no permission: all of it lies in a picked folder. */
        internal fun free(source: String, store: AnalysisStore): Boolean =
            source.startsWith(PICKED) || source.startsWith(SET) && store.sets.get(source.removePrefix(SET))?.source?.startsWith(PICKED) == true
    }
}

/** Finds the music files. Everything here reads the phone's storage: not on the main thread. */
interface DjSongs {
    fun allowed(): Boolean
    fun sources(picked: List<Uri>): List<DjSource>
    fun songs(source: String): List<DjSong>
    /** Small, as JPEG; null when the song has none. */
    fun art(song: DjSong): ByteArray?
}

class PhoneSongs(private val context: Context) : DjSongs {
    /** The permission the lyrics ask for too. A picked folder needs none. */
    override fun allowed(): Boolean {
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        return context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    }

    private class Row(val song: DjSong, val folder: String)

    @Suppress("DEPRECATION") // DATA: the folder, also before Android 10
    private fun rows(): List<Row> {
        if (!allowed()) return emptyList()
        val m = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.SIZE,
        )
        return runCatching {
            context.contentResolver.query(
                m, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?",
                arrayOf((MIN_SECONDS * 1000).toString()), "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE",
            )?.use { c ->
                buildList {
                    while (c.moveToNext() && size < MAX_SONGS) {
                        val artist = c.getString(2)?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }
                        add(Row(
                            DjSong(ContentUris.withAppendedId(m, c.getLong(0)), c.getString(1).orEmpty(), artist, c.getLong(3) / 1000.0, "${c.getLong(5)}/${c.getLong(6)}"),
                            c.getString(4).orEmpty().substringBeforeLast('/', ""),
                        ))
                    }
                }
            }
        }.getOrNull().orEmpty()
    }

    override fun sources(picked: List<Uri>): List<DjSource> {
        val rows = rows()
        val folders = rows.groupBy { it.folder }.filter { it.key.isNotEmpty() && it.value.size >= 2 }
            .map { (path, l) -> DjSource(DjSource.FOLDER + path, path.substringAfterLast('/'), l.size) }.sortedBy { it.name!!.lowercase() }
        return listOf(DjSource(DjSource.ALL, null, rows.size)) + folders + picked.map { t ->
            val name = runCatching { DocumentsContract.getTreeDocumentId(t).substringAfterLast(':').substringAfterLast('/') }.getOrNull()
            DjSource(DjSource.PICKED + t, name?.ifEmpty { null }, tree(t).size)
        }
    }

    override fun songs(source: String): List<DjSong> = when {
        source.startsWith(DjSource.SET) -> Dj.store(context).sets.get(source.removePrefix(DjSource.SET))?.let { set ->
            val by = (if (set.source.startsWith(DjSource.SET)) emptyList() else songs(set.source)).associateBy { it.id }
            set.songs.mapNotNull(by::get)
        }.orEmpty()
        source.startsWith(DjSource.PICKED) -> tree(Uri.parse(source.removePrefix(DjSource.PICKED)))
        source.startsWith(DjSource.FOLDER) -> source.removePrefix(DjSource.FOLDER).let { f -> rows().filter { it.folder == f }.map { it.song } }
        else -> rows().map { it.song }
    }

    /** The music in a picked folder and the folders in it. */
    private fun tree(tree: Uri): List<DjSong> {
        val out = ArrayList<DjSong>()
        val todo = ArrayDeque<Pair<String, Int>>()
        runCatching { todo += DocumentsContract.getTreeDocumentId(tree) to 0 }
        while (todo.isNotEmpty() && out.size < MAX_SONGS) {
            val (folder, depth) = todo.removeFirst()
            runCatching {
                context.contentResolver.query(
                    DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder),
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE,
                    ), null, null, null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val mime = c.getString(2).orEmpty()
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { if (depth < MAX_DEPTH) todo += c.getString(0) to depth + 1; continue }
                        if (!mime.startsWith("audio/") && mime != "application/ogg") continue
                        val (artist, title) = named(c.getString(1).orEmpty())
                        out += DjSong(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), title, artist, 0.0, "${c.getLong(3)}/${c.getLong(4)}")
                    }
                }
            }
        }
        return out.take(MAX_SONGS).sortedBy { it.title.lowercase() }
    }

    override fun art(song: DjSong): ByteArray? = runCatching {
        val r = MediaMetadataRetriever()
        val raw = try { r.setDataSource(context, song.uri); r.embeddedPicture } finally { r.release() } ?: return null
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, size)
        var by = 1
        while (minOf(size.outWidth, size.outHeight) / (by * 2) >= ART_PX) by *= 2
        val small = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = by }) ?: return null
        ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }.getOrNull()

    companion object {
        const val MIN_SECONDS = 45
        private const val MAX_SONGS = 5000
        private const val MAX_DEPTH = 6
        private const val ART_PX = 320

        /** "03 - Artist - Title.mp3" as artist and title; just a title when there is no dash. */
        internal fun named(file: String): Pair<String?, String> {
            val bare = file.substringBeforeLast('.', file).trim()
            val parts = bare.replace(Regex("""^\d{1,3}[ ._-]+"""), "").split(" - ", limit = 2).map { it.trim() }.filter { it.isNotEmpty() }
            return if (parts.size == 2) parts[0] to parts[1] else null to (parts.firstOrNull() ?: bare)
        }
    }
}

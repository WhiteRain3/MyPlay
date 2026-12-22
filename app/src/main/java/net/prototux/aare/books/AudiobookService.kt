package net.prototux.aare.books

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import net.prototux.aare.DiagLog
import net.prototux.aare.R
import net.prototux.aare.dj.Dj
import net.prototux.aare.dj.DjPlayer
import net.prototux.aare.dj.djSource
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * AB-1: MyPlay's audiobooks, free public-domain readings from LibriVox, as a media library like
 * any media app: the car's media screen browses it with the knob (languages, genres, the newest,
 * search with the letter ring) and plays it as a normal media session, so it carries on while
 * driving. The steering wheel's next and previous go chapter by chapter; a book goes on where it
 * stopped. MyPlay's own implementation.
 *
 * DJ: the session is shared with Auto DJ (the car keeps one media service per app). A media id
 * starting "dj:" puts the DJ's player in the session, any other the books' again ([useFor]).
 */
class AudiobookService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val io = MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(2) { r -> Thread(r, "myplay-books").apply { isDaemon = true } })
    private val books = ConcurrentHashMap<String, LibriVox.Book>()
    private val searches = ConcurrentHashMap<String, List<LibriVox.Book>>()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: BookStore
    private lateinit var bookPlayer: ExoPlayer
    private var djPlayer: DjPlayer? = null

    override fun onCreate() {
        super.onCreate()
        store = BookStore(this)
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { save(player) }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { save(player) }
        })
        bookPlayer = player
        session = MediaLibrarySession.Builder(this, player, Callback()).build()
        main.postDelayed(saver, SAVE_EVERY_MS)
    }

    private val saver = object : Runnable {
        override fun run() {
            session?.player?.let { if (it.isPlaying) save(it) }
            main.postDelayed(this, SAVE_EVERY_MS)
        }
    }

    /**
     * DJ: puts the player that [mediaId] belongs to in the session. The one leaving is paused first, and a
     * book's place kept, so the two never sound together. Main thread.
     */
    internal fun useFor(mediaId: String) {
        val s = session ?: return
        val to: Player = if (DjPlayer.isDj(mediaId)) {
            djPlayer ?: DjPlayer(Dj.open(this)).also { p -> djPlayer = p; p.default = { net.prototux.aare.Settings(this).djSource } }
        } else bookPlayer
        val from = s.player
        if (from === to) return
        save(from)
        from.pause()
        s.player = to
        DiagLog.add(if (to === bookPlayer) "media: the audiobooks' player" else "media: the DJ's player")
    }

    @androidx.annotation.VisibleForTesting internal fun sessionForTest(): MediaLibrarySession? = session

    /** Where the book is now, kept for "Continue listening". */
    private fun save(player: Player) {
        val item = player.currentMediaItem ?: return
        val node = BookTree.parse(item.mediaId) as? BookTree.Node.Chapter ?: return
        val md = item.mediaMetadata
        store.put(BookTree.Progress(node.bookId, node.index, player.currentPosition.coerceAtLeast(0),
            md.albumTitle?.toString().orEmpty(), md.artist?.toString().orEmpty(), System.currentTimeMillis()))
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onDestroy() {
        main.removeCallbacks(saver)
        session?.let { s -> save(s.player); s.release() }
        bookPlayer.release()
        djPlayer?.release()
        djPlayer = null
        Dj.close()
        session = null
        io.shutdownNow()
        searchPool.shutdownNow()
        super.onDestroy()
    }

    // ---- the catalogue ----

    /** Set when the last catalogue request failed (no network, an HTTP error): the lists say so. */
    @Volatile private var unreachable = false

    /** One catalogue request: its books, or null when LibriVox couldn't be reached (a 404 is "none", not that). */
    private fun ask(q: LibriVox.Query): List<LibriVox.Book>? {
        val url = LibriVox.url(q)
        val list = try {
            LibriVox.parse(get(url) ?: "") // the API answers "nothing found" with a 404
        } catch (e: Exception) {
            // The owner's rule: the status and the path, never what was searched.
            DiagLog.add("audiobooks: LibriVox request failed (${e.message ?: e.javaClass.simpleName}, ${runCatching { URL(url).path }.getOrDefault("?")})")
            return null
        }
        list.forEach { books[it.id] = it }
        return list
    }

    private fun fetch(q: LibriVox.Query): List<LibriVox.Book> {
        val list = ask(q)
        unreachable = list == null
        return list.orEmpty()
    }

    private val searchPool = Executors.newFixedThreadPool(4) { r -> Thread(r, "myplay-books-search").apply { isDaemon = true } }

    /** All of [LibriVox.searchQueries] at once, merged, each book once; unreachable only when none answered. */
    private fun search(typed: String): List<LibriVox.Book> {
        val answers = LibriVox.searchQueries(typed).map { q -> searchPool.submit<List<LibriVox.Book>?> { ask(q) } }
            .map { f -> runCatching { f.get(30, java.util.concurrent.TimeUnit.SECONDS) }.getOrElse { f.cancel(true); null } }
        unreachable = answers.isNotEmpty() && answers.all { it == null }
        return answers.filterNotNull().flatten().distinctBy { it.id }.filter { it.sections.isNotEmpty() }
    }

    /** A row that only says something (no network, nothing found). */
    private fun note(text: String) = MediaItem.Builder().setMediaId("note").setMediaMetadata(
        MediaMetadata.Builder().setTitle(text).setIsBrowsable(false).setIsPlayable(false).build(),
    ).build()

    /** Books as rows, or why there are none. */
    private fun bookRows(list: List<LibriVox.Book>): List<MediaItem> = when {
        list.isNotEmpty() -> list.map(::bookItem)
        unreachable -> listOf(note(getString(R.string.myplay_books_unreachable)))
        else -> listOf(note(getString(R.string.myplay_books_none_found)))
    }

    private fun book(id: String): LibriVox.Book? = books[id] ?: fetch(LibriVox.Query(id = id)).firstOrNull { it.id == id }

    private fun booksFor(node: BookTree.Node): List<LibriVox.Book> = when (node) {
        BookTree.Node.Newest -> fetch(LibriVox.Query(since = System.currentTimeMillis() / 1000 - NEWEST_DAYS * 86_400))
        is BookTree.Node.Genre -> {
            // The catalogue can't filter by language: two pages of the genre, then this language's.
            val pages = if (node.language == null) 1 else 2
            BookTree.inLanguage((0 until pages).flatMap { fetch(LibriVox.Query(genre = node.genre, offset = it * LibriVox.PAGE)) }, node.language)
        }
        else -> emptyList()
    }

    // ---- the tree as media items ----

    private fun folder(node: BookTree.Node, title: String, subtitle: String? = null, type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_AUDIO_BOOKS) =
        MediaItem.Builder().setMediaId(BookTree.id(node)).setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle).setIsBrowsable(true).setIsPlayable(false).setMediaType(type).build(),
        ).build()

    private fun bookItem(b: LibriVox.Book) = folder(
        BookTree.Node.Book(b.id), b.title, listOfNotNull(b.author.ifEmpty { null }, hours(b.totalSecs)).joinToString(" · "),
        MediaMetadata.MEDIA_TYPE_AUDIO_BOOK,
    )

    private fun chapterItem(b: LibriVox.Book, i: Int): MediaItem {
        val s = b.sections[i]
        return MediaItem.Builder().setMediaId(BookTree.id(BookTree.Node.Chapter(b.id, i))).setUri(Uri.parse(s.url))
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(s.title.ifEmpty { getString(R.string.myplay_books_chapter, i + 1) })
                    .setArtist(b.author).setAlbumTitle(b.title).setTrackNumber(i + 1).setTotalTrackCount(b.sections.size)
                    .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER).build(),
            ).build()
    }

    private fun resumeItem(p: BookTree.Progress) = MediaItem.Builder().setMediaId(BookTree.id(BookTree.Node.Resume(p.bookId)))
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(p.title).setSubtitle(getString(R.string.myplay_books_resume_at, p.index + 1))
                .setArtist(p.author).setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK).build(),
        ).build()

    private fun children(parentId: String): List<MediaItem> = when (val n = BookTree.parse(parentId)) {
        BookTree.Node.Root -> listOf(
            folder(BookTree.Node.Continue, getString(R.string.myplay_books_continue)),
            folder(BookTree.Node.Languages, getString(R.string.myplay_books_languages)),
            folder(BookTree.Node.Genres, getString(R.string.myplay_books_genres)),
            folder(BookTree.Node.Newest, getString(R.string.myplay_books_newest)),
            // The sources, credited where the books are chosen.
            MediaItem.Builder().setMediaId("credit").setMediaMetadata(
                MediaMetadata.Builder().setTitle(getString(R.string.myplay_books_credit)).setIsBrowsable(false).setIsPlayable(false).build(),
            ).build(),
        )
        BookTree.Node.Continue -> BookTree.continueList(store.all()).map(::resumeItem)
        BookTree.Node.Languages -> LibriVox.LANGUAGES.map { folder(BookTree.Node.Language(it), it) }
        BookTree.Node.Genres -> LibriVox.GENRES.map { folder(BookTree.Node.Genre(it, null), it) }
        is BookTree.Node.Language -> LibriVox.GENRES.map { folder(BookTree.Node.Genre(it, n.language), it) }
        BookTree.Node.Newest, is BookTree.Node.Genre -> bookRows(booksFor(n).filter { it.sections.isNotEmpty() })
        is BookTree.Node.Book -> book(n.id)?.let { b ->
            if (b.sections.isEmpty()) listOf(note(getString(R.string.myplay_books_no_chapters)))
            else b.sections.indices.map { chapterItem(b, it) }
        } ?: listOf(note(getString(if (unreachable) R.string.myplay_books_unreachable else R.string.myplay_books_none_found)))
        else -> emptyList()
    }

    private fun <T> page(all: List<T>, page: Int, size: Int): ImmutableList<T> {
        if (size <= 0) return ImmutableList.copyOf(all)
        val from = (page * size).coerceAtMost(all.size)
        return ImmutableList.copyOf(all.subList(from, (from + size).coerceAtMost(all.size)))
    }

    /** A book's chapters as the player's list, starting at the asked chapter and place. */
    private fun playlist(item: MediaItem): MediaSession.MediaItemsWithStartPosition? {
        val node = BookTree.parse(item.mediaId) ?: return null
        val id = when (node) { is BookTree.Node.Chapter -> node.bookId; is BookTree.Node.Resume -> node.bookId; else -> return null }
        val b = book(id)?.takeIf { it.sections.isNotEmpty() } ?: return null
        val (index, pos) = BookTree.start(node, store.get(id))
        val at = index.coerceIn(0, b.sections.size - 1)
        return MediaSession.MediaItemsWithStartPosition(b.sections.indices.map { chapterItem(b, it) }, at, pos)
    }

    private inner class Callback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(folder(BookTree.Node.Root, getString(R.string.myplay_books_name)), params))

        override fun onGetChildren(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            io.submit<LibraryResult<ImmutableList<MediaItem>>> { LibraryResult.ofItemList(page(children(parentId), page, pageSize), params) }

        override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String): ListenableFuture<LibraryResult<MediaItem>> =
            io.submit<LibraryResult<MediaItem>> {
                val item = when (val n = BookTree.parse(mediaId)) {
                    is BookTree.Node.Book -> book(n.id)?.let(::bookItem)
                    is BookTree.Node.Chapter -> book(n.bookId)?.takeIf { n.index < it.sections.size }?.let { chapterItem(it, n.index) }
                    else -> null
                }
                if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            }

        override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?): ListenableFuture<LibraryResult<Void>> =
            io.submit<LibraryResult<Void>> {
                // A title or an author: both asked, titles first, each book once.
                val found = search(query)
                searches[query] = found
                session.notifySearchResultChanged(browser, query, found.size.coerceAtLeast(1), params)
                LibraryResult.ofVoid()
            }

        override fun onGetSearchResult(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            Futures.immediateFuture(LibraryResult.ofItemList(page(bookRows(searches[query].orEmpty()), page, pageSize), params))

        override fun onSetMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            // The DJ is only for MyPlay's own screens: another app's "dj:" is just an id that no book has.
            val dj = mediaItems.firstOrNull()?.takeIf { DjPlayer.isDj(it.mediaId) && controller.packageName == packageName }
            useFor(dj?.mediaId.orEmpty())
            if (dj != null) return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(listOf(dj), 0, 0))
            return io.submit<MediaSession.MediaItemsWithStartPosition> {
                mediaItems.singleOrNull()?.let(::playlist)
                    ?: MediaSession.MediaItemsWithStartPosition(mediaItems.mapNotNull(::resolved), startIndex, startPositionMs)
            }
        }

        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
            io.submit<MutableList<MediaItem>> { mediaItems.mapNotNull(::resolved).toMutableList() }
    }

    /** A chapter as the player needs it (a controller sends ids without the file). */
    private fun resolved(item: MediaItem): MediaItem? {
        val n = BookTree.parse(item.mediaId) as? BookTree.Node.Chapter ?: return null
        val b = book(n.bookId) ?: return null
        return if (n.index < b.sections.size) chapterItem(b, n.index) else null
    }

    private fun hours(secs: Long): String? = if (secs <= 0) null else getString(R.string.myplay_books_length, secs / 3600, (secs % 3600) / 60)

    companion object {
        private const val SAVE_EVERY_MS = 15_000L
        private const val NEWEST_DAYS = 60L
        private const val TIMEOUT_MS = 15_000

        /** The most a catalogue answer may be (the Reviewer: a bad response is bounded). */
        const val MAX_JSON_BYTES = 5L * 1024 * 1024
        /** The most a book's text may be (the longest Gutenberg books are a few MB). */
        const val MAX_TEXT_BYTES = 12L * 1024 * 1024

        /** All of [input], or an IOException once it passes [maxBytes]. */
        internal fun readCapped(input: java.io.InputStream, maxBytes: Long): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw java.io.IOException("answer too large (over $maxBytes bytes)")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }

        /** A plain HTTPS GET with the User-Agent "MyPlay" and nothing about the phone, at most [maxBytes]; null for 404. */
        internal fun get(url: String, maxBytes: Long = MAX_JSON_BYTES): String? {
            val c = URL(url).openConnection() as HttpURLConnection
            return try {
                c.connectTimeout = TIMEOUT_MS
                c.readTimeout = TIMEOUT_MS
                c.setRequestProperty("User-Agent", "MyPlay")
                val code = c.responseCode
                if (code == 404) return null // LibriVox's "could not be found"
                if (code !in 200..299) throw java.io.IOException("HTTP $code")
                if (c.contentLengthLong > maxBytes) throw java.io.IOException("answer too large (${c.contentLengthLong} bytes)")
                c.inputStream.use { readCapped(it, maxBytes) }.toString(Charsets.UTF_8)
            } finally {
                c.disconnect()
            }
        }
    }
}

/** AB-1: where each book was left, on the phone only (not a setting, not in backups). */
internal class BookStore(context: Context) {
    private val prefs = context.getSharedPreferences("myplay_books", Context.MODE_PRIVATE)

    fun all(): List<BookTree.Progress> = prefs.getStringSet(KEY, emptySet()).orEmpty().mapNotNull(BookTree::decode)

    fun get(bookId: String): BookTree.Progress? = all().firstOrNull { it.bookId == bookId }

    fun put(p: BookTree.Progress) {
        val rest = all().filter { it.bookId != p.bookId }
        val keep = BookTree.continueList(rest + p, MAX)
        prefs.edit().putStringSet(KEY, keep.map(BookTree::encode).toSet()).apply()
    }

    private companion object {
        const val KEY = "progress"
        const val MAX = 30
    }
}

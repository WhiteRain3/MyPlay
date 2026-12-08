package net.prototux.aare.books

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.media.PlaybackInfo
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * AB-1: whether the book's text may show on the car now: only while parked (the car's own word,
 * as for video). False unless the car screen provides it, so nowhere else ever shows it.
 */
val LocalBookTextAllowed = staticCompositionLocalOf { false }

/** AB-1: the Gutenberg text of the chapter playing, where it can be matched. */
internal object BookText {
    sealed interface Result {
        data class Text(val chapter: Gutenberg.Chapter) : Result
        /** No text for this chapter: [why] says so on the car. */
        data class None(val why: Int) : Result
    }

    private val books = ConcurrentHashMap<String, LibriVox.Book>()
    private const val NOT_FOUND = "\u0000not found"
    private val chapters = ConcurrentHashMap<Int, List<Gutenberg.Chapter>>()

    /** The chapter of [mediaId] ("ch:<book>:<index>"); blocking, network: off the main thread. */
    fun load(context: Context, mediaId: String?): Result {
        val node = mediaId?.let(BookTree::parse) as? BookTree.Node.Chapter ?: return Result.None(R.string.myplay_books_text_none)
        val answer = runCatching { if (books.containsKey(node.bookId)) "" else AudiobookService.get(LibriVox.url(LibriVox.Query(id = node.bookId))) ?: NOT_FOUND }
        // The Reviewer's low: a book LibriVox doesn't know has no text (not "offline").
        if (answer.getOrNull() == NOT_FOUND) return Result.None(R.string.myplay_books_text_none)
        val book = books[node.bookId] ?: answer.getOrNull()?.let { a -> LibriVox.parse(a).firstOrNull { it.id == node.bookId } }
            ?.also { books[it.id] = it } ?: return Result.None(if (answer.isFailure) R.string.myplay_books_text_offline else R.string.myplay_books_text_none)
        val n = Gutenberg.ebookNumber(book.textSource) ?: return Result.None(R.string.myplay_books_text_none)
        val list = chapters[n] ?: runCatching { Gutenberg.chapters(Gutenberg.body(text(context, n))) }.getOrNull()
            ?.also { chapters[n] = it } ?: return Result.None(R.string.myplay_books_text_offline)
        val ch = Gutenberg.forSection(list, node.index, book.sections.size) ?: return Result.None(R.string.myplay_books_text_none)
        return Result.Text(ch)
    }

    /** The book's text, kept in the app's cache once fetched. */
    private fun text(context: Context, n: Int): String {
        val file = File(File(context.cacheDir, "books").apply { mkdirs() }, "pg$n.txt")
        if (file.isFile && file.length() > 0) return file.readText()
        val t = AudiobookService.get(Gutenberg.textUrl(n), AudiobookService.MAX_TEXT_BYTES) ?: throw java.io.IOException("HTTP 404")
        runCatching { file.writeText(t) }
        return t
    }
}

/**
 * AB-1: the chapter's text over the now-playing view, following the reading: scrolled as far down
 * as the chapter has played (an estimate). Only while parked ([LocalBookTextAllowed]).
 */
@Composable
internal fun BookTextPane(info: PlaybackInfo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val result by produceState<BookText.Result?>(null, info.mediaId) {
        value = withContext(Dispatchers.IO) { BookText.load(context.applicationContext, info.mediaId) }
    }
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag(BOOK_TEXT_TAG)) {
        when (val r = result) {
            null -> Text(stringResource(R.string.myplay_books_text_loading), Modifier.padding(24.dp), style = MaterialTheme.typography.titleMedium)
            is BookText.Result.None -> Text(stringResource(r.why), Modifier.padding(24.dp), style = MaterialTheme.typography.titleMedium)
            is BookText.Result.Text -> {
                val scroll = rememberScrollState()
                var pos by remember { mutableStateOf(info.positionMs) }
                LaunchedEffect(info) {
                    while (true) {
                        pos = if (info.playing && info.sampledAtMs > 0) info.positionMs + (SystemClock.elapsedRealtime() - info.sampledAtMs) else info.positionMs
                        val target = (scroll.maxValue * Gutenberg.followFraction(pos, info.durationMs)).toInt()
                        scroll.animateScrollTo(target)
                        delay(FOLLOW_MS)
                    }
                }
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 32.dp, vertical = 24.dp)) {
                    Text(r.chapter.heading, style = MaterialTheme.typography.titleLarge)
                    Text(r.chapter.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }
    }
}

private const val FOLLOW_MS = 3_000L
internal const val BOOK_TEXT_TAG = "book_text"

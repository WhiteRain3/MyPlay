package net.prototux.aare.ui.phone.next

import android.content.ComponentName
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.suspendCancellableCoroutine
import net.prototux.aare.R
import net.prototux.aare.books.AudiobookService
import net.prototux.aare.books.BookTree
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** AB-1: one entry of the audiobooks' tree, as the phone lists it. */
data class BookItem(val id: String, val title: String, val subtitle: String?, val browsable: Boolean, val playable: Boolean)

/** What the Audiobooks page reads and plays: the car's own library service, or a test's list. */
interface BooksSource {
    suspend fun children(parentId: String): List<BookItem>
    /** By title or author, as the car's search. */
    suspend fun search(query: String): List<BookItem>
    /** A chapter or a "resume:" item: the service turns the id into the book's chapters, from there. */
    fun play(item: BookItem)
    fun release() {}
}

/** The real source: a media3 MediaBrowser to [AudiobookService], the same tree the car browses. */
class MediaBrowserBooks(context: Context) : BooksSource {
    private val future: ListenableFuture<MediaBrowser> =
        MediaBrowser.Builder(context, SessionToken(context, ComponentName(context, AudiobookService::class.java))).buildAsync()

    override suspend fun children(parentId: String): List<BookItem> =
        items(future.await().getChildren(parentId, 0, PAGE, null).await())

    override suspend fun search(query: String): List<BookItem> {
        val b = future.await()
        b.search(query, null).await() // the service has the results once this is done
        return items(b.getSearchResult(query, 0, PAGE, null).await())
    }

    override fun play(item: BookItem) {
        val b = future.takeIf { it.isDone }?.let { runCatching { it.get() }.getOrNull() } ?: return
        b.setMediaItem(MediaItem.Builder().setMediaId(item.id).build())
        b.prepare()
        b.play()
    }

    override fun release() = MediaBrowser.releaseFuture(future)

    private fun items(r: LibraryResult<out List<MediaItem>>): List<BookItem> {
        if (r.resultCode != LibraryResult.RESULT_SUCCESS) throw java.io.IOException("library ${r.resultCode}")
        return r.value.orEmpty().map { m ->
            val md = m.mediaMetadata
            BookItem(
                m.mediaId, md.title?.toString() ?: m.mediaId,
                (md.artist ?: md.subtitle)?.toString()?.takeIf { it.isNotBlank() },
                md.isBrowsable == true, md.isPlayable == true,
            )
        }
    }

    private companion object { const val PAGE = 500 }
}

private suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { c ->
    addListener({ runCatching { get() }.fold({ c.resume(it) }, { c.resumeWithException(it) }) }, MoreExecutors.directExecutor())
}

/**
 * Apps › Audiobooks (AB-1): the car's audiobooks on the phone. It browses the same tree (Continue
 * listening, Languages, Genres, Newest, a book's chapters) and searches by title or author. A chapter
 * or a "Continue" entry plays; the phone's media notification then has the controls. The credit is at
 * the foot. The book's text stays car-only. [source] is for tests.
 */
@Composable
fun NextBooksPage(source: BooksSource? = null) {
    val ctx = LocalContext.current
    val books = remember(source) { source ?: MediaBrowserBooks(ctx.applicationContext) }
    DisposableEffect(books) { onDispose { if (source == null) books.release() } }
    // The way down the tree: ids and their titles (the root has no title of its own).
    var ids by rememberSaveable { mutableStateOf(listOf(BookTree.ROOT)) }
    var titles by rememberSaveable { mutableStateOf(listOf("")) }
    var typed by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var playing by rememberSaveable { mutableStateOf<String?>(null) }
    var list by remember { mutableStateOf<List<BookItem>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var tries by remember { mutableStateOf(0) }
    val here = ids.last()
    LaunchedEffect(here, query, tries) {
        list = null; failed = false
        runCatching { query?.let { books.search(it) } ?: books.children(here) }
            .onSuccess { list = it }.onFailure { failed = true }
    }
    BackHandler(enabled = query != null || ids.size > 1) {
        if (query != null) query = null
        else { ids = ids.dropLast(1); titles = titles.dropLast(1) }
    }
    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-apps/audiobooks"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedTextField(
                typed, { typed = it }, Modifier.fillMaxWidth().testTag("books-search"),
                placeholder = { Text(stringResource(R.string.next_books_search_label), color = NextColors.Text3) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = NextColors.Text2) },
                trailingIcon = if (query != null || typed.isNotEmpty()) ({
                    IconButton({ typed = ""; query = null }) { Icon(Icons.Rounded.Close, stringResource(R.string.next_books_clear_label), tint = NextColors.Text2) }
                }) else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { typed.trim().takeIf { it.isNotEmpty() }?.let { query = it } }),
            )
        }
        playing?.let { t -> item { NextNote(stringResource(R.string.next_books_playing_help, t), Icons.Outlined.Headphones) } }
        if (query == null && ids.size > 1) item {
            NextSection(titles.drop(1).joinToString(" › "))
        }
        val l = list
        when {
            failed -> item {
                NextCard {
                    NextRow(stringResource(R.string.next_books_error_help), onClick = { tries++ }, role = Role.Button) {
                        Text(stringResource(R.string.next_books_retry_label), style = NextType.Button.copy(fontSize = NextType.Value.fontSize), color = NextColors.Int)
                    }
                }
            }
            l == null -> item { NextNote(stringResource(R.string.next_books_loading_help)) }
            l.isEmpty() -> item { NextNote(stringResource(R.string.next_books_empty_help)) }
            else -> item {
                NextCard {
                    l.forEachIndexed { i, b ->
                        if (i > 0) NextDivider()
                        NextRow(
                            b.title, note = b.subtitle?.let { RowNote.Help(it) }, role = Role.Button,
                            lead = { Box(Modifier.size(NextSpace.IconDisc), contentAlignment = Alignment.Center) {
                                Icon(if (b.browsable) Icons.Outlined.Folder else Icons.Rounded.PlayArrow, null, tint = NextColors.Text2)
                            } },
                            onClick = {
                                when {
                                    b.browsable -> { query = null; ids = ids + b.id; titles = titles + b.title }
                                    b.playable -> { books.play(b); playing = b.title }
                                }
                            },
                        )
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.myplay_books_credit), style = NextType.Help, color = NextColors.Text3,
                modifier = Modifier.fillMaxWidth().testTag("books-credit"))
        }
    }
}

package net.prototux.aare.ui.phone.next

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.prototux.aare.ProblemSnapshot
import net.prototux.aare.R

/** BG-1: one saved report as the list shows it: when, the MyPlay version and what the car screen showed. */
data class ProblemRow(val saved: ProblemSnapshot.Saved, val version: String?, val screen: String?)

/** The version and the car screen from a report's header lines ("MyPlay: …", "Car screen: …"). Pure. */
fun problemSummary(text: String): Pair<String?, String?> {
    val head = text.lineSequence().take(8).toList()
    fun after(prefix: String) = head.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.trim()?.takeIf { it.isNotEmpty() }
    return after("MyPlay:") to after("Car screen:")
}

/** The FileProvider's authority after the package name (the manifest's "${applicationId}.reports"). */
internal const val PROBLEMS_AUTHORITY = ".reports"

/** BG-1: a report shared as a file ([uri], a content URI the receiver may read), with its name as the subject. Pure. */
fun problemShareIntent(uri: android.net.Uri, name: String): Intent = Intent(Intent.ACTION_SEND).setType("text/plain")
    .putExtra(Intent.EXTRA_STREAM, uri)
    .putExtra(Intent.EXTRA_SUBJECT, "MyPlay problem " + name.removePrefix("myplay-problem-").removeSuffix(".txt"))
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    .also { it.clipData = android.content.ClipData.newRawUri(name, uri) }

/** What the page needs from the saved reports; the real one is [ProblemSnapshot], a test's a list. */
interface ProblemStore {
    fun list(): List<ProblemSnapshot.Saved>
    fun read(saved: ProblemSnapshot.Saved): String
    fun delete(saved: ProblemSnapshot.Saved): Boolean
    fun share(saved: ProblemSnapshot.Saved)
}

private class RealProblems(private val context: Context) : ProblemStore {
    override fun list() = ProblemSnapshot.list(context)
    override fun read(saved: ProblemSnapshot.Saved) = ProblemSnapshot.read(saved)
    override fun delete(saved: ProblemSnapshot.Saved) = ProblemSnapshot.delete(saved)
    override fun share(saved: ProblemSnapshot.Saved) {
        // As a file, not as text: a long log in EXTRA_TEXT can pass the Binder limit and crash the share (review).
        val uri = runCatching { androidx.core.content.FileProvider.getUriForFile(context, context.packageName + PROBLEMS_AUTHORITY, saved.file) }.getOrNull() ?: return
        context.startSafely(Intent.createChooser(problemShareIntent(uri, saved.name), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * More › Diagnostics › Problem reports (BG-1): what the car's "Something went wrong" button saved,
 * newest first (MyPlay keeps the newest 20): the date and time, the MyPlay version and the car's
 * screen. A report opens to read, share or delete; all can be deleted at once. They are already
 * scrubbed of what looks personal when saved, and stay in the app's own files until shared.
 */
@Composable
fun NextProblemsPage(
    store: ProblemStore? = null,
    /** Where the reports are read: off the main thread in the app; a test runs it at once (no wait on IO threads). */
    io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) {
    val ctx = LocalContext.current
    val problems = remember(store) { store ?: RealProblems(ctx.applicationContext) }
    var version by remember { mutableStateOf(0) }
    // A store handed in (a test, a screenshot) is read at once; the real one off the main thread.
    fun load() = problems.list().map { s -> problemSummary(problems.read(s)).let { (v, sc) -> ProblemRow(s, v, sc) } }
    val rows by produceState(remember(store) { store?.let { load() } }, version) {
        value = withContext(io) { load() }
    }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var askAll by rememberSaveable { mutableStateOf(false) }
    val when_ = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    LazyColumn(
        Modifier.fillMaxSize().testTag("next-page-more/diagnostics/problems"),
        state = rememberNextListState(),
        contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val r = rows
        when {
            r == null -> item { NextNote(stringResource(R.string.next_books_loading_help)) }
            r.isEmpty() -> item {
                NextCard {
                    NextRow(stringResource(R.string.next_problems_none_label), icon = Icons.Outlined.BugReport,
                        note = RowNote.Help(stringResource(R.string.next_problems_none_help)))
                }
            }
            else -> {
                item {
                    NextCard {
                        r.forEachIndexed { i, p ->
                            if (i > 0) NextDivider()
                            NextRow(
                                when_.format(p.saved.atMs), icon = Icons.Outlined.BugReport, role = Role.Button,
                                note = RowNote.Help(listOfNotNull(p.version?.let { "MyPlay $it" }, p.screen).joinToString(" · ")),
                                onClick = { open = p.saved.name },
                            )
                        }
                    }
                }
                item { NextNote(stringResource(R.string.next_problems_kept_help)) }
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        NextButton(stringResource(R.string.next_problems_delete_all_label), { askAll = true }, kind = ButtonKind.DANGER, small = true)
                    }
                }
            }
        }
    }
    rows?.firstOrNull { it.saved.name == open }?.let { p ->
        val text by produceState("", p) { value = withContext(io) { problems.read(p.saved) } }
        NextSheet(when_.format(p.saved.atMs), { open = null }, sub = listOfNotNull(p.version?.let { "MyPlay $it" }, p.screen).joinToString(" · ")) {
            ProblemBody(text, onShare = { problems.share(p.saved) }, onDelete = { problems.delete(p.saved); open = null; version++ })
        }
    }
    if (askAll) NextConfirm(
        stringResource(R.string.next_problems_delete_all_label), stringResource(R.string.next_problems_delete_all_info),
        stringResource(R.string.next_problems_delete_label),
        onConfirm = { rows?.forEach { problems.delete(it.saved) }; askAll = false; version++ },
        onDismiss = { askAll = false }, danger = true,
    )
}

/** A report's text and its two buttons (apart from the sheet's frame, so the screenshots can draw them too). */
@Composable
internal fun ProblemBody(text: String, onShare: () -> Unit, onDelete: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).testTag("problem-text")) {
        Text(text, style = NextType.Help.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp), color = NextColors.Text2)
    }
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NextButton(stringResource(R.string.next_problems_delete_label), onDelete, Modifier.weight(1f), ButtonKind.DANGER)
        NextButton(stringResource(R.string.next_problems_share_label), onShare, Modifier.weight(1f))
    }
}

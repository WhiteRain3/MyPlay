package net.prototux.aare.dj

import android.content.Context
import net.prototux.aare.Settings

/** Why a song can't be mixed. */
enum class CantMix {
    /** No sound in it, a kind the phone cannot decode, or a damaged file. */
    UNREADABLE,
    /** Copy-protected. */
    PROTECTED,
    /** Longer than [SongDecoder.MAX_SECONDS]. */
    TOO_LONG,
    /** It plays, but our look at it broke off. Auto DJ still plays it, and only fades. */
    FAILED,
    /** Marked before reasons were kept. */
    UNKNOWN,
}

/** What a list of songs shows of one; the rest is in [DjLibrary.analysis]. */
data class DjFacts(
    /** Null when no beat was found. */
    val bpm: Double?,
    /** False: the beat is not trusted, and the song is only faded. */
    val sure: Boolean,
    /** For [Keys.name]; -1 unknown. */
    val key: Int,
    /** 1 (calm) to 10 (wild). */
    val energy: Int,
    val loudness: Float,
    /** Seconds, as decoded. */
    val duration: Double,
    /** Looked at by an older finder: only safe mixes until it has been listened to again. */
    val rough: Boolean = false,
)

/** One song of the library. [why] only when it can't be mixed; [facts] when it is ready, or to be looked at again by a better finder. */
data class DjEntry(val song: DjSong, val status: Status, val why: CantMix? = null, val facts: DjFacts? = null) {
    enum class Status { READY, TO_CHECK, CHECKING, CANT_MIX }
}

/** The songs of a source and what is known about each, for the phone's pages. All of it reads the storage: not on the main thread. */
object DjLibrary {
    fun songs(context: Context, source: String = Settings(context).djSource): List<DjEntry> =
        entries(PhoneSongs(context.applicationContext).songs(source), Dj.store(context), DjCheck.state.value.checking)

    internal fun entries(songs: List<DjSong>, store: AnalysisStore, checking: String?): List<DjEntry> = songs.map { s ->
        val facts = store.facts(s.id)
        val why = if (facts == null) store.why(s.id) else null
        when {
            facts != null && store.has(s.id) -> DjEntry(s, DjEntry.Status.READY, facts = facts)
            s.id == checking -> DjEntry(s, DjEntry.Status.CHECKING, facts = facts)
            why != null -> DjEntry(s, DjEntry.Status.CANT_MIX, why)
            else -> DjEntry(s, DjEntry.Status.TO_CHECK, facts = facts)
        }
    }

    /** All that is known about one song, with its parts and its picture; null before it was looked at. */
    fun analysis(context: Context, id: String): SongAnalysis? = Dj.store(context).get(id)

    /** Forgets what is known about a song, so that it is looked at again: at the next charge, or with [DjCheck.checkNow]. */
    fun retry(context: Context, id: String) {
        Dj.store(context).forget(id)
        DjCheck.refresh(context)
    }
}

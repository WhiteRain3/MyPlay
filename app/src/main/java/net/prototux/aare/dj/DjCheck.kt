package net.prototux.aare.dj

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import net.prototux.aare.DiagLog
import net.prototux.aare.Settings

/** How far the songs of the chosen source have been looked at. [known] is false until counted. */
data class DjCheckState(val known: Boolean = false, val ready: Int = 0, val toCheck: Int = 0, val cantMix: Int = 0, val running: Boolean = false, val allowed: Boolean = true,
    /** The [DjSong.id] being looked at. */
    val checking: String? = null,
    /** Running because the owner asked ([DjCheck.checkNow]), not because the phone charges. */
    val asked: Boolean = false,
    /** When a song was last looked at, as clock time in ms. */
    val lastChecked: Long? = null,
) {
    val total: Int get() = ready + toCheck + cantMix
}

/**
 * Finds the beats of the chosen songs ahead of time, while the phone charges, so that the mixes are
 * good from the first evening on. The phone's page shows [state].
 */
object DjCheck {
    private val _state = MutableStateFlow(DjCheckState())
    val state: StateFlow<DjCheckState> get() = _state
    private val counter = Executors.newSingleThreadExecutor { r -> Thread(r, "myplay-dj-count").apply { isDaemon = true } }

    /** Counts again, and has what is left looked at when the phone next charges. Call it when the page opens or the source changes. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        counter.execute {
            val songs = PhoneSongs(app)
            val source = Settings(app).djSource
            val store = Dj.store(app)
            count(songs.songs(source), store, songs.allowed() || DjSource.free(source, store))
            if (_state.value.toCheck > 0) schedule(app)
        }
    }

    internal fun count(songs: List<DjSong>, store: AnalysisStore, allowed: Boolean = true) {
        var ready = 0
        var bad = 0
        for (s in songs) if (store.has(s.id)) ready++ else if (store.why(s.id) != null) bad++
        _state.update { it.copy(known = true, ready = ready, cantMix = bad, toCheck = songs.size - ready - bad, allowed = allowed, lastChecked = store.lastLooked) }
    }

    internal fun running(on: Boolean, asked: Boolean = false) = _state.update { it.copy(running = on, asked = on && asked, checking = null) }

    /**
     * Looks at the songs now, charging or not, until all are done, the phone gets warm or [stopNow]. Android may
     * break it off when the app is left; what remains waits for the charger. It takes over from a check that runs because the phone charges.
     */
    fun checkNow(context: Context) {
        val app = context.applicationContext
        // A deadline of now, and nothing to wait for.
        app.getSystemService(JobScheduler::class.java)?.schedule(JobInfo.Builder(NOW, ComponentName(app, DjCheckService::class.java)).setOverrideDeadline(0).build())
    }

    /** Ends what [checkNow] began. */
    fun stopNow(context: Context) { context.applicationContext.getSystemService(JobScheduler::class.java)?.cancel(NOW) }

    internal fun schedule(app: Context) {
        val jobs = app.getSystemService(JobScheduler::class.java) ?: return
        if (jobs.getPendingJob(JOB) != null) return
        jobs.schedule(JobInfo.Builder(JOB, ComponentName(app, DjCheckService::class.java)).setRequiresCharging(true).build())
    }

    /**
     * Looks at each song not yet looked at. Stops when [stop] says so; true when all are done.
     */
    internal fun work(songs: List<DjSong>, store: AnalysisStore, decoder: DjDecoder, stop: () -> Boolean): Boolean {
        count(songs, store)
        try {
            return songs.all { s -> !stop() && (store.has(s.id) || store.why(s.id) != null || one(s, store, decoder, stop)) }
        } finally {
            // The player learns songs too, meanwhile.
            count(songs, store)
        }
    }

    /** False when it was broken off, or there is no room. */
    private fun one(s: DjSong, store: AnalysisStore, decoder: DjDecoder, stop: () -> Boolean): Boolean {
        _state.update { it.copy(checking = s.id) }
        val got = decoder.decode(s, {}, stop)
        val pcm = got.pcm
        if (pcm != null) {
            val a = try { look(s, pcm, DjPlayback.RATE, store, stop) } finally { pcm.close() }
            if (a == null && stop()) return false
        } else store.markBad(s.id, (got.why ?: return false).cantMix ?: return false)
        _state.update {
            val ready = store.has(s.id)
            it.copy(ready = it.ready + if (ready) 1 else 0, cantMix = it.cantMix + if (ready) 0 else 1, toCheck = it.toCheck - 1, lastChecked = store.lastLooked)
        }
        return true
    }

    private const val JOB = 0x0D1
    internal const val NOW = 0x0D2
}

/** Android starts it when the phone charges, or at once for [DjCheck.checkNow]. One look at a time. */
class DjCheckService : JobService() {
    private val stops = ConcurrentHashMap<Int, AtomicBoolean>()

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        val asked = params.jobId == DjCheck.NOW
        // What the one asked for leaves over, it leaves to the next charge.
        if (!turns.join(asked)) return false
        val stopped = AtomicBoolean().also { stops[params.jobId] = it }
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            turns.begin(asked)
            DjCheck.running(true, asked)
            val done = try {
                runCatching { DjCheck.work(PhoneSongs(app).songs(Settings(app).djSource), Dj.store(app), Dj.decoder(app)) { stopped.get() || turns.givesWay(asked) || hot() } }.getOrDefault(true)
            } finally {
                DjCheck.running(false)
                turns.end(asked)
            }
            DiagLog.add("dj: looked at songs, ${if (done) "done" else "more later"} (${DjCheck.state.value.ready} ready, ${DjCheck.state.value.toCheck} to go)")
            // Asked for, and too warm or no room: not again by itself, but at the next charge.
            if (asked && !done) DjCheck.schedule(app)
            if (!stopped.get()) jobFinished(params, !done && !asked)
        }, "myplay-dj-check").start()
        return true
    }

    /** The phone is getting warm: this can wait. */
    private fun hot(): Boolean = Build.VERSION.SDK_INT >= 29 &&
        (getSystemService(PowerManager::class.java)?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_MODERATE

    /** Android ends it, or [DjCheck.stopNow]. What was asked for does not come back by itself. */
    override fun onStopJob(params: JobParameters): Boolean {
        stops[params.jobId]?.set(true)
        return params.jobId != DjCheck.NOW
    }

    private companion object { val turns = CheckTurns() }
}

/** One look at a time, and the one asked for goes before the one that runs because the phone charges. */
internal class CheckTurns {
    private val turn = Semaphore(1)
    /** How many were asked for and wait or run. */
    private val wanted = AtomicInteger()

    /** False: not now. After true come [begin], perhaps a wait, and [end]. */
    fun join(asked: Boolean): Boolean = if (asked) { wanted.incrementAndGet(); true } else wanted.get() == 0 && turn.tryAcquire()

    /** Waits until the other one has let go, which it does within its song. */
    fun begin(asked: Boolean) { if (asked) turn.acquireUninterruptibly() }

    fun givesWay(asked: Boolean) = !asked && wanted.get() > 0

    fun end(asked: Boolean) { if (asked) wanted.decrementAndGet(); turn.release() }
}

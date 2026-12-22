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
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.prototux.aare.DiagLog
import net.prototux.aare.Settings

/** How far the songs of the chosen source have been looked at. [known] is false until counted. */
data class DjCheckState(val known: Boolean = false, val ready: Int = 0, val toCheck: Int = 0, val cantMix: Int = 0, val running: Boolean = false, val allowed: Boolean = true) {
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
            count(songs.songs(source), Dj.store(app), songs.allowed() || source.startsWith(DjSource.PICKED))
            if (_state.value.toCheck > 0) schedule(app)
        }
    }

    internal fun count(songs: List<DjSong>, store: AnalysisStore, allowed: Boolean = true) {
        val bad = songs.count { store.isBad(it.id) }
        val ready = songs.count { store.has(it.id) }
        _state.value = _state.value.copy(known = true, ready = ready, cantMix = bad, toCheck = songs.size - ready - bad, allowed = allowed)
    }

    internal fun running(on: Boolean) { _state.value = _state.value.copy(running = on) }

    private fun schedule(app: Context) {
        val jobs = app.getSystemService(JobScheduler::class.java) ?: return
        if (jobs.getPendingJob(JOB) != null) return
        jobs.schedule(JobInfo.Builder(JOB, ComponentName(app, DjCheckService::class.java)).setRequiresCharging(true).build())
    }

    /**
     * Looks at each song not yet looked at. Stops when [stop] says so; true when all are done.
     */
    internal fun work(songs: List<DjSong>, store: AnalysisStore, decoder: DjDecoder, stop: () -> Boolean): Boolean {
        for (s in songs) {
            if (stop()) return false
            if (store.has(s.id) || store.isBad(s.id)) continue
            val got = decoder.decode(s, {}, stop)
            val pcm = got.pcm
            if (pcm != null) {
                val a = try { runCatching { analyse(pcm, DjPlayback.RATE, stop) }.getOrNull() } finally { (pcm as? DecodedSong)?.close() }
                if (a != null) store.put(s.id, a) else if (stop()) return false
            } else when (got.why) {
                SongDecoder.Problem.NO_SPACE, SongDecoder.Problem.CANCELLED -> return false
                else -> store.markBad(s.id)
            }
            count(songs, store)
        }
        return true
    }

    private const val JOB = 0x0D1
}

class DjCheckService : JobService() {
    @Volatile private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        stopped = false
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            DjCheck.running(true)
            val done = runCatching { DjCheck.work(PhoneSongs(app).songs(Settings(app).djSource), Dj.store(app), Dj.decoder(app)) { stopped || hot() } }.getOrDefault(true)
            DjCheck.running(false)
            DiagLog.add("dj: looked at songs, ${if (done) "done" else "more later"} (${DjCheck.state.value.ready} ready, ${DjCheck.state.value.toCheck} to go)")
            if (!stopped) jobFinished(params, !done)
        }, "myplay-dj-check").start()
        return true
    }

    /** The phone is getting warm: this can wait. */
    private fun hot(): Boolean = Build.VERSION.SDK_INT >= 29 &&
        (getSystemService(PowerManager::class.java)?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_MODERATE

    override fun onStopJob(params: JobParameters): Boolean { stopped = true; return true }
}

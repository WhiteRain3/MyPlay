package net.prototux.aare.dj

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.annotation.RequiresApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import net.prototux.aare.DiagLog
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.host.CarRuntime

/** How far the songs of the chosen source have been looked at. [known] is false until counted. */
data class DjCheckState(val known: Boolean = false, val ready: Int = 0, val toCheck: Int = 0, val cantMix: Int = 0, val running: Boolean = false, val allowed: Boolean = true,
    /** The [DjSong.id] being looked at. */
    val checking: String? = null,
    /** Running because the owner asked ([DjCheck.checkNow]), not because the phone charges. */
    val asked: Boolean = false,
    /** When a song was last looked at, as clock time in ms. */
    val lastChecked: Long? = null,
    /** The owner said not to look at songs ahead of time ([DjCheck.pause]). */
    val paused: Boolean = false,
    /** Seconds until all are looked at, at the speed of the last ones; null when not running or not known yet. */
    val secondsLeft: Int? = null,
    /** Of those [ready], looked at by an older finder: they are mixed in safe ways until they have been listened to again. */
    val toImprove: Int = 0,
) {
    val total: Int get() = ready + toCheck + cantMix
    /** "Improving beat timing · [improved] of [ready]", once all have been looked at once. */
    val improving: Boolean get() = toCheck == 0 && toImprove > 0
    val improved: Int get() = ready - toImprove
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
            _state.update { it.copy(paused = Settings(app).djCheckPaused) }
            val store = Dj.store(app)
            count(songs.songs(source), store, songs.allowed() || DjSource.free(source, store))
            if (songs.allowed() || DjSource.free(source, store)) schedule(app)
        }
    }

    /** The app starts: if the DJ was ever used, songs still to be looked at (or new since) are, at the next charge. */
    fun wake(context: Context) {
        if (!File(context.noBackupFilesDir, "dj").isDirectory) return
        // Nothing runs yet: a notice still there is from a run that was killed.
        DjCheckNotice(context.applicationContext).gone()
        schedule(context.applicationContext)
        val app = context.applicationContext
        // What is on the phone now is not new.
        counter.execute { runCatching { Dj.library(app).takeIf { it.isNotEmpty() }?.let { l -> Dj.store(app).history.then.settle(l) { l } } } }
    }

    private val failures = AtomicInteger()

    /** What [work] says; false when it fails in whatever way, no memory left included, so that it is tried again, after longer and longer waits. */
    internal fun attempt(work: () -> Boolean): Boolean = try { work().also { failures.set(0) } } catch (e: Throwable) {
        DiagLog.add("dj check: failed (${e.javaClass.simpleName}), ${failures.incrementAndGet()} in a row")
        false
    }

    internal fun count(songs: List<DjSong>, store: AnalysisStore, allowed: Boolean = true) {
        var ready = 0
        var bad = 0
        var old = 0
        for (s in songs) if (store.has(s.id)) { ready++; if (!store.full(s.id)) old++ } else if (store.why(s.id) != null) bad++
        _state.update { it.copy(known = true, ready = ready, cantMix = bad, toCheck = songs.size - ready - bad, allowed = allowed, lastChecked = store.lastLooked, toImprove = old) }
    }

    internal fun running(on: Boolean, asked: Boolean = false) = _state.update { it.copy(running = on, asked = on && asked, checking = null, secondsLeft = null) }

    /**
     * Looks at the songs now, charging or not, until all are done, the phone gets warm, [stopNow], or Android's limit of
     * some hours a day; what remains waits for the charger. It takes over from a check that runs because the phone charges.
     */
    fun checkNow(context: Context) {
        val app = context.applicationContext
        // Refused when the app is not on the screen.
        runCatching { app.startForegroundService(Intent(app, DjCheckNowService::class.java)) }.onFailure { asJob(app) }
    }

    /** The same, but Android ends it after some minutes. */
    internal fun asJob(app: Context) {
        // A deadline of now, and nothing to wait for.
        app.getSystemService(JobScheduler::class.java)?.schedule(JobInfo.Builder(NOW, ComponentName(app, DjCheckService::class.java)).setOverrideDeadline(0).build())
    }

    /** Ends any look at the songs, within a second or two. What was found stays; the rest waits for a later charge. */
    fun stopNow(context: Context) {
        val app = context.applicationContext
        halts.incrementAndGet()
        val jobs = app.getSystemService(JobScheduler::class.java) ?: return
        jobs.cancel(NOW)
        jobs.cancel(JOB)
        schedule(app, AFTER_STOP_MS)
    }

    /** With [on], songs are not looked at while the phone charges, until it is turned off. Auto DJ still looks at the next song it plays. */
    fun pause(context: Context, on: Boolean) {
        val app = context.applicationContext
        Settings(app).djCheckPaused = on
        _state.update { it.copy(paused = on) }
        DiagLog.add("dj check: ${if (on) "paused" else "not paused any more"}")
        if (on) stopNow(app) else schedule(app)
    }

    /** Goes up with every [stopNow]. */
    internal val halts = AtomicInteger()

    internal fun schedule(app: Context, wait: Long = 0) {
        val jobs = app.getSystemService(JobScheduler::class.java) ?: return
        if (Settings(app).djCheckPaused || jobs.getPendingJob(JOB) != null) return
        // Kept over a restart of the phone. Android breaks it off after some minutes: the waits until it goes on stay short.
        val job = JobInfo.Builder(JOB, ComponentName(app, DjCheckService::class.java)).setRequiresCharging(true).setPersisted(true)
            .setBackoffCriteria(10_000L, JobInfo.BACKOFF_POLICY_LINEAR)
        if (wait > 0) job.setMinimumLatency(wait)
        runCatching { jobs.schedule(job.build()) }.onFailure { DiagLog.add("dj check: could not be planned (${it.javaClass.simpleName})") }
    }

    /**
     * What to look at and in which order: [first] (what is to be played now), songs new on the phone, the ones in a set
     * or that the owner likes or played lately, the rest; then again those an older finder looked at. Songs never to be
     * played come last, and files of a recording of which another file is played.
     */
    internal fun order(songs: List<DjSong>, store: AnalysisStore, first: List<String> = emptyList(), now: Long = System.currentTimeMillis()): List<DjSong> {
        val soon = first.withIndex().associate { it.value to it.index }
        val lately = store.history.recent(LATELY).flatMap { listOf(it.from, it.to) }.toSet()
        val liked = store.history.ratedSongs().filterValues { it == DjMix.Rating.UP }.keys + store.sets.all().flatMap { it.songs }
        val spare = store.twins.which(songs).groups.flatMap { it.drop(1) }.map { it.id }.toSet() + store.twins.hidden()
        fun rank(s: DjSong): Int {
            if (s.id in soon) return 0
            if (s.id in spare) return 5
            val weight = store.fixes.get(s.id).weight
            return when {
                weight == DjSongFix.Weight.NEVER -> 4
                s.isNew(now) -> 1
                weight == DjSongFix.Weight.MORE || s.id in lately || s.id in liked -> 2
                else -> 3
            }
        }
        val todo = songs.filter { store.why(it.id) == null && !store.full(it.id) }.map { it to rank(it) }
            .sortedWith(compareBy({ it.second }, { soon[it.first.id] ?: 0 }, { if (it.second == 1) -it.first.changed else 0L })).map { it.first }
        val (again, fresh) = todo.partition { store.has(it.id) }
        // What is about to be played, even if looked at before; it is worth more now than one for another day.
        return again.filter { it.id in soon } + fresh + again.filter { it.id !in soon }
    }

    /**
     * Looks at each song not yet looked at, [threads] at a time, and rests [rest] ms after one that took so many.
     * Stops when [stop] says so; true when all are done.
     */
    internal fun work(songs: List<DjSong>, store: AnalysisStore, listener: DjListener, threads: Int = 1, first: List<String> = emptyList(), rest: (Long) -> Long = { 0 }, stop: () -> Boolean): Boolean {
        count(songs, store)
        val todo = ConcurrentLinkedQueue(order(songs, store, first))
        val broken = AtomicBoolean()
        val began = SystemClock.elapsedRealtime()
        val done = AtomicInteger()
        val halt = { broken.get() || stop() }
        fun run() {
            while (!halt()) {
                val s = todo.poll() ?: return
                val from = SystemClock.elapsedRealtime()
                // The player learns songs too, meanwhile.
                if (!store.full(s.id) && !one(s, store, listener, halt)) { broken.set(true); return }
                val n = done.incrementAndGet()
                val now = SystemClock.elapsedRealtime()
                if (n >= 3) _state.update { s -> val left = if (s.toCheck > 0) s.toCheck else s.toImprove; s.copy(secondsLeft = if (left == 0) null else ((now - began) / 1000.0 / n * left).toInt()) }
                var left = rest(now - from)
                while (left > 0 && !halt()) { Thread.sleep(min(left, 200)); left -= 200 }
            }
            if (todo.isNotEmpty()) broken.set(true)
        }
        try {
            val more = List(threads - 1) { Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); runCatching { run() }.onFailure { broken.set(true) } }, "myplay-dj-check-${it + 2}").apply { start() } }
            try { run() } finally { more.forEach { it.join() } }
            return !broken.get()
        } finally {
            count(songs, store)
        }
    }

    /** False when it was broken off. */
    private fun one(s: DjSong, store: AnalysisStore, listener: DjListener, stop: () -> Boolean): Boolean {
        val had = store.has(s.id)
        _state.update { it.copy(checking = s.id) }
        val got = listener.listen(s, stop)
        val a = got.analysis
        // One that was looked at before keeps what was found then, whatever goes wrong now; it is not tried for ever.
        if (a != null) store.put(s.id, a) else if (had) return !stop() else store.markBad(s.id, got.why ?: return false)
        if (had) _state.update { it.copy(toImprove = max(0, it.toImprove - 1), lastChecked = store.lastLooked) }
        else _state.update { it.copy(ready = it.ready + if (a != null) 1 else 0, cantMix = it.cantMix + if (a != null) 0 else 1, toCheck = max(0, it.toCheck - 1), lastChecked = store.lastLooked) }
        return true
    }

    private const val AFTER_STOP_MS = 60 * 60_000L
    private const val LATELY = 100
    private const val JOB = 0x0D1
    internal const val NOW = 0x0D2
}

/** One look at the songs, from its place in the queue to its last word in the log. [asked]: by the owner, not because the phone charges. */
internal class DjCheckRun(private val app: Context, private val asked: Boolean) {
    private val stopped = AtomicBoolean()
    private val halts = DjCheck.halts.get()

    /** False: not now. After true comes [work]. */
    fun join(): Boolean = turns.join(asked)

    /** Android wants it to end. */
    fun stop() { stopped.set(true) }

    /** Android ended it: nobody waits for the outcome. */
    val isStopped: Boolean get() = stopped.get()

    /** Stopped by the owner meanwhile: it is not to be tried again by itself. */
    val halted: Boolean get() = DjCheck.halts.get() != halts

    /** Takes its time, on a thread of its own. True when all songs are done. */
    fun work(): Boolean {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        turns.begin(asked)
        DjCheck.running(true, asked)
        val began = SystemClock.elapsedRealtime()
        // The first reason to stop is the one that is told.
        var why: String? = null
        val stop = {
            val now = when {
                halted -> "stopped by hand"
                stopped.get() -> "Android ended it"
                turns.givesWay(asked) -> "Check now took over"
                hot() -> "the phone is warm"
                else -> null
            }
            if (now != null && why == null) why = now
            now != null
        }
        val threads = if (Runtime.getRuntime().availableProcessors() >= 6) 2 else 1
        var was = 0
        var old = 0
        val done = try {
            DjCheck.attempt {
                val songs = PhoneSongs(app).songs(Settings(app).djSource)
                val store = Dj.store(app)
                DjCheck.count(songs, store)
                was = DjCheck.state.value.toCheck
                old = DjCheck.state.value.toImprove
                // Nothing to do is nothing to tell.
                if (DjCheck.order(songs, store).isEmpty()) return@attempt true
                DiagLog.add("dj check: started ${if (asked) "by hand" else "on charge"} ($was of ${songs.size} to go, $old to improve, $threads at a time)")
                val note = DjCheckNotice(app)
                note.show(DjCheck.state.value)
                val told = CoroutineScope(Dispatchers.Default).launch { DjCheck.state.collectLatest { note.show(it); delay(NOTICE_MS) } }
                try {
                    DjCheck.work(songs, store, Dj.listener(app), threads, listOfNotNull(Dj.state.value.next?.song?.id, Dj.state.value.now?.song?.id), { took -> if (!asked && busy()) took else 0 }, stop)
                } finally { runBlocking { told.cancelAndJoin() }; note.gone() }
            }
        } finally {
            DjCheck.running(false)
            turns.end(asked)
        }
        val s = DjCheck.state.value
        val seconds = (SystemClock.elapsedRealtime() - began) / 1000
        if (why != null || was > 0 || old > 0) DiagLog.add("dj check: ${if (done) "done" else why ?: "no room or no song could be read"}; ${was - s.toCheck} songs and ${old - s.toImprove} improved in $seconds s, ${s.ready} ready, ${s.toCheck} to go, ${s.cantMix} can't be mixed")
        // Asked for and broken off: not again by itself, but at the next charge.
        if (asked && !done) DjCheck.schedule(app)
        return done
    }

    /** Somebody uses the phone, or it runs the car's screen: then half the time is left to that. */
    private fun busy(): Boolean = app.getSystemService(PowerManager::class.java)?.isInteractive == true || CarRuntime.active != null

    /** The phone is getting warm: this can wait. */
    private fun hot(): Boolean = Build.VERSION.SDK_INT >= 29 &&
        (app.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_MODERATE

    private companion object {
        val turns = CheckTurns()
        const val NOTICE_MS = 2000L
    }
}

/** Android starts it when the phone charges, or at once where [DjCheckNowService] may not run. One look at a time. */
class DjCheckService : JobService() {
    private val runs = ConcurrentHashMap<Int, DjCheckRun>()

    override fun onStartJob(params: JobParameters): Boolean {
        val asked = params.jobId == DjCheck.NOW
        if (!asked && Settings(applicationContext).djCheckPaused) { DiagLog.add("dj check: skipped, paused"); return false }
        val run = DjCheckRun(applicationContext, asked)
        // What the one asked for leaves over, it leaves to the next charge.
        if (!run.join()) { DiagLog.add("dj check: skipped, one is running"); return false }
        runs[params.jobId] = run
        Thread({
            val done = run.work()
            if (!run.isStopped) jobFinished(params, !done && !asked && !run.halted)
        }, "myplay-dj-check").start()
        return true
    }

    /** Android ends it, or [DjCheck.stopNow]. What was asked for does not come back by itself. */
    override fun onStopJob(params: JobParameters): Boolean {
        runs[params.jobId]?.stop()
        return params.jobId != DjCheck.NOW
    }
}

/**
 * [DjCheck.checkNow], for as long as it takes: Android lets it go on while its notification shows, up to six hours a day.
 * It reads the songs on this phone and nothing else, and uses no network.
 */
class DjCheckNowService : Service() {
    private var run: DjCheckRun? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val note = DjCheckNotice(applicationContext).build(DjCheck.state.value)
        val shown = runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(DjCheckNotice.ID, note, type()) else startForeground(DjCheckNotice.ID, note)
        }.onFailure { DiagLog.add("dj check: may not run on (${it.javaClass.simpleName})") }.isSuccess
        if (run != null) return START_NOT_STICKY
        if (!shown) { DjCheck.asJob(applicationContext); stopSelf(); return START_NOT_STICKY }
        val mine = DjCheckRun(applicationContext, asked = true)
        run = mine
        mine.join()
        Thread({
            // The screen may go dark meanwhile.
            val awake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "myplay:dj-check")
            runCatching { awake?.acquire(LONGEST_MS) }
            try { mine.work() } finally {
                runCatching { if (awake?.isHeld == true) awake.release() }
                Handler(Looper.getMainLooper()).post { run = null; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            }
        }, "myplay-dj-check-now").start()
        return START_NOT_STICKY
    }

    /** Its time for today is up: it has a few seconds to end. The rest waits for the charger. */
    override fun onTimeout(startId: Int, fgsType: Int) { run?.stop(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }

    override fun onDestroy() { run?.stop(); super.onDestroy() }

    internal companion object {
        private const val LONGEST_MS = 6 * 60 * 60_000L

        @RequiresApi(29)
        fun type(): Int = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    }
}

/** "Checking songs · 120 of 1,300", or "Improving beat timing · ..." when all were looked at once, with Stop, while it runs. */
internal class DjCheckNotice(private val app: Context) {
    private val nm = app.getSystemService(NotificationManager::class.java)

    fun build(s: DjCheckState): Notification {
        nm?.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.next_dj_check_channel_label), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getBroadcast(app, ID, Intent(app, DjCheckStop::class.java), PendingIntent.FLAG_IMMUTABLE)
        val done = s.ready + s.cantMix
        val again = s.toCheck == 0
        return Notification.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_notification).setOngoing(true).setOnlyAlertOnce(true)
            .setContentTitle(app.getString(if (again) R.string.next_dj_improve_notice_label else R.string.next_dj_check_notice_label))
            .setContentText(if (again) app.getString(R.string.next_dj_check_notice_help, s.improved, s.ready) else app.getString(R.string.next_dj_check_notice_help, done, s.total))
            .setProgress(if (again) s.ready else s.total, if (again) s.improved else done, false)
            .addAction(Notification.Action.Builder(null, app.getString(R.string.next_dj_stop_button_label), stop).build())
            .build()
    }

    // Without the permission to show notifications this does nothing.
    fun show(s: DjCheckState) { runCatching { nm?.notify(ID, build(s)) } }
    fun gone() { runCatching { nm?.cancel(ID) } }

    internal companion object {
        const val CHANNEL = "dj_check"
        const val ID = 0x0D3
    }
}

/** Stop on the notification. */
class DjCheckStop : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = DjCheck.stopNow(context)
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

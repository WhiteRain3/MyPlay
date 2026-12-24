package net.prototux.aare.dj

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.prototux.aare.Settings
import net.prototux.aare.host.CarRuntime

/** What the phone's page shows of a mix it lets one hear. */
data class DjPreviewState(
    val what: What = What.OFF,
    val from: String? = null, val to: String? = null,
    /** Known once it plays. */
    val move: Move? = null, val beats: Int = 0,
    /** 0..1 of the piece heard. */
    val progress: Double = 0.0,
) {
    enum class What {
        OFF, PREPARING, PLAYING,
        /** One of the two can't be read, or there is no room or no sound output. */
        FAILED,
        /** Auto DJ is on, or a car is connected, which would get the sound. */
        BUSY,
    }
}

/** Lets one hear how a song goes into another, from a little before to a little after, on the phone's own output. Main thread. */
object DjPreview {
    private val _state = MutableStateFlow(DjPreviewState())
    val state: StateFlow<DjPreviewState> get() = _state
    private var player: MixPreview? = null

    fun play(context: Context, from: DjSong, to: DjSong) {
        val app = context.applicationContext
        val p = player ?: MixPreview(Dj.store(app), Dj.decoder(app), { PhoneOutput() }, PhoneFocus(app), Handler(Looper.getMainLooper()), ::busy) { _state.value = it }.also { player = it }
        p.play(from, to, Settings(app).djStyle)
    }

    fun stop() { player?.stop() }

    private fun busy() = Dj.state.value.on || CarRuntime.active?.isCar == true
}

/** Decodes the two songs and plays the one mix, on a thread of its own. Main thread; [show] is called there too. */
internal class MixPreview(
    private val store: AnalysisStore, private val decoder: DjDecoder, private val output: () -> DjOutput, private val focus: DjFocus,
    private val main: Handler, private val busy: () -> Boolean, private val show: (DjPreviewState) -> Unit,
) {
    private val rate = DjPlayback.RATE
    @Volatile private var run = 0
    private var state = DjPreviewState()
    /** The one before must have let go of its songs and the output first. */
    private var thread: Thread? = null

    private fun set(s: DjPreviewState) { state = s; show(s) }

    fun play(from: DjSong, to: DjSong, style: MixStyle) {
        stop()
        val asked = DjPreviewState(DjPreviewState.What.PREPARING, from.id, to.id)
        if (busy()) return set(asked.copy(what = DjPreviewState.What.BUSY))
        val mine = ++run
        set(asked)
        main.postDelayed(watch, WATCH_MS)
        val before = thread
        thread = Thread({
            before?.join()
            val done = runCatching { hear(mine, from, to, style) }.getOrDefault(false)
            main.post { if (mine == run) { over(); set(if (done) DjPreviewState() else asked.copy(what = DjPreviewState.What.FAILED)) } }
        }, "myplay-dj-preview").apply { isDaemon = true; start() }
    }

    fun stop() {
        run++
        over()
        if (state.what != DjPreviewState.What.OFF) set(DjPreviewState())
    }

    private fun over() { main.removeCallbacks(watch); focus.leave() }

    /** Auto DJ starts, or a car comes: they go first. */
    private val watch = object : Runnable {
        override fun run() { if (busy()) { val s = state; stop(); set(DjPreviewState(DjPreviewState.What.BUSY, s.from, s.to)) } else main.postDelayed(this, WATCH_MS) }
    }

    /** True when it was heard to its end, or is no longer wanted. */
    private fun hear(mine: Int, from: DjSong, to: DjSong, style: MixStyle): Boolean {
        val gone = { mine != run }
        fun load(s: DjSong): LoadedSong? {
            val pcm = decoder.decode(s, {}, gone).pcm ?: return null
            // Once it is known here, it is known everywhere.
            val a = runCatching { store.get(s.id) ?: look(s, pcm, rate, store, gone) }.getOrElse { pcm.close(); throw it }
            return LoadedSong(s.id, pcm, a)
        }
        val a = load(from) ?: return gone()
        val b = try { load(to) } catch (e: Throwable) { a.pcm.close(); throw e }
        if (b == null) { a.pcm.close(); return gone() }
        val dj = AutoDj(Mixer(rate).apply { onDrop = { it.close() } })
        val out = output()
        try {
            val lean = store.history.taste().lean()
            val x = a.analysis?.takeIf { it.sure }
            val y = b.analysis?.takeIf { it.sure }
            val t = if (x == null || y == null) null else runCatching { TransitionPlanner(x, y, style, lean).plan(0.0) }.getOrNull()
            // The mix as it would come in an evening, only with less of the song before it.
            dj.onAsk = { dj.answer(it, t) }
            dj.style = style
            val end = a.analysis?.end ?: (a.pcm.frames.toDouble() / rate)
            dj.start(a, max(0.0, (t?.start ?: (end - MixPlanner.PLAIN_SECONDS)) - BEFORE))
            dj.queue(b)
            val plan = dj.plan ?: return false
            val whole = dj.untilMix + plan.seconds + AFTER
            if (gone()) return true
            // Not a sound before it may be heard.
            val asked = CountDownLatch(1)
            main.post {
                if (gone()) return@post asked.countDown()
                if (!focus.take({ if (!gone()) stop() }, {})) { run++; over(); set(state.copy(what = DjPreviewState.What.FAILED)) }
                else set(state.copy(what = DjPreviewState.What.PLAYING, move = t?.move ?: Move.FADE, beats = t?.beats ?: 0))
                asked.countDown()
            }
            while (!asked.await(50, TimeUnit.MILLISECONDS)) if (gone()) return true
            val block = FloatArray(2 * Mixer.BLOCK)
            var n = 0L
            val total = (whole * rate).toLong()
            while (n < total && !gone()) {
                dj.render(block, Mixer.BLOCK)
                // In and out softly, for it starts and ends in the middle of a song.
                for (i in block.indices) block[i] *= minOf(1f, (n + i / 2) / (0.5f * rate), (total - n - i / 2) / (2f * rate)).coerceAtLeast(0f)
                if (!out.open(rate) || !out.write(block, Mixer.BLOCK)) return false
                n += Mixer.BLOCK
                if (n % (rate / 2) == 0L) { val p = n.toDouble() / total; main.post { if (!gone() && state.what == DjPreviewState.What.PLAYING) set(state.copy(progress = p)) } }
            }
            // What is written is still to be heard.
            if (!gone()) { val left = out.waiting * 1000L / rate; out.rest(); Thread.sleep(left.coerceIn(0, 500)) }
            return true
        } finally {
            out.close()
            dj.stop()
        }
    }

    companion object {
        /** Seconds heard before the mix begins and after it is over. */
        const val BEFORE = 8.0
        const val AFTER = 8.0
        private const val WATCH_MS = 500L
    }
}

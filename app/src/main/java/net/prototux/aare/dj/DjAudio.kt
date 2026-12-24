package net.prototux.aare.dj

import android.os.Process
import android.os.SystemClock
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** The audio thread: turns [AutoDj], or [TwoDecks] while they are open, into sound, block by block, and takes orders between blocks. */
internal class DjAudio(private val output: DjOutput, private val rate: Int, drop: (Pcm) -> Unit = { it.close() }, private val died: () -> Unit) : Thread("myplay-dj") {
    /** How things stood a moment ago. */
    class Now(val position: Double, val speed: Double, val untilMix: Double, val mixing: Boolean, val progress: Double, val mixLeft: Double, val at: Long,
        /** The mix now running, or the next one. */
        val move: Move? = null, val beats: Int = 0, val fellBack: Int = 0, val tooLate: Int = 0,
        /** Seconds until the next song takes the lead, and at what sort of place; NaN when not known, or over. */
        val untilOver: Double = Double.NaN, val place: MixPlace? = null, val simple: Simple? = null)

    /** One deck a moment ago. */
    class DeckNow(val id: String?, val playing: Boolean, val waiting: Boolean, val position: Double, val speed: Double, val duration: Double, val loop: Int, val loopFrom: Double,
        val low: Float, val mid: Float, val high: Float, val filter: Float) { val going get() = playing || waiting }
    class DecksNow(val a: DeckNow, val b: DeckNow, val fader: Double, val sync: Boolean, val canSync: Boolean, val locked: Boolean, val louder: Side, val at: Long) {
        fun of(s: Side) = if (s == Side.A) a else b
    }

    private val mixer = Mixer(rate).apply { onDrop = drop }
    /** Finds the moves, which takes too long for this thread. */
    private val finder = Executors.newSingleThreadExecutor { r -> Thread(r, "myplay-dj-moves").apply { isDaemon = true; priority = MIN_PRIORITY + 1 } }
    private val dj: AutoDj = AutoDj(mixer).apply {
        onAsk = { ask ->
            try {
                finder.execute { if (wants(ask)) ask.find().let { t -> tell { it.answer(ask, t) } } }
            } catch (_: RejectedExecutionException) {
                // It is over.
            }
        }
    }
    private val decks = TwoDecks(mixer)
    private var two = false
    private val playing: Boolean get() = if (two) decks.playing else dj.playing
    /** Null while Auto DJ mixes. */
    @Volatile var decksNow: DecksNow? = null
        private set
    /** Called on the audio thread when an order to the decks has been carried out. */
    @Volatile var onDecks: () -> Unit = {}
    private val orders = ConcurrentLinkedQueue<(AutoDj) -> Unit>()
    private val lock = Object()
    @Volatile private var over = false
    @Volatile var now = Now(0.0, 1.0, Double.NaN, false, 0.0, 0.0, 0)
        private set

    /** Runs [order] on the audio thread before the next block. */
    fun tell(order: (AutoDj) -> Unit) {
        orders += order
        synchronized(lock) { lock.notifyAll() }
    }

    /** The decks go over to the hand. */
    fun openDecks() = tell { if (!two) { decks.open(it); two = true; look(); onDecks() } }

    /** ...and back. [given]: on the audio thread. */
    fun closeDecks(given: (TwoDecks.Given) -> Unit) = tell { if (two) { two = false; decksNow = null; given(decks.handOver(it)); look() } }

    /** An order to the two decks; nothing when they are not open. */
    fun tellDecks(order: (TwoDecks) -> Unit) = tell { if (two) { order(decks); look(); onDecks() } }

    /** Everything off, whoever mixes. */
    fun silence() = tell { if (two) { two = false; decksNow = null; decks.stop() }; it.stop() }

    fun quit() {
        over = true
        synchronized(lock) { lock.notifyAll() }
    }

    override fun run() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        val block = FloatArray(2 * Mixer.BLOCK)
        var tail = 0
        var count = 0
        while (!over) {
            while (true) (orders.poll() ?: break)(dj)
            if (playing) tail = TAIL
            if (tail == 0) {
                look()
                synchronized(lock) { if (orders.isEmpty() && !over) lock.wait(1000) }
                continue
            }
            // A few blocks more after a pause: the fade out, and what the limiter still holds.
            if (!playing && --tail == 0) { output.rest(); continue }
            if (two) decks.render(block, Mixer.BLOCK) else dj.render(block, Mixer.BLOCK)
            if (!output.open(rate) || !output.write(block, Mixer.BLOCK)) {
                // Once more with a new output (a route can take the old one away); then give up.
                if (!output.open(rate) || !output.write(block, Mixer.BLOCK)) { if (two) decks.hold() else dj.pause(); tail = 0; died() }
            }
            if (count++ % 5 == 0) look()
        }
        finder.shutdownNow()
        output.close()
        // Songs handed over in the last moment are dropped too.
        while (true) (orders.poll() ?: break)(dj)
        dj.stop()
    }

    private fun look() {
        val late = output.waiting.toDouble() / rate
        if (two) {
            fun of(s: Side) = decks.deck(s).let { d ->
                DeckNow(d.song?.id, d.playing, decks.waiting(s), (d.position - if (d.playing) late * d.speed else 0.0).coerceAtLeast(0.0), d.speed, d.duration, d.loopBeats, d.loopFrom,
                    decks.eq(s, Band.LOW), decks.eq(s, Band.MID), decks.eq(s, Band.HIGH), decks.filter(s))
            }
            decksNow = DecksNow(of(Side.A), of(Side.B), decks.fader, decks.sync, decks.canSync, decks.locked, decks.louder, SystemClock.elapsedRealtime())
            return
        }
        now = Now((dj.position - late * dj.speed).coerceAtLeast(0.0), dj.speed, dj.untilMix, dj.mixing, dj.progress, dj.mixLeft, SystemClock.elapsedRealtime(), dj.move, dj.plan?.beats ?: 0, dj.fellBack, dj.tooLate, dj.untilOver + late, dj.place, dj.simple)
    }

    private companion object { const val TAIL = 4 }
}

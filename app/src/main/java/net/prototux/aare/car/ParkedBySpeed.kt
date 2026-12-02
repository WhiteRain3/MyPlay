package net.prototux.aare.car

/**
 * SO-3 (the dispatcher: the owner's box may send no driving status): parked or not from the car's
 * own speed sensor (never the phone's GPS), for when the head unit never says whether it's moving.
 *
 * Parked once the car's speed has been under 1 km/h for [holdMs] (3 s); any speed at or above
 * that is moving at once. No speed from the car yet: null (unknown, which counts as moving).
 * Head units often send the speed only when it changes, so the last one stands until the next;
 * the caller asks [parked] again after [holdMs] to see a standing 0 become parked.
 */
class ParkedBySpeed(private val holdMs: Long = HOLD_MS) {
    private var zeroSince: Long? = null
    private var heard = false

    /** The car's speed in km/h at [now] (elapsed ms); null samples are ignored. */
    fun sample(kmh: Float?, now: Long) {
        if (kmh == null) return
        heard = true
        // The magnitude: some head units send a negative speed in reverse, which is moving too.
        if (kotlin.math.abs(kmh) < STILL_KMH) { if (zeroSince == null) zeroSince = now } else zeroSince = null
    }

    /** True parked, false moving, null not known (no speed from the car yet). */
    fun parked(now: Long): Boolean? {
        if (!heard) return null
        val since = zeroSince ?: return false
        return now - since >= holdMs
    }

    companion object {
        const val HOLD_MS = 3_000L
        const val STILL_KMH = 1f
    }
}

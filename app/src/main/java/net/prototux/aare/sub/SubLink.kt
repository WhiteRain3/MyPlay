package net.prototux.aare.sub

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.audisub.controller.api.ISubControl
import com.audisub.controller.api.ISubStateCallback
import net.prototux.aare.DiagLog
import java.security.MessageDigest
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * SB-1: MyPlay's side of AudiSub's control API, for one car session: [start] when the car
 * connects, [stop] when it goes. While started it holds AudiSub's Bluetooth link (retainLink), so
 * the sub is reachable; nothing is held, bound or done otherwise (the owner: battery matters).
 *
 * - Only AudiSub signed with its release key ([AUDISUB_CERT_SHA256], exactly one signer) is bound;
 *   AudiSub missing, older than its API, or signed otherwise: nothing shows and nothing is retried
 *   (one log line).
 * - Every call runs on one background thread (AudiSub answers on its main thread); turns of the
 *   knob are joined into one adjustBass.
 * - State comes only from AudiSub's callback (never polled) and reaches [onState] on the main
 *   thread; null: no sub to show.
 */
class SubLink(
    context: Context,
    private val onState: (SubState?) -> Unit,
) : SubControls {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val io: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "audisub").apply { isDaemon = true } }
    /** Ours, kept for retainLink/releaseLink; AudiSub lets go by itself if MyPlay dies. */
    private val token = Binder()
    @Volatile private var control: ISubControl? = null
    @Volatile private var started = false
    private var bound = false

    private val callback = object : ISubStateCallback.Stub() {
        override fun onState(state: Bundle?) {
            val s = state?.let { runCatching { SubState.from(it) }.getOrNull() } ?: return
            main.post { if (started && control != null) onState(s) }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val c = service?.let { ISubControl.Stub.asInterface(it) } ?: return
            if (!started) return
            // The Reviewer: Android binds again by itself after AudiSub restarts or is updated; check
            // the signer again each time, so a different app under AudiSub's name is never held.
            refusal(app.packageManager)?.let { why ->
                DiagLog.add("sub: AudiSub not used: ${why.words}")
                unbind()
                return
            }
            io.execute {
                val ok = runCatching {
                    val v = c.apiVersion
                    if (v < API_VERSION) { DiagLog.add("sub: AudiSub's control API is version $v, MyPlay needs $API_VERSION"); false }
                    else { c.registerCallback(callback); c.retainLink(token); true }
                }.onFailure { DiagLog.add("sub: AudiSub refused MyPlay (${it.javaClass.simpleName})") }.getOrDefault(false)
                main.post {
                    // Stopped meanwhile (the queue is shut): let go from a thread of its own.
                    if (!started) { if (ok) Thread { release(c) }.start(); return@post }
                    if (ok) { control = c; DiagLog.add("sub: AudiSub connected, holding the link") }
                    else unbind()
                }
            }
        }

        // AudiSub died or was updated: Android binds again by itself (onServiceConnected).
        override fun onServiceDisconnected(name: ComponentName?) {
            control = null
            onState(null)
        }

        // An AudiSub without the API answers the bind with nothing.
        override fun onNullBinding(name: ComponentName?) {
            DiagLog.add("sub: AudiSub has no control API (older than 1.3.0)")
            unbind()
        }
    }

    /** The car connected: bind AudiSub if it is there and is the real one. Main thread. */
    fun start() {
        if (started) return
        started = true
        when (val why = refusal(app.packageManager)) {
            null -> {}
            Absent.NOT_INSTALLED -> return // the usual case for most owners: say nothing
            else -> { DiagLog.add("sub: AudiSub not used: ${why.words}"); return }
        }
        val intent = Intent(BIND_ACTION).setClassName(AUDISUB_PACKAGE, SERVICE_CLASS)
        bound = runCatching { app.bindService(intent, connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) { DiagLog.add("sub: AudiSub has no control API (bind refused)"); runCatching { app.unbindService(connection) } }
    }

    /** The car went: let go of the link and unbind. Main thread. */
    fun stop() {
        if (!started) return
        started = false
        val c = control
        control = null
        if (c != null) io.execute { release(c) }
        // After the release: the unbind goes on the same queue, so AudiSub hears releaseLink first.
        io.execute { main.post { unbind() } }
        io.shutdown()
        onState(null)
    }

    private fun release(c: ISubControl) {
        runCatching { c.unregisterCallback(callback) }
        runCatching { c.releaseLink(token) }
    }

    private fun unbind() {
        if (!bound) return
        bound = false
        runCatching { app.unbindService(connection) }
    }

    @Volatile override var lastCommandAtMs = 0L
        private set

    private fun call(done: (SubResult) -> Unit, what: (ISubControl) -> Int) {
        val c = control ?: run { done(SubResult.FAILED); return }
        lastCommandAtMs = android.os.SystemClock.uptimeMillis()
        runCatching {
            io.execute {
                val r = runCatching { SubResult.of(what(c)) }.getOrDefault(SubResult.FAILED)
                main.post { done(r) }
            }
        }.onFailure { done(SubResult.FAILED) }
    }

    override fun setSub(on: Boolean, done: (SubResult) -> Unit) = call(done) { it.setSub(on) }
    override fun setBypass(on: Boolean, done: (SubResult) -> Unit) = call(done) { it.setBypass(on) }
    override fun applyPreset(index: Int, done: (SubResult) -> Unit) = call(done) { it.applyPreset(index) }
    override fun reconnect(done: (SubResult) -> Unit) = call(done) { it.reconnect() }

    /** Turns not yet sent; a queued send takes them all at once. */
    private val pendingBass = BassJoiner()

    override fun nudgeBass(delta: Int, done: (SubResult) -> Unit) {
        if (!pendingBass.add(delta)) return // a send is already queued: it takes this delta too
        call(done) { c -> pendingBass.take().let { if (it == 0) SubResult.OK.code else c.adjustBass(it) } }
    }

    /** SB-1: knob turns joined while a send waits for the background thread (pure, tested). */
    internal class BassJoiner {
        private val sum = AtomicInteger(0)
        private val queued = AtomicInteger(0)
        /** Adds [delta]; true when the caller must queue a send (none queued yet). */
        fun add(delta: Int): Boolean { sum.addAndGet(delta); return queued.compareAndSet(0, 1) }
        /** The joined delta, for the queued send; later turns queue a new one. */
        fun take(): Int { queued.set(0); return sum.getAndSet(0) }
    }

    enum class Absent(val words: String) {
        NOT_INSTALLED("not installed"),
        WRONG_SIGNER("signed with another key"),
    }

    companion object {
        const val API_VERSION = 1
        const val AUDISUB_PACKAGE = "com.audisub.controller"
        const val SERVICE_CLASS = "com.audisub.controller.api.SubApiService"
        const val BIND_ACTION = "com.audisub.controller.api.BIND"
        /** AudiSub's release certificate (CN=AudiSub Controller), checked by the Reviewer on its v1.2.0 APK. */
        const val AUDISUB_CERT_SHA256 = "f4961c222bbab5b7521d0ba4e6e1165722ae2753ec8ffbe762829addc12cfb5a"

        /** Why AudiSub may not be bound, or null when it may: installed, and signed by exactly its one key. */
        fun refusal(pm: PackageManager): Absent? {
            val info = runCatching { packageInfo(pm) }.getOrNull() ?: return Absent.NOT_INSTALLED
            return if (pinned(signers(info))) null else Absent.WRONG_SIGNER
        }

        /** Exactly one signer, and it is AudiSub's. */
        fun pinned(signers: List<String>): Boolean = signers.size == 1 && signers[0].equals(AUDISUB_CERT_SHA256, ignoreCase = true)

        @Suppress("DEPRECATION")
        private fun packageInfo(pm: PackageManager): PackageInfo =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pm.getPackageInfo(AUDISUB_PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES)
            else pm.getPackageInfo(AUDISUB_PACKAGE, PackageManager.GET_SIGNATURES)

        /** SHA-256 of each certificate the package is signed with now (a rotated key: the current one). */
        @Suppress("DEPRECATION")
        private fun signers(info: PackageInfo): List<String> {
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val s = info.signingInfo ?: return emptyList()
                if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory?.takeLast(1)?.toTypedArray()
            } else info.signatures
            return sigs.orEmpty().map { sig -> MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }
        }
    }
}

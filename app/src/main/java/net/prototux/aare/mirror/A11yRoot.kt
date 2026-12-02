package net.prototux.aare.mirror

import android.content.ComponentName
import android.content.Context
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * KF-2 (the dispatcher): on a rooted phone, turn MyPlay's accessibility service on with root, so
 * the owner needn't dig through Android's Accessibility settings. Only ever on the owner's tap of
 * the button that says what it does (the phone app's card); never on its own. It adds MyPlay's
 * service to the list of enabled services, keeping every other entry, and turns accessibility on.
 * Without root (or if su says no) the caller opens the Accessibility settings instead.
 */
object A11yRoot {
    private const val TAG = "AareA11yRoot"
    private const val KEY_SERVICES = "enabled_accessibility_services"
    private const val KEY_ENABLED = "accessibility_enabled"
    private const val SU_WAIT_S = 20L

    sealed interface Outcome {
        /** The service is in the list now (or already was). */
        data object On : Outcome
        /** su refused, wasn't there, or the list didn't take: open the settings instead. */
        data class Failed(val why: String) : Outcome
    }

    /** MyPlay's service as Android writes it in the list. */
    fun component(context: Context): String = ComponentName(context, MirrorTouchService::class.java).flattenToString()

    /**
     * The list with [component] added, every other entry kept in order. Entries are ':'-separated;
     * "pkg/.Cls" is the short form of "pkg/pkg.Cls", so either counts as already there. Pure.
     */
    internal fun merged(existing: String?, component: String): String {
        val entries = existing.orEmpty().trim().takeUnless { it == "null" }.orEmpty()
            .split(':').map(String::trim).filter(String::isNotEmpty)
        val want = expand(component)
        return if (entries.any { expand(it) == want }) entries.joinToString(":") else (entries + component).joinToString(":")
    }

    /** Whether [list] holds [component] (either form). Pure. */
    internal fun holds(list: String?, component: String): Boolean =
        list.orEmpty().split(':').any { it.isNotBlank() && expand(it.trim()) == expand(component) }

    private fun expand(c: String): String {
        val slash = c.indexOf('/')
        if (slash < 0) return c
        val pkg = c.substring(0, slash)
        val cls = c.substring(slash + 1)
        return if (cls.startsWith(".")) "$pkg/$pkg$cls" else c
    }

    /**
     * Only plain component names go into the shell: letters, digits, '.', '_', '$', '/', ':'.
     * Anything else (a quote, a space) and we don't write the list. Pure.
     */
    internal fun shellSafe(value: String): Boolean =
        value.isNotEmpty() && value.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "._\$/:" }

    /** The one su command that writes the list and turns accessibility on. Pure. */
    internal fun putCommand(list: String): String =
        "settings put secure $KEY_SERVICES '$list' && settings put secure $KEY_ENABLED 1"

    /** Turn the service on with root. Blocking (su can wait for the owner's grant): call off the main thread. */
    fun enable(context: Context): Outcome {
        val me = component(context)
        val before = su("settings get secure $KEY_SERVICES") ?: return Outcome.Failed("su refused or not installed")
        if (before.exit != 0) return Outcome.Failed("su exit ${before.exit}")
        val list = merged(lastLine(before.out), me)
        if (!shellSafe(list)) return Outcome.Failed("the list has an entry MyPlay won't pass to the shell")
        val put = su(putCommand(list)) ?: return Outcome.Failed("su refused")
        if (put.exit != 0) return Outcome.Failed("settings put exit ${put.exit}")
        val after = su("settings get secure $KEY_SERVICES")
        return if (after != null && holds(lastLine(after.out), me)) Outcome.On else Outcome.Failed("the list didn't take")
    }

    /** The value `settings get` printed: its last non-blank line (stdout only). Pure. */
    internal fun lastLine(out: String): String = out.lines().lastOrNull { it.isNotBlank() }?.trim().orEmpty()

    private class Ran(val exit: Int, val out: String)

    private fun su(cmd: String): Ran? = runCatching {
        // The Reviewer's low 2: stdout only, so a notice su prints on stderr never becomes a list entry.
        val p = ProcessBuilder("su", "-c", cmd).start()
        val out = StringBuilder()
        val reader = Thread { runCatching { p.inputStream.bufferedReader().forEachLine { out.appendLine(it) } } }
            .apply { isDaemon = true }.also { it.start() }
        Thread { runCatching { p.errorStream.bufferedReader().forEachLine { Log.d(TAG, "su: $it") } } }
            .apply { isDaemon = true }.start()
        if (!p.waitFor(SU_WAIT_S, TimeUnit.SECONDS)) { p.destroy(); return@runCatching null }
        reader.join(500)
        Ran(p.exitValue(), out.toString().trim())
    }.onFailure { Log.w(TAG, "su", it) }.getOrNull()
}

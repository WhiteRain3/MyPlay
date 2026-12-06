package net.prototux.aare.ui.car

import kotlinx.coroutines.launch
import net.prototux.aare.car.myplayHostedSeekSeconds
import android.graphics.SurfaceTexture
import android.view.KeyEvent
import net.prototux.aare.car.KnobRoute
import net.prototux.aare.car.myplayMirrorTurns
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import net.prototux.aare.R
import net.prototux.aare.host.CarRuntime
import net.prototux.aare.launch.AppLauncher
import net.prototux.aare.media.Placeholder

/**
 * Hosts an ordinary phone app on the car screen (NewPipe, an emulator, a browser app…). A
 * [TextureView] gives its surface to the privileged [AppLauncher], which puts a virtual display
 * there, launches [packageName] on it, and receives the car's touches we forward.
 *
 * Not an Android Auto app, so its picture shows only while parked (SO-1: its sound carries on). The
 * privileged core is device-tested; here it just wires the surface, touches and lifecycle.
 */
@Composable
internal fun StandaloneAppScreen(runtime: CarRuntime, driving: Boolean, packageName: String, modifier: Modifier) {
    val context = LocalContext.current
    // VA-8: the app kept from before, if it is this one (it carries on), else a new one.
    // SO-2: the sound-only app's own screen opened while still moving stays sound-only (no 2-minute drop after).
    val hosted = remember(packageName) { runtime.hostedApps.take(packageName, keepSoundOnly = runtime.ui.soundOnly == packageName && driving) }
    val launcher = hosted.launcher
    var started by remember(packageName) { mutableStateOf(hosted.started) }
    // SO-1 (the owner): driving no longer pauses the app; its picture goes (below), its sound carries on.
    // SO-2: sound-only ends when another app replaced it, or once this one's picture can show (parked).
    LaunchedEffect(packageName, driving) {
        val soundOnly = runtime.ui.soundOnly
        if (soundOnly != null && (soundOnly != packageName || !driving)) {
            runtime.ui.soundOnly = null
            if (soundOnly == packageName) runtime.hostedApps.soundOnly = false
        }
    }

    DisposableEffect(packageName) {
        // Hardware / head-unit Back goes to the launched app.
        val quickBacks = net.prototux.aare.car.QuickBacks()
        val back: () -> Boolean = back@{
            val t = android.os.SystemClock.uptimeMillis()
            // MyPlay (G1-3): Back three times quickly leaves the app, whatever the buttons do.
            if (quickBacks.press(t)) { runtime.actions.goHome(); return@back true }
            launcher.key(t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
            launcher.key(t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)
            launcher.connected
        }
        runtime.screenBack = back
        onDispose {
            if (runtime.screenBack === back) runtime.screenBack = null
            runtime.hostedApps.leave(hosted)
            // VA-12: a link still waiting (driving) goes with the screen; it never opens later on its own.
            if (runtime.ui.videoLink?.packageName == packageName) runtime.ui.videoLink = null
        }
    }

    // VA-5: a video link for this app ("Play on car", "Open on car") opens in it once it runs.
    // VA-9: only parked: while driving it waits (a kept app runs even then), so nothing starts playing.
    val link = runtime.ui.videoLink
    LaunchedEffect(link, started, driving) {
        if (link != null && link.packageName == packageName && link.link == null) { runtime.ui.videoLink = null; return@LaunchedEffect }
        // VA-12: not parked within the wait: the link is dropped, and the car says so.
        fun drop() {
            if (runtime.ui.videoLink !== link) return
            runtime.ui.videoLink = null
            runtime.notice(context.getString(R.string.myplay_play_on_car), context.getString(R.string.myplay_play_on_car_dropped))
        }
        if (link != null && link.packageName == packageName && VideoLinkGate.expired(link, android.os.SystemClock.elapsedRealtime())) { drop(); return@LaunchedEffect }
        if (link != null && link.packageName == packageName && driving && link.atMs > 0) {
            kotlinx.coroutines.delay(VideoLinkGate.leftMs(link, android.os.SystemClock.elapsedRealtime()))
            drop()
            return@LaunchedEffect
        }
        if (!VideoLinkGate.opensNow(link, packageName, started, driving)) return@LaunchedEffect
        val uri = link?.link ?: return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { launcher.open(packageName, uri) }
        if (runtime.ui.videoLink === link) runtime.ui.videoLink = null
    }

    // VA-17: how the start went, said on the car (never a silent fallback to something else).
    var attempted by remember(packageName) { mutableStateOf(false) }
    var problem by remember(packageName) { mutableStateOf<net.prototux.aare.launch.LaunchStatus.Problem?>(null) }
    var problemDetail by remember(packageName) { mutableStateOf<String?>(null) }
    LaunchedEffect(attempted) {
        if (!attempted) return@LaunchedEffect
        // The host checks where the app landed a moment after launching it.
        repeat(STATUS_POLLS) {
            val status = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { launcher.status() }
            problem = net.prototux.aare.launch.LaunchStatus.problem(status)
            problemDetail = net.prototux.aare.launch.LaunchStatus.detail(status)
            if (problem != null || status == net.prototux.aare.launch.LaunchStatus.ON_CAR) {
                net.prototux.aare.DiagLog.add("phone app on the car: ${status ?: "?"}")
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(STATUS_POLL_MS)
        }
    }
    // KF-1, LR-1: our own focus in the app, when MyPlay's accessibility service can read it.
    val knobScope = androidx.compose.runtime.rememberCoroutineScope()
    val knob = remember(packageName) {
        HostedKnob(
            read = { w, h -> net.prototux.aare.mirror.HostedA11y.places(hosted.displayId, w, h) },
            inputFocus = { net.prototux.aare.mirror.HostedA11y.inputFocus(hosted.displayId) },
            serviceOn = { net.prototux.aare.mirror.MirrorTouchService.instance != null },
            displayId = { hosted.displayId },
            sendKey = { code ->
                val t = android.os.SystemClock.uptimeMillis()
                launcher.key(t, KeyEvent.ACTION_DOWN, code)
                launcher.key(t, KeyEvent.ACTION_UP, code)
            },
            tap = { x, y ->
                val t = android.os.SystemClock.uptimeMillis()
                launcher.touch(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
                launcher.touch(t, t + TAP_MS, MotionEvent.ACTION_UP, x, y, 0)
            },
        )
    }
    // KP-1: while the app plays video, the knob is its player (its media session), ahead of the walker.
    val player = remember(packageName) {
        val videoApp = runCatching {
            context.packageManager.getApplicationInfo(packageName, 0).category == android.content.pm.ApplicationInfo.CATEGORY_VIDEO
        }.getOrDefault(false)
        HostedPlayer(
            packageName, knob,
            playPause = { runtime.media.playPause(packageName) },
            seekBy = { runtime.media.seekBy(packageName, it) },
            seekStepMs = { runtime.settings.myplayHostedSeekSeconds * 1_000L },
            wakeTap = {
                val t = android.os.SystemClock.uptimeMillis()
                val (x, y) = net.prototux.aare.car.PlayerKnob.wakePoint(knob.displayW, knob.displayH)
                launcher.touch(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
                launcher.touch(t, t + TAP_MS, MotionEvent.ACTION_UP, x, y, 0)
            },
            videoApp = videoApp,
        )
    }
    val sessions by runtime.media.sessions.collectAsState()
    LaunchedEffect(player, sessions) { player.sessionChanged(sessions.firstOrNull { it.packageName == packageName }) }
    LaunchedEffect(player, started, driving) { if (started && !driving) player.run() }
    // KF-1: a button given "Search in the app" (the knob's hold, say) jumps our focus to search.
    DisposableEffect(knob) {
        val search: () -> Boolean = { knob.searchJump() }
        runtime.hostedSearch = search
        onDispose { if (runtime.hostedSearch === search) runtime.hostedSearch = null }
    }
    // Only while the picture shows (parked): moving, nothing is read and the letter ring closes.
    LaunchedEffect(knob, started, driving) {
        knob.parked = !driving // KF-1 low 3: a click's late ring never opens once driving
        if (driving) { knob.close(); return@LaunchedEffect }
        if (!started) return@LaunchedEffect
        // KF-2: once per app, a moment after it's up, log whether accessibility sees it (counts only).
        if (!knob.censusLogged) {
            knob.censusLogged = true
            knobScope.launch {
                kotlinx.coroutines.delay(CENSUS_AFTER_MS)
                // The Reviewer's low 1: only while parked; driven off meanwhile, try again next time parked.
                if (!knob.parked) { knob.censusLogged = false; return@launch }
                val line = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    net.prototux.aare.mirror.HostedA11y.censusLine(hosted.displayId)
                }
                net.prototux.aare.DiagLog.add(line)
            }
        }
        knob.run()
    }
    var a11yHint by remember(packageName) { mutableStateOf(false) }
    LaunchedEffect(packageName, started, driving) {
        if (!started || driving) return@LaunchedEffect
        // After the knob's own hint (HA-1), not over it.
        kotlinx.coroutines.delay(HINT_MS + HINT_FADE_MS)
        if (!KnobRoute.hint(net.prototux.aare.mirror.MirrorTouchService.instance != null, runtime.ui.hostedA11yHintShown)) return@LaunchedEffect
        runtime.ui.hostedA11yHintShown = true
        a11yHint = true
        kotlinx.coroutines.delay(A11Y_HINT_MS)
        a11yHint = false
    }
    val appLabel = runtime.ui.apps.firstOrNull { it.packageName == packageName }?.label ?: packageName

    Box(modifier.background(Color.Black)) {
        if (!driving) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                knob.displayW = w; knob.displayH = h // KF-1: the display is made at this size
                                val surface = Surface(st)
                                // connect() blocks (binds Shizuku / spawns su), so do it off the main thread.
                                Thread {
                                    if (hosted.started) {
                                        // VA-8: the kept display gets the new surface; the app carries on.
                                        launcher.resize(surface, w, h, runtime.densityDpi)
                                        started = true
                                    } else if (launcher.connect()) {
                                        val id = launcher.start(
                                            surface, w, h, runtime.densityDpi, packageName,
                                            runtime.settings.standaloneKeepScreenAwake,
                                        )
                                        hosted.displayId = id
                                        started = id >= 0
                                    }
                                    attempted = true // VA-17
                                }.apply { isDaemon = true }.start()
                            }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                                knob.displayW = w; knob.displayH = h
                                launcher.resize(Surface(st), w, h, runtime.densityDpi)
                            }
                            // VA-8: hidden while driving: the display keeps the app, with no surface.
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { launcher.detach(); return true }
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            // Forward the car's touches to the launched app's display (single pointer for now).
            Box(Modifier.fillMaxSize().pointerInput(packageName) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val t0 = down.uptimeMillis
                    launcher.touch(t0, t0, MotionEvent.ACTION_DOWN, down.position.x, down.position.y, 0)
                    down.consume()
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.pressed) {
                            launcher.touch(t0, change.uptimeMillis, MotionEvent.ACTION_MOVE, change.position.x, change.position.y, 0)
                        } else {
                            launcher.touch(t0, change.uptimeMillis, MotionEvent.ACTION_UP, change.position.x, change.position.y, 0)
                            change.consume()
                            break
                        }
                        change.consume()
                    }
                }
            })
            // KF-1: our ring round the car focus (only with the accessibility service on).
            HostedFocusRing(knob)
            // MyPlay (G1): the knob and the pad go into the app as keys; KF-1: or move our own focus.
            val turn = net.prototux.aare.car.MirroredKeys.turnFor(runtime.settings.myplayMirrorTurns, packageName)
            MirroredKeyStop(
                turn,
                send = { action, code -> launcher.key(android.os.SystemClock.uptimeMillis(), action, code) },
                takeRing = started && knob.writer == null,
                // HA-1: the knob hint once a session, not each time an app opens.
                hintOnce = { if (runtime.ui.mirrorHintShown) false else { runtime.ui.mirrorHintShown = true; true } },
                intercept = { code, shift, down, t ->
                    player.intercept(knobScope, code, shift, down, t) { knob.intercept(knobScope, code, shift, down, t, turn) }
                },
            )
            // KP-1: the player line (position, play or pause, what a turn does) while the knob plays the video.
            HostedPlayerOverlay(player, runtime.settings.myplayHostedSeekSeconds, Modifier.align(Alignment.BottomCenter))
            if (a11yHint) HostedA11yHint(Modifier.align(Alignment.BottomCenter))
            // LR-1: typing into the app's text field (inside the parked picture only).
            HostedTextInput(knob)
            // A quiet reminder that this isn't an Android Auto app; VA-7: only for a few seconds, as it covers the video's top.
            var banner by remember(packageName) { mutableStateOf(true) }
            LaunchedEffect(packageName, started) { if (started) { kotlinx.coroutines.delay(BANNER_MS); banner = false } }
            if (banner) Text(
                stringResource(R.string.standalone_not_native),
                style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 12.dp, vertical = 3.dp),
            )
            val trouble = problem
            if (trouble != null) Placeholder(LaunchProblemText.of(context, trouble, appLabel, problemDetail), loading = false, icon = Icons.Rounded.ErrorOutline)
            else if (!started) Placeholder(stringResource(R.string.standalone_starting), loading = true)
        } else {
            Placeholder(stringResource(R.string.myplay_sound_only_driving), loading = false, icon = Icons.Rounded.PauseCircle)
        }
    }
}

/** KF-1: how long the accessibility hint stays; the length of a tap we send when a click is refused. */
internal const val A11Y_HINT_MS = 4_000L
private const val TAP_MS = 50L

/** VA-7: how long the "not an Android Auto app" line stays over a hosted app once it runs. */
internal const val BANNER_MS = 3_000L

/** VA-5, VA-9: when a waiting video link opens in the hosted app: its own, a link to open, the app running, and parked. */
internal object VideoLinkGate {
    /** VA-12: a link that waited longer than [CarVideo.WAIT_MS] is dropped. */
    fun expired(link: net.prototux.aare.host.CarVideo.Link, nowMs: Long): Boolean =
        link.atMs > 0 && nowMs - link.atMs > net.prototux.aare.host.CarVideo.WAIT_MS

    /** VA-12: how much longer [link] may wait at [nowMs] (just past the limit, so [expired] holds then). */
    fun leftMs(link: net.prototux.aare.host.CarVideo.Link, nowMs: Long): Long =
        (link.atMs + net.prototux.aare.host.CarVideo.WAIT_MS + 1 - nowMs).coerceAtLeast(0)

    fun opensNow(link: net.prototux.aare.host.CarVideo.Link?, packageName: String, started: Boolean, driving: Boolean): Boolean =
        link != null && link.packageName == packageName && link.link != null && started && !driving
}

/** VA-17: how often, and how many times, the car asks how the start went. */
private const val STATUS_POLL_MS = 500L
/** KF-2: how long after the app is up to log what accessibility sees of it (its first page drawn). */
private const val CENSUS_AFTER_MS = 2_000L
private const val STATUS_POLLS = 8

/** VA-17: the car's words for a start that went wrong ([net.prototux.aare.launch.LaunchStatus]). */
internal object LaunchProblemText {
    /** VA-20: always with how it was tried and the concrete error ([detail]: "root: su denied…"). */
    fun of(context: android.content.Context, problem: net.prototux.aare.launch.LaunchStatus.Problem, app: String, detail: String?): String = context.getString(
        when (problem) {
            net.prototux.aare.launch.LaunchStatus.Problem.NEEDS_ROOT, net.prototux.aare.launch.LaunchStatus.Problem.NOT_CONNECTED -> R.string.myplay_hosted_no_root
            net.prototux.aare.launch.LaunchStatus.Problem.NO_DISPLAY -> R.string.myplay_hosted_no_display
            net.prototux.aare.launch.LaunchStatus.Problem.LAUNCH_FAILED -> R.string.myplay_hosted_launch_failed
            net.prototux.aare.launch.LaunchStatus.Problem.ON_PHONE -> R.string.myplay_hosted_on_phone
        },
        app,
        detail ?: context.getString(R.string.myplay_hosted_no_detail),
    )
}

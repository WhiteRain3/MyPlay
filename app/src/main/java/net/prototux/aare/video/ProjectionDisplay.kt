package net.prototux.aare.video

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.ImageReader
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import net.prototux.aare.DiagLog
import net.prototux.aare.ui.car.CarFocusVisibility

/**
 * The car screen, rendered on the phone.
 *
 * A private virtual display (no MediaProjection needed: it only shows our own windows) draws
 * into the encoder's input surface. A [Presentation] on that display hosts the Compose UI,
 * and touches from the head unit are dispatched straight into its window.
 */
class ProjectionDisplay(
    private val context: Context,
    val width: Int,
    val height: Int,
    val densityDpi: Int,
    surface: Surface,
    private val content: @Composable () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val display: VirtualDisplay
    private var presentation: CarPresentation? = null
    private var stopFrameStats: (() -> Unit)? = null
    /** The surface the display draws into when no screenshot is being taken (the encoder's). */
    private val lock = Any()
    private var target: Surface? = surface
    /** MyPlay (car screenshot): the reader the display draws into for one frame, while a screenshot is taken. */
    private var capturing: ImageReader? = null

    init {
        val dm = context.getSystemService(DisplayManager::class.java)
        display = dm.createVirtualDisplay(
            "AARE car", width, height, densityDpi, surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        )
    }

    /** Must be called on the main thread. */
    fun show() {
        val p = CarPresentation(context, display.display, content)
        p.show()
        presentation = p
        // MyPlay (smoothness): the frames' times for the drive's log line (counted only with the debug setting on).
        stopFrameStats = p.window?.let(FrameStats::watch)
    }

    /** Swaps the target surface (e.g. after the encoder restarted). */
    fun setSurface(surface: Surface?) {
        synchronized(lock) {
            target = surface
            // A screenshot under way puts it back when its frame is in.
            if (capturing == null) display.surface = surface
        }
    }

    /**
     * MyPlay (car screenshot): the next frame the car would get, as the car gets it (the whole
     * display composed, the hosted maps app's surface included), at its real size, cropped to
     * [crop] (the car's visible area). Main thread; [onFrame] runs on the main thread, with null
     * when no frame came within [timeoutMs] or one is already being taken.
     *
     * The display draws that one frame into an [ImageReader] instead of the encoder, then goes back
     * to the encoder and is redrawn, so the car misses a single frame and nothing else changes.
     */
    fun capture(crop: Rect?, timeoutMs: Long = CAPTURE_TIMEOUT_MS, onFrame: (Bitmap?) -> Unit) {
        val reader = runCatching { ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2) }.getOrNull()
            ?: return onFrame(null)
        synchronized(lock) {
            if (capturing != null) { reader.close(); return onFrame(null) }
            capturing = reader
            display.surface = reader.surface
        }
        var done = false
        val timeout = Runnable { finish(reader, null, onFrame).also { done = true } }
        reader.setOnImageAvailableListener({ r ->
            if (done) return@setOnImageAvailableListener
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            val bitmap = runCatching { image.use { CarFrame.toBitmap(it, crop) } }.getOrNull()
            done = true
            main.removeCallbacks(timeout)
            finish(reader, bitmap, onFrame)
        }, main)
        main.postDelayed(timeout, timeoutMs)
        // A still screen draws nothing new by itself.
        presentation?.window?.decorView?.invalidate()
    }

    /** Back to the encoder (or the surface set meanwhile), and a fresh frame for it. Main thread. */
    private fun finish(reader: ImageReader, bitmap: Bitmap?, onFrame: (Bitmap?) -> Unit) {
        synchronized(lock) {
            if (capturing === reader) capturing = null
            // The display may be released meanwhile (the car went away).
            runCatching { display.surface = target }
        }
        reader.setOnImageAvailableListener(null, null)
        runCatching { reader.close() }
        presentation?.window?.decorView?.invalidate()
        onFrame(bitmap)
    }

    /** Forces a redraw of the presentation window so a new buffer is produced for the encoder. */
    fun invalidate() {
        main.post {
            presentation?.window?.decorView?.invalidate()
        }
    }

    fun dispatchTouch(event: MotionEvent) {
        main.post { dispatchTouchNow(event) }
    }

    /** [dispatchTouch] on the main thread already (BO-1: the session's gate has just looked at it). */
    fun dispatchTouchNow(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) CarFocusVisibility.keyInput = false
        presentation?.window?.decorView?.dispatchTouchEvent(event)
        event.recycle()
    }

    fun dispatchKey(event: KeyEvent) {
        main.post { dispatchKeyNow(event) }
    }

    /**
     * Moves the car screen's focus with the D-pad key [keyCode], a press and a release (main
     * thread). True when it moved, or when this key took the screen out of touch mode.
     */
    fun moveFocus(keyCode: Int): Boolean {
        val t = SystemClock.uptimeMillis()
        val moved = dispatchKeyNow(KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0))
        dispatchKeyNow(KeyEvent(t, t, KeyEvent.ACTION_UP, keyCode, 0))
        return moved
    }

    /** Main thread. True when the car screen used the key (or the key took it out of touch mode). */
    private fun dispatchKeyNow(event: KeyEvent): Boolean {
        val decor = presentation?.window?.decorView ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && isCarNavigationKey(event.keyCode)) CarFocusVisibility.keyInput = true
        if (!firstKeyLogged && event.action == KeyEvent.ACTION_DOWN) {
            firstKeyLogged = true
            DiagLog.add("car keys: first key since connecting: ${KeyEvent.keyCodeToString(event.keyCode)}, touch mode ${decor.isInTouchMode}")
        }
        return dispatchCarKey(object : CarKeyWindow {
            override val inTouchMode get() = decor.isInTouchMode
            override fun leaveTouchMode() { decor.requestFocusFromTouch() }
            override fun dispatch(event: KeyEvent) = decor.dispatchKeyEvent(event)
        }, event)
    }

    /** FP-1: the first key since this display was made is logged once (it was being lost). */
    private var firstKeyLogged = false

    /**
     * Runs the car screen's enabled Compose BackHandler, if it has one (main thread). False when
     * none is enabled, for the caller's own Back handling.
     */
    fun back(): Boolean {
        val d = presentation?.onBackPressedDispatcher ?: return false
        // Never let the dispatcher fall back to its default: that would dismiss the Presentation.
        if (!d.hasEnabledCallbacks()) return false
        d.onBackPressed()
        return true
    }

    fun release() {
        main.post {
            stopFrameStats?.invoke()
            stopFrameStats = null
            presentation?.dismissSafely()
            presentation = null
            display.release()
        }
    }

    private companion object {
        /** How long a screenshot waits for its frame (CS-1: the encoder gets nothing meanwhile, so short); the display normally gives one within a frame or two, as the capture forces a redraw. */
        const val CAPTURE_TIMEOUT_MS = 200L
    }

    private class CarPresentation(
        outer: Context,
        display: Display,
        private val content: @Composable () -> Unit,
    ) : Presentation(outer, display), LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner,
        OnBackPressedDispatcherOwner {

        private val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
        override val viewModelStore: ViewModelStore get() = store
        override val onBackPressedDispatcher = OnBackPressedDispatcher { super.onBackPressed() }

        override fun onCreate(savedInstanceState: Bundle?) {
            savedState.performRestore(savedInstanceState)
            super.onCreate(savedInstanceState)
            registry.currentState = Lifecycle.State.CREATED
            window?.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            val view = ComposeView(context).apply { setContent(content) }
            val decor: View = window!!.decorView
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
            decor.setViewTreeOnBackPressedDispatcherOwner(this)
            setContentView(view)
        }

        override fun onStart() {
            super.onStart()
            registry.currentState = Lifecycle.State.RESUMED
        }

        override fun onStop() {
            registry.currentState = Lifecycle.State.CREATED
            super.onStop()
        }

        fun dismissSafely() {
            runCatching { dismiss() }
            registry.currentState = Lifecycle.State.DESTROYED
            store.clear()
        }
    }
}

package net.prototux.aare.host

import net.prototux.aare.ui.car.myplay.myplayDial
import net.prototux.aare.ui.car.myplay.myplayTripTime
import net.prototux.aare.dj.djHome
import net.prototux.aare.lyrics.myplayLyricsHome
import net.prototux.aare.sub.myplaySubIndicator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.location.Location
import net.prototux.aare.car.myplayDriveWarnings
import net.prototux.aare.car.myplayLimitPulse
import net.prototux.aare.car.myplayPlaces
import net.prototux.aare.car.myplaySpeedSource
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.drawWithContent
import androidx.car.app.CarContext
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.navigation.model.Trip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.prototux.aare.DiagLog
import net.prototux.aare.car.myplayHomeAddress
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.host.templates.myplayDebugMapAreas
import net.prototux.aare.ui.theme.MapColourFilter
import net.prototux.aare.ui.theme.myplayMapFilter
import net.prototux.aare.ui.car.myplay.KEY_ENGINE_LANGUAGE
import net.prototux.aare.ui.car.myplay.KEY_PANEL_TIMEOUT
import net.prototux.aare.ui.car.myplay.myplayPanelTimeout
import net.prototux.aare.ui.car.myplay.myplayHomePad
import net.prototux.aare.ui.car.myplay.myplayMapsIdleHome
import net.prototux.aare.ui.car.myplay.myplayInfoHome
import net.prototux.aare.ui.car.myplay.myplayOrbitShade
import net.prototux.aare.ui.car.myplay.myplayEngineLanguage
import net.prototux.aare.ui.car.myplay.myplayEnginePreview
import net.prototux.aare.car.CallBack
import net.prototux.aare.car.Calls
import net.prototux.aare.car.DashboardInfo
import net.prototux.aare.media.MediaHub
import net.prototux.aare.mirror.MirrorScreen
import net.prototux.aare.notify.CarNotificationListener
import net.prototux.aare.notify.MessagingScreen
import net.prototux.aare.launch.AppLauncher
import net.prototux.aare.notify.PhoneGuidance
import net.prototux.aare.ui.car.HomeMaps
import net.prototux.aare.ui.car.LocalTurnIcon
import net.prototux.aare.ui.car.isStatusStyleKey
import net.prototux.aare.ui.car.myplayHomeMaps
import net.prototux.aare.ui.car.myplayLayoutSpec
import net.prototux.aare.ui.car.statusStyle
import net.prototux.aare.ui.car.trackCarFocus
import net.prototux.aare.ui.car.BrowserScreen
import net.prototux.aare.ui.car.CarActions
import net.prototux.aare.ui.car.CarAppEntry
import net.prototux.aare.ui.car.CarAppKind
import net.prototux.aare.ui.car.CarCall
import net.prototux.aare.ui.car.CarLayout
import net.prototux.aare.ui.car.CarNotice
import net.prototux.aare.ui.car.CarScreen
import net.prototux.aare.ui.car.CarSettingsScreen
import net.prototux.aare.ui.car.CarShell
import net.prototux.aare.ui.car.CarUiState
import net.prototux.aare.ui.car.DashCard
import net.prototux.aare.ui.car.NotificationsScreen
import net.prototux.aare.ui.car.NowPlaying
import net.prototux.aare.ui.car.RailWidget
import net.prototux.aare.ui.car.CarDataScreen
import net.prototux.aare.ui.car.PhoneScreen
import net.prototux.aare.ui.car.StandaloneAppScreen
import net.prototux.aare.ui.theme.CarControlSize
import net.prototux.aare.ui.theme.CarTextSize
import net.prototux.aare.ui.theme.CarTheme
import net.prototux.aare.ui.theme.CarThemes
import net.prototux.aare.ui.theme.LocalCarControlScale
import net.prototux.aare.ui.theme.CustomColours
import net.prototux.aare.ui.theme.myplayLookColours
import net.prototux.aare.ui.theme.withCustomColours
import net.prototux.aare.ui.theme.forPhone
import net.prototux.aare.ui.theme.withAccent

/**
 * Everything on the car screen that doesn't depend on how it reaches the car: the app list,
 * hosted car apps, media, notices and the root composable. A projection session (real head unit)
 * and the on-phone preview both drive one of these.
 *
 * Main thread only, except the properties documented as thread-safe for [HostEnvironment].
 */
class CarRuntime(
    val context: Context,
    private val scope: CoroutineScope,
    val settings: Settings,
    val media: MediaHub,
    /** Release [media] in [stop]: true when this runtime created it (the preview), false when shared. */
    private val ownsMedia: Boolean = true,
    /** The car session's runtime (false for the on-phone preview): it takes [active] over a preview. */
    private val primary: Boolean = true,
    /** Offer the "Phone screen" entry at all (off for sessions from the developer TCP server unless opted in). */
    private val phoneScreenAllowed: Boolean = true,
) : HostEnvironment {

    val ui = CarUiState()

    /**
     * BO-1: the screen dark or awake. Logged only as "blackout on" and "blackout off" (no reason,
     * nothing about what was on the screen). Any thread: from off the main thread (a notice posted
     * elsewhere) it is posted there, as the input gate that reads it runs on the main thread.
     */
    fun setBlackout(on: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { setBlackout(on) }; return }
        if (ui.blackout == on) return
        ui.blackout = on
        Log.i(TAG, if (on) "blackout on" else "blackout off")
        DiagLog.add(if (on) "blackout on" else "blackout off")
    }

    /** BO-1: while dark, the first key, knob turn or touch only wakes (CarInputs and the session ask it). */
    /** SB-1: commands to the sub through AudiSub, while a car session holds its link; null otherwise. */
    var sub: net.prototux.aare.sub.SubControls? = null

    /** SB-1: the Sub sheet on MyPlay's home (from an app: home first). Nothing while there is no sub. Main thread. */
    fun openSubSheet() {
        if (ui.sub == null) { DiagLog.add("sub: the Sub sheet asked for, but AudiSub isn't connected"); return }
        if (ui.screen != net.prototux.aare.ui.car.CarScreen.Dashboard) actions.goHome()
        ui.subSheetAsked = true
    }

    /** DJ: Auto DJ's screen over the home; it starts playing if it isn't on. An older layout has no such screen: it only plays. Main thread. */
    fun openDj() {
        if (!ui.enginePreview) {
            net.prototux.aare.dj.Dj.run { if (state.value.on) playPause() else start(context) }
            notice(context.getString(R.string.myplay_dj), context.getString(R.string.myplay_dj_no_screen), durationMs = 2_500)
            return
        }
        if (ui.screen != net.prototux.aare.ui.car.CarScreen.Dashboard) actions.goHome()
        ui.djOpen = true
    }

    /**
     * SB-2 (the owner: on and off was too fiddly): the sub on or off in one press, from a button or the
     * dial, with the 1.5 s note. Never Full bass (that keeps its two pushes). Without AudiSub, or with the
     * sub out of reach: "Sub not connected", and nothing else. Main thread.
     */
    fun toggleSub() {
        val s = ui.sub
        val c = sub
        if (s == null || c == null || !s.connected) {
            notice(context.getString(R.string.myplay_sub), context.getString(R.string.myplay_sub_toggle_none), durationMs = 1_500)
            return
        }
        val on = s.subOn != true
        c.setSub(on) { r ->
            val words = net.prototux.aare.ui.car.myplay.SubUi.problemWords(r)
                ?: if (on) R.string.myplay_sub_note_on else R.string.myplay_sub_note_off
            notice(context.getString(R.string.myplay_sub), context.getString(words), durationMs = 1_500)
        }
    }

    /**
     * SB-1: AudiSub's new state. A change made elsewhere (on the phone, in AudiSub) while the sheet is
     * closed and MyPlay sent nothing for a while is said in a short note on the car screen.
     */
    fun subState(new: net.prototux.aare.sub.SubState?) {
        val old = ui.sub
        ui.sub = new
        if (ui.subSheetOpen || SystemClock.uptimeMillis() - (sub?.lastCommandAtMs ?: 0L) < SUB_OWN_MS) return
        net.prototux.aare.ui.car.myplay.SubUi.changeNote(old, new) { res, arg -> if (arg == null) context.getString(res) else context.getString(res, arg) }
            ?.let { notice(context.getString(R.string.myplay_sub), it, durationMs = 1_500) }
    }

    val blackoutGate = BlackoutGate({ ui.blackout }, { setBlackout(false) }, { SystemClock.uptimeMillis() })

    /**
     * BG-1: the "Something went wrong" button: the log's last minutes, the version and what the car
     * screen shows saved on the phone ([net.prototux.aare.ProblemSnapshot]), and a short note on the
     * car screen once it is saved. Main thread.
     */
    fun saveProblemSnapshot() {
        val screen = problemScreen()
        DiagLog.add("something went wrong: snapshot asked ($screen)")
        net.prototux.aare.ProblemSnapshot.saveAsync(context, screen) { saved ->
            main.post {
                DiagLog.add(if (saved != null) "something went wrong: snapshot saved" else "something went wrong: snapshot NOT saved")
                notice(context.getString(R.string.myplay_problem_action),
                    context.getString(if (saved != null) R.string.myplay_problem_saved_car else R.string.myplay_problem_failed_car), durationMs = 2_000)
            }
        }
    }

    /** BG-1: what the car screen shows, in a few words for the snapshot (no titles, texts or places). */
    internal fun problemScreen(): String = buildList {
        add(when (val s = ui.screen) {
            net.prototux.aare.ui.car.CarScreen.Dashboard -> "home"
            net.prototux.aare.ui.car.CarScreen.Launcher -> "apps"
            is net.prototux.aare.ui.car.CarScreen.App -> "app ${s.appId}"
        })
        add(if (ui.drivingRestricted) "driving" else "parked")
        if (ui.call != null) add("call")
        if (ui.letterRingOpen) add("letter ring")
        if (ui.pushSelects) add("list")
        if (ui.blackout) add("blackout")
        if (ui.notices.isNotEmpty()) add("notices ${ui.notices.size}")
    }.joinToString(", ")

    init {
        // MyPlay (SL-13): a new connection logs once again what the car side sees of the speed limit file.
        net.prototux.aare.ui.car.myplay.SpeedLimitDiag.fileLine = null
    }
    val icons = IconLoader(context, this)
    private val main = Handler(Looper.getMainLooper())

    init {
        // MyPlay (Preview): only the phone's Preview (not the car session's runtime) can pretend a speed.
        if (!primary) ui.pretendSpeed = net.prototux.aare.car.PretendSpeed(main)
    }

    /**
     * MyPlay (Preview): pretend the car drives at [kmh] (null: stop), for the Preview's speed and its
     * colours. A source of its own (never CarData) and never saved; does nothing in a car session.
     */
    fun pretendSpeed(kmh: Float?) {
        val p = ui.pretendSpeed ?: return
        p.set(kmh?.let { Math.round(it) })
        // VA-18: the Preview is parked (phone apps and video run) unless its pretend speed is above 0.
        carDriving((kmh ?: 0f) >= 1f)
    }

    /** Hosted car app connections by entry id. */
    private val connections = mutableStateMapOf<String, CarAppConnection>()
    /** Apps that finished themselves: only an explicit open ([connection]) starts them again, not the composition. */
    private val finished = HashSet<String>()
    private val carApps = HashMap<String, CarAppInfo>()
    private val visibleCount = HashMap<CarAppConnection, Int>()

    /** Hooks the projection session sets: navigation status to the cluster, microphone, etc. */
    var onTrip: ((CarAppConnection, Trip?) -> Unit)? = null
    var microphone: ((sink: (ByteArray, Int, Int) -> Unit, onStopped: () -> Unit) -> MicHandle?)? = null
    var onAssistant: (() -> Unit)? = null
    /** The screen-capture consent (car audio), which also lets the phone screen be mirrored. */
    var projection: () -> MediaProjection? = { null }
    /** Guidance from a navigation app on the phone (Google Maps, Waze…) changed, or ended (null). */
    var onPhoneGuidance: ((PhoneGuidance?) -> Unit)? = null
    /** Hands the screen back to the car's own UI; null (no "Exit to car" entry) without a head unit. Set before [start]. */
    var exitToCar: (() -> Unit)? = null

    // ------------------------------------------------------------------ HostEnvironment

    override val driving: Boolean get() = ui.drivingRestricted
    override val night: Boolean get() = ui.night
    override val mapNight: Boolean get() = MyPlayNight.forMaps(ui.night, carNight, settings.mapsFollowCarLights)
    /** The last [mapNight] the apps were told, to tell them again when only it changes. */
    private var toldMapNight: Boolean? = null

    /** MyPlay: the colour filter for hosted maps apps' pictures, the chosen look's (MapColourFilter). */
    var mapFilter by mutableStateOf(MapColourFilter())
        private set
    /** MF-2: night as the maps apps are told it ([mapNight]), for the filter's "darker at night". */
    var mapFilterNight by mutableStateOf(false)
        private set
    override var screenWidthDp by mutableIntStateOf(1280)
    override var screenHeightDp by mutableIntStateOf(720)
    override var densityDpi by mutableIntStateOf(160)
    /** The car's screen takes touch (false for cars with only a knob or a touchpad), from its input service. */
    var touchscreen by mutableStateOf(true)
    @Volatile override var carLocation: Location? = null
    @Volatile override var carHeading: Float? = null

    override fun contentLimit(type: Int): Int = when (type) {
        // Android Auto's usual limits: generous when parked, shorter lists while driving.
        ConstraintManager.CONTENT_LIMIT_TYPE_LIST -> if (ui.drivingRestricted) 6 else 100
        ConstraintManager.CONTENT_LIMIT_TYPE_GRID -> if (ui.drivingRestricted) 6 else 100
        ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST -> 6
        ConstraintManager.CONTENT_LIMIT_TYPE_ROUTE_LIST -> 3
        ConstraintManager.CONTENT_LIMIT_TYPE_PANE -> 4
        else -> 6
    }

    override fun toast(app: CarAppConnection, text: CharSequence, long: Boolean) {
        notice(app.info.label, text.toString(), app.info.icon, if (long) 6_000 else 3_500)
    }

    override fun startCarApp(from: CarAppConnection, intent: Intent) {
        val action = intent.action
        // CarContext.startCarApp's documented phone call. Like Android Auto, the host places it for any car app
        // (they use ACTION_DIAL precisely because they don't hold CALL_PHONE). Vanity letters (1-800-FLOWERS) become
        // digits, then only ASCII digits and '+' are kept, so spacing doesn't count toward the length cap. A '*' or
        // '#' makes it a USSD/MMI code ("**21*...#" call forwarding), not a number: refused, as stripping them would
        // dial a different number.
        if ((action == Intent.ACTION_DIAL || action == Intent.ACTION_CALL) && intent.data?.scheme == "tel") {
            val raw = PhoneNumberUtils.convertKeypadLettersToDigits(
                intent.data?.schemeSpecificPart.orEmpty().substringBefore(',').substringBefore(';'),
            )
            // An unescaped '#' starts the URI's fragment, so it isn't in the scheme-specific part: check that too.
            val code = raw.any { it == '*' || it == '#' } || intent.data?.encodedFragment != null
            val number = if (code) "" else raw.filter { it in '0'..'9' || it == '+' }.take(20)
            val id = idOf(from)
            // Car apps stay connected in the background, and AARE hosts any car app (not only Play-approved
            // ones): only the app on screen, or in the assistant bar, calls straight away; any other is asked.
            val onScreen = id != null && ((ui.screen as? CarScreen.App)?.appId == id || ui.assistantAppId == id)
            when {
                code -> {
                    notice(context.getString(R.string.notif_not_calling_title), context.getString(R.string.notif_not_calling_text, from.info.label))
                    if (onScreen) ui.screen = CarScreen.App(PHONE_ID)
                }
                number.isBlank() -> if (onScreen) ui.screen = CarScreen.App(PHONE_ID)
                onScreen -> {
                    Calls.place(context, number)
                    notice(context.getString(R.string.notif_calling_title, number), context.getString(R.string.notif_asked_by, from.info.label))
                    showCalls()
                }
                else -> notice(context.getString(R.string.notif_call_confirm_title, number), context.getString(R.string.notif_asked_by, from.info.label), durationMs = 10_000, actions = listOf(context.getString(R.string.common_call) to {
                    Calls.place(context, number)
                    showCalls()
                }))
            }
            return
        }
        val isNavigate = action == CarContext.ACTION_NAVIGATE || intent.data?.scheme == "geo" || intent.data?.scheme == "google.navigation"
        // As in CarContext.startCarApp's contract, an explicit component may only start the calling app itself:
        // otherwise any app could hand another a crafted intent and take over the screen. A navigation intent
        // naming another app goes to the driver's navigation app instead.
        val own = intent.component?.takeIf { it.packageName == from.info.packageName }
        val target = when {
            own != null -> connections.values.firstOrNull { it.info.service == own }
                ?: carApps.entries.firstOrNull { it.value.service == own && it.value.packageName !in settings.hiddenApps }?.let { connection(it.key) }
            isNavigate -> navConnection()
            else -> null
        }
        if (target == null) {
            notice(from.info.label, if (isNavigate) context.getString(R.string.notif_no_nav_app) else context.getString(R.string.notif_cant_open))
            return
        }
        val navIntent = if (isNavigate && intent.action != CarContext.ACTION_NAVIGATE) Intent(CarContext.ACTION_NAVIGATE, intent.data) else intent
        target.connect(navIntent)
        show(target)
    }

    /**
     * After a call is placed: MyPlay's own Calls world on the new screen (F4, the owner's first
     * drive), else AARE's phone screen. A code or a missing number still opens the phone app: only
     * it has the keypad (inside MyPlay's frame on the new screen, F1).
     */
    private fun showCalls() {
        if (ui.enginePreview) {
            ui.screen = CarScreen.Dashboard
            ui.engineOpenWorld = "calls"
        } else ui.screen = CarScreen.App(PHONE_ID)
    }

    override fun finish(app: CarAppConnection) {
        val id = idOf(app) ?: return
        if ((ui.screen as? CarScreen.App)?.appId == id) ui.screen = CarScreen.Dashboard
        if (ui.assistantAppId == id) ui.assistantAppId = null
        // The dashboard's map card would start it again at once. Don't start another one in its
        // place either: two apps that both finish on start would take turns forever.
        if (ui.activeNavAppId == id) ui.activeNavAppId = null
        if (navigatingApp === app) navigationEnded(app)
        visibleCount.remove(app)
        app.release()
        // Before the removal: the screen fading out recomposes on it and would otherwise bind the app again.
        finished += id
        connections.remove(id)
    }

    /** The app whose trip the dashboard and the cluster show. */
    private var navigatingApp: CarAppConnection? = null

    override fun navigationStarted(app: CarAppConnection) {
        if (app.cluster) return
        // One navigation at a time, as in Android Auto: the other app is told to stop.
        connections.values.filter { it !== app && it.navigating }.forEach { it.stopNavigation() }
        navigatingApp = app
        idOf(app)?.let { ui.activeNavAppId = it; settings.lastNavApp = app.info.packageName }
    }

    override fun navigationEnded(app: CarAppConnection) {
        // An app we stopped may end after the new one started: keep the new one's trip.
        if (app.cluster || navigatingApp !== app) return
        navigatingApp = null
        ui.trip = null
        ui.tripPackage = null
        onTrip?.invoke(app, null)
    }

    override fun tripUpdated(app: CarAppConnection, trip: Trip) {
        if (app.cluster) return // the main session reports the same trip
        if (navigatingApp != null && navigatingApp !== app) return
        ui.trip = trip
        ui.tripPackage = app.info.packageName
        onTrip?.invoke(app, trip)
    }

    /** The instrument cluster's session of [nav], if the app has one (FEATURE_CLUSTER). */
    private val clusterConnections = HashMap<String, CarAppConnection>()

    fun clusterConnection(nav: CarAppEntry): CarAppConnection? {
        clusterConnections[nav.id]?.let { return it }
        val info = carApps[nav.id]?.takeIf { CarAppInfo.CATEGORY_CLUSTER in it.categories } ?: return null
        return CarAppConnection(context, info, this, cluster = true).also { clusterConnections[nav.id] = it }
    }

    override fun openMicrophone(app: CarAppConnection, sink: (ByteArray, Int, Int) -> Unit, onStopped: () -> Unit): MicHandle? {
        // Binder thread. Car apps stay bound in the background: only one the driver sees (on screen, on the
        // dashboard's map card, in the assistant bar) or the assistant just asked to listen may open the mic.
        if (!app.shown && ui.assistantAppId?.let { connections[it] } !== app) {
            Log.w(TAG, "${app.info.packageName}: microphone refused, not on screen")
            return null
        }
        // The rail's mic and the assistant bar show when an app listens.
        val handle = microphone?.invoke(sink) { main.post { ui.listening = false }; onStopped() } ?: return null
        main.post { ui.listening = true }
        return MicHandle { handle.close(); main.post { ui.listening = false } }
    }

    // ------------------------------------------------------------------ car screen settings

    /** The car's own day/night signal, if it sent one. */
    private var carNight: Boolean? = null
    /** The head unit's driver position. */
    var rightHandDrive = false
        set(v) { field = v; applyScreenSettings() }

    /** The car's driving signal (parked or not), before the passenger-mode setting. */
    private var carDriving = false

    /**
     * SO-1: the car has said whether it is moving at least once this session. SO-2: the phone's
     * Preview is parked unless its pretend speed says otherwise (VA-18), so it counts as known.
     */
    private var carDrivingKnown = !primary

    /** SO-3: parked from the car's own speed, for a head unit that sends no driving status. */
    private val parkedBySpeed = net.prototux.aare.car.ParkedBySpeed()
    private var parkedSource: String? = null
    private val recheckParked = Runnable { updateVideoParked() }

    /** SO-3: the car's own speed (km/h; null when it sent none), from its sensors, never the phone's GPS. */
    fun carSpeedKmh(kmh: Float?) {
        parkedBySpeed.sample(kmh, android.os.SystemClock.elapsedRealtime())
        updateVideoParked()
        // A standing 0 the car may not resend: look again once it has been held long enough.
        main.removeCallbacks(recheckParked)
        main.postDelayed(recheckParked, net.prototux.aare.car.ParkedBySpeed.HOLD_MS + 50)
    }

    /**
     * SO-1/SO-3: the video picture follows the car alone, never passenger mode: its driving status
     * when it sends one, else its own speed (0 held 3 s), else unknown, which counts as moving.
     * Which of these decides is logged when it changes.
     */
    private fun updateVideoParked() {
        val bySpeed = if (carDrivingKnown) null else parkedBySpeed.parked(android.os.SystemClock.elapsedRealtime())
        val (parked, source) = when {
            carDrivingKnown -> !carDriving to (if (primary) "the car's driving status" else "the Preview")
            bySpeed != null -> bySpeed to "the car's speed (no driving status from it)"
            else -> false to "nothing yet (no driving status or speed from the car: pictures stay hidden)"
        }
        if (source != parkedSource) { parkedSource = source; DiagLog.add("video: parked or moving from $source") }
        val wasParked = ui.videoParked
        ui.videoParked = parked
        if (wasParked && !parked) startSoundOnly()
        // DJ: two decks are for a parked car: Auto DJ carries on with what plays.
        if (wasParked && !parked) net.prototux.aare.dj.Dj.checkParked()
    }

    // SO-2: the Preview starts parked (after carDrivingKnown, as initialisers run in order).
    init { ui.videoParked = carDrivingKnown && !carDriving }

    /** The car says it's moving (true) or parked. */
    fun carDriving(driving: Boolean) {
        carDriving = driving
        carDrivingKnown = true
        applyScreenSettings()
    }

    /** The car's day/night signal changed. */
    fun carNightMode(night: Boolean) {
        carNight = night
        applyScreenSettings()
    }

    /** Applies the theme and bar position settings (also when they change during a drive). */
    private fun applyScreenSettings() {
        val night = when (settings.carTheme) {
            Settings.THEME_DARK -> true
            Settings.THEME_LIGHT -> false
            else -> carNight ?: true
        }
        val mapNightNow = MyPlayNight.forMaps(night, carNight, settings.mapsFollowCarLights)
        mapFilterNight = mapNightNow
        if (ui.night != night || toldMapNight != mapNightNow) {
            ui.night = night
            toldMapNight = mapNightNow
            configurationChanged()
        }
        val position = settings.railPosition
        // Passenger mode lifts the driving restrictions (keyboard, list lengths, phone screen).
        val wasDriving = ui.drivingRestricted
        ui.drivingRestricted = carDriving && !settings.ignoreDriving
        updateVideoParked()
        ui.theme = CarThemes.byId(settings.carThemeId).forPhone(context).withAccent(settings.carAccent, context)
            .withCustomColours(CustomColours.decode(settings.myplayLookColours)) // MyPlay (F3)
        // TH-1: ORBIT keeps its own colours until the owner chooses a theme, an accent or own colours.
        ui.orbitThemed = orbitThemed(settings)
        ui.layout = CarLayout.byId(settings.carLayoutId)
        ui.layoutSpec = settings.myplayLayoutSpec // MyPlay (M3)
        ui.statusStyle = settings.statusStyle // MyPlay (F4)
        ui.homeMaps = settings.myplayHomeMaps // MyPlay (K9)
        net.prototux.aare.host.templates.MapAreaDebug.show = settings.myplayDebugMapAreas // MyPlay: Waze centring check
        mapFilter = settings.myplayMapFilter // MyPlay: map colour filter, the chosen look's
        ui.enginePreview = settings.myplayEnginePreview // MyPlay (N1): hidden preview of the new car screen
        ui.engineLanguage = settings.myplayEngineLanguage // MyPlay (N13): ORBIT or DECK
        ui.panelTimeoutS = settings.myplayPanelTimeout // MyPlay (O2): panels over the map close by themselves
        ui.homePad = settings.myplayHomePad // MyPlay (O6): the home pad's shortcuts
        ui.infoHome = settings.myplayInfoHome // MyPlay (O11): the info-only home
        ui.homeLyrics = settings.myplayLyricsHome // LY-2: lyrics by the song on the home
        ui.dial = settings.myplayDial // DE-1: the owner's dial
        ui.tripTime = settings.myplayTripTime // ET-1: time left, arrival or both
        ui.subIndicator = settings.myplaySubIndicator // SB-1: the sub's glyph
        ui.djHome = settings.djHome // DJ-5: Auto DJ on the home
        ui.orbitShadeSoft = settings.myplayOrbitShade != net.prototux.aare.ui.car.myplay.ORBIT_SHADE_NONE // MyPlay (SH-1)
        ui.driveWarnings = settings.myplayDriveWarnings // MyPlay: quiet road and phone warnings
        ui.limitPulse = settings.myplayLimitPulse // MyPlay (LP-1): the limit sign's pulse
        // MyPlay (#5): Home and the saved places for the Navigate world.
        ui.navPlaces = net.prototux.aare.car.Places.destinations(settings.myplayHomeAddress, settings.myplayPlaces, context.getString(R.string.myplay_places_home))
        ui.mapsIdleHomeMin = settings.myplayMapsIdleHome // MyPlay (O2b): a full-screen maps app goes home when idle
        ui.speedSource = settings.myplaySpeedSource // MyPlay (N3): the engine's speed source
        NavTextCheck.on = settings.myplayDebugNavText // MyPlay (N3 check): maps apps' text in the log
        net.prototux.aare.video.FrameStats.on = settings.myplayDebugNavText // MyPlay (smoothness): slow frames, numbers only
        ui.textScale = CarTextSize.byId(settings.carTextSize).fontScale
        ui.controlScale = CarControlSize.byId(settings.carControlSize).scale
        ui.darkBar = settings.darkBar
        ui.dashboardCards = DashCard.parse(settings.dashboardCards)
        ui.weatherInBar = settings.showWeather
        ui.railWidgets = RailWidget.parse(settings.railWidgets)
        val wallpaper = settings.wallpaper
        if (wallpaper != ui.wallpaper || (wallpaper == Settings.WALLPAPER_CUSTOM && ui.wallpaperImage == null)) {
            ui.wallpaper = wallpaper
            ui.wallpaperImage = null
            if (wallpaper == Settings.WALLPAPER_CUSTOM) scope.launch {
                ui.wallpaperImage = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { android.graphics.BitmapFactory.decodeFile(java.io.File(context.filesDir, Settings.WALLPAPER_FILE).path) }.getOrNull()
                }
            }
        }
        ui.railBottom = position == Settings.RAIL_BOTTOM
        ui.driverOnRight = rightHandDrive
        ui.railOnRight = when (position) {
            Settings.RAIL_LEFT -> false
            Settings.RAIL_RIGHT -> true
            else -> rightHandDrive
        }
    }

    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            in SCREEN_SETTING_KEYS -> main.post { applyScreenSettings() }
            "wallpaper" -> main.post { ui.wallpaper = ""; applyScreenSettings() }
            // Apps shown or hidden from the phone: update the car's app list now.
            in APP_LIST_KEYS -> main.post { refreshApps() }
            // MyPlay (F4): the status icons' and clock's look.
            else -> if (isStatusStyleKey(key)) main.post { applyScreenSettings() }
        }
    }

    // ------------------------------------------------------------------ apps

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshApps()
    }

    fun start() {
        running += this
        net.prototux.aare.dj.Dj.checkParked()
        // Messages, directions and now playing all need the listener bound: make sure it is.
        CarNotificationListener.rebind(context)
        NavTextCheck.reset() // MyPlay (N3 check): each connection logs its texts afresh
        LaneLog.reset() // LN-1
        applyScreenSettings()
        settings.registerListener(settingsListener)
        refreshApps()
        context.registerReceiver(packageReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED); addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        scope.launch { media.apps.collectLatest { refreshApps() } }
        scope.launch { watchCalls() }
        scope.launch { watchDashboardInfo() }
        scope.launch {
            CarNotificationListener.guidance.collect { g ->
                // A navigation app hosted on the car screen shows its own guidance.
                val shown = g?.takeUnless { p -> ui.apps.any { it.kind == CarAppKind.NAVIGATION && it.packageName == p.packageName } }
                ui.phoneGuidance = shown
                onPhoneGuidance?.invoke(shown)
            }
        }
        scope.launch {
            media.playback.collectLatest { p ->
                ui.nowPlaying = p?.let {
                    NowPlaying(mediaId(it.packageName), it.title, listOf(it.artist, it.album).filter { s -> s.isNotBlank() }.joinToString(" · "),
                        it.art, it.playing, it.positionMs, it.durationMs, it.sampledAtMs)
                }
                if (p != null && ui.activeMediaAppId == null) ui.activeMediaAppId = mediaId(p.packageName)
            }
        }
        scope.launch { media.transport.collect { ui.transport = it } } // MyPlay (N7): seek, previous, next, up next
    }

    fun stop() {
        running.remove(this)
        net.prototux.aare.dj.Dj.checkParked()
        hostedApps.releaseAll() // VA-8
        main.removeCallbacks(recheckParked) // SO-3
        ui.soundOnly = null // SO-1
        ui.pretendSpeed?.stop() // MyPlay (Preview)
        runCatching { context.unregisterReceiver(packageReceiver) }
        settings.unregisterListener(settingsListener)
        connections.values.forEach { it.release() }
        connections.clear()
        finished.clear()
        clusterConnections.values.forEach { it.release() }
        clusterConnections.clear()
        if (ownsMedia) media.release()
    }

    /** Rescans car apps (package manager work and icons on a background thread). */
    fun refreshApps() {
        scope.launch {
            val (found, messaging) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                CarAppCatalog.query(context) to AndroidAutoApps.messagingApps(context)
            }
            // VA-4: the phone's YouTube app, whatever build; VA-2: the phone's apps, to add the video apps once.
            val (youTube, launchable) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val installed = VideoApps.launchable(context)
                VideoApps.youTubeApp(context, settings, installed) to installed.takeUnless { settings.myplayVideoAppsAdded }
            }
            youTubeApp = youTube
            youTubeCandidates = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { VideoApps.candidates(context) }
            applyApps(found, messaging, launchable)
            // LB-3: a link sent before the car connected opens now that the car has its apps.
            if (isCar) PendingCarLink.take(android.os.SystemClock.elapsedRealtime())?.let { (link, at) ->
                DiagLog.add("send to car: a link sent before the car connected opens now")
                openVideo(link, sentAtMs = at)
            }
        }
    }

    /** MyPlay (K8): the name of the app [packageName] belongs to, or "" when it cannot be read. */
    private fun appLabel(packageName: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault("")

    /**
     * VA-2: puts YouTube and MovieBox Pro (when installed) among the phone apps on the car screen,
     * and switches phone apps on, once; only with root or Shizuku there to run them. The owner asked
     * for these as the real apps (YouTube's media player shows no video).
     */
    private fun addVideoAppsOnce(launchable: Map<String, String>?) {
        if (settings.myplayVideoAppsAdded || launchable == null) return
        val add = MyPlayAppList.videoDefaults(youTubeApp, launchable)
        if (add.isNotEmpty()) {
            settings.standaloneAppPackages = settings.standaloneAppPackages + add
            settings.standaloneApps = true
        }
        settings.myplayVideoAppsAdded = true
    }

    /** VA-22: the apps that open YouTube links (browsers left out), from the last app scan, for the log. */
    private var youTubeCandidates: List<String> = emptyList()

    /** VA-18: the last phone-apps line written to the log. */
    private var lastAppsLine: String? = null

    /** VA-4: the phone's YouTube app (a patched build or Google's, or the owner's choice), from the last app scan. */
    @Volatile var youTubeApp: String? = null
        private set

    private fun applyApps(found: List<CarAppInfo>, messaging: List<PhoneApp>, launchable: Map<String, String>? = null) {
        val hidden = settings.hiddenApps
        val assistantPkg = assistantPackage()
        carApps.clear()
        val entries = ArrayList<CarAppEntry>()
        for (app in found) {
            val id = carId(app)
            carApps[id] = app
            if (app.packageName in hidden) continue
            // MyPlay (K8): Google's Android Auto app's own car screens cannot be shown here.
            if (!MyPlayAppList.canShow(app.packageName)) continue
            val kind = when {
                app.isNavigation -> CarAppKind.NAVIGATION
                app.packageName == assistantPkg -> CarAppKind.ASSISTANT
                else -> CarAppKind.TEMPLATED
            }
            entries += CarAppEntry(id, app.packageName, app.label, app.icon, kind)
        }
        val messagingOnly = AndroidAutoApps.messagingOnly(messaging)
        // VA-2: YouTube and MovieBox Pro go on the car screen as the real apps, once.
        // VA-19: the once-only add needs a launcher that really works; listing phone apps on the car
        // also tries a rooted phone's su (a refusal shows on the car).
        if (AppLauncher.available(context)) addVideoAppsOnce(launchable)
        val launcherAvailable = AppLauncher.mayTry(context)
        // VA-1: apps that run on the car screen as themselves.
        val realApps = if (launcherAvailable) realApps() else emptySet()
        for (m in media.apps.value) {
            // An app that has a car UI of its own is shown once, as that; a messaging app, as messaging.
            if (m.packageName in hidden || m.packageName in messagingOnly || entries.any { it.packageName == m.packageName }) continue
            // VA-1: an app that runs on the car screen itself is shown once, as itself (not its media player).
            if (!MyPlayAppList.mediaEntryShown(m.packageName, realApps)) continue
            if (!MyPlayAppList.canShow(m.packageName)) continue // MyPlay (K8)
            entries += CarAppEntry(mediaId(m.packageName), m.packageName, m.label, m.icon, CarAppKind.MEDIA)
        }
        // Built in, like Android Auto's: calls, the car-side settings and notifications. Always in
        // the list, even when the user hid Phone or Notifications: the bell, the notification card,
        // the call card, the rail's phone button and the steering-wheel call key all open them from
        // here. Hiding them (keyed by their fixed id, see launcherHidden below) only takes them off
        // the app grid.
        entries += CarAppEntry(PHONE_ID, context.packageName, context.getString(R.string.setup_app_entry_phone), builtinIcon(R.drawable.ic_car_phone), CarAppKind.PHONE)
        entries += CarAppEntry(SETTINGS_ID, context.packageName, context.getString(R.string.setup_app_entry_settings), builtinIcon(R.drawable.ic_car_settings), CarAppKind.SETTINGS)
        entries += CarAppEntry(NOTIFICATIONS_ID, context.packageName, context.getString(R.string.setup_app_entry_notifications), builtinIcon(R.drawable.ic_car_notifications), CarAppKind.NOTIFICATIONS)
        if (settings.phoneScreen && phoneScreenAllowed) {
            entries += CarAppEntry(PHONE_SCREEN_ID, context.packageName, context.getString(R.string.phone_section_title), builtinIcon(R.drawable.ic_phone_screen), CarAppKind.PHONE_SCREEN)
        }
        // Ordinary phone apps the user allowed onto the car screen (parked only; needs root/Shizuku).
        var realYouTube = false // MyPlay (YT-3): the YouTube app itself is among them
        val listed = ArrayList<String>() // VA-22: for the log line
        val missing = HashSet<String>()
        if (settings.standaloneApps && launcherAvailable) {
            for (pkg in settings.standaloneAppPackages) {
                // VA-23: hides are per entry. A package hidden on the phone's Apps page (its media
                // player, its car app, its messaging entry) is not hidden as a phone app: that is the
                // Phone apps list's own say. Hiding YouTube's old media player hid the real app too.
                val info = runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
                if (info == null) { missing += pkg; continue }
                listed += pkg
                val label = context.packageManager.getApplicationLabel(info).toString()
                val icon = runCatching { context.packageManager.getApplicationIcon(info).toBitmap(128, 128) }.getOrNull()
                entries += CarAppEntry(standaloneId(pkg), pkg, label, icon, CarAppKind.STANDALONE)
                if (pkg == youTubeApp || pkg == YOUTUBE_PACKAGE) realYouTube = true
            }
        }
        // VA-18, VA-22: why a phone app is (or isn't) on the car's app list, in the log (once per change).
        val fullLine = MyPlayAppList.phoneAppsLine(settings.standaloneApps, launcherAvailable,
            settings.standaloneAppPackages, hidden, youTubeApp, listed, missing, youTubeCandidates)
        if (fullLine != lastAppsLine) { lastAppsLine = fullLine; DiagLog.add(fullLine) }
        if (settings.browser) {
            entries += CarAppEntry(BROWSER_ID, context.packageName, context.getString(R.string.browser_app_label), builtinIcon(R.drawable.ic_car_browser), CarAppKind.BROWSER)
            // MyPlay (the owner: "Add YouTube"): YouTube in the car browser (its mobile site, videos can
            // go fullscreen), with the YouTube app's icon when it is installed. Parked only, as the browser.
            // YT-3: left out while the YouTube app itself is on the car screen (one YouTube, the real
            // one); otherwise named "YouTube (web)", so it is not taken for the app.
            if (showsWebYouTube(realYouTube)) {
                val ytIcon = runCatching { context.packageManager.getApplicationIcon(youTubeApp ?: YOUTUBE_PACKAGE).toBitmap(128, 128) }.getOrNull()
                entries += CarAppEntry(YOUTUBE_ID, context.packageName, context.getString(R.string.myplay_youtube_label), ytIcon ?: builtinIcon(R.drawable.ic_car_browser), CarAppKind.BROWSER)
            }
        }
        if (settings.carDataApp) {
            entries += CarAppEntry(CAR_DATA_ID, context.packageName, context.getString(R.string.car_data_app_label), builtinIcon(R.drawable.ic_car_data), CarAppKind.CAR_DATA)
        }
        for (m in messaging) {
            if (m.packageName in hidden || entries.any { it.packageName == m.packageName }) continue
            if (!MyPlayAppList.canShow(m.packageName)) continue // MyPlay (K8)
            entries += CarAppEntry(messagingId(m.packageName), m.packageName, m.label, m.icon, CarAppKind.MESSAGING)
        }
        // The order chosen on the phone first, then alphabetical.
        val order = settings.appOrder.withIndex().associate { (i, k) -> k to i }
        entries.sortWith(compareBy<CarAppEntry>({ order[orderKey(it)] ?: Int.MAX_VALUE }, { it.label.lowercase() }))
        // Not an app, so outside the user's order: always last, like Android Auto's "Exit".
        if (exitToCar != null) {
            entries += CarAppEntry(EXIT_ID, context.packageName, context.getString(R.string.dash_menu_exit_to_car),
                builtinIcon(R.drawable.ic_car_exit), CarAppKind.EXIT)
        }
        // MyPlay (K8): entries that would show the same name get their app's name in front.
        // MyPlay's own built-ins are never renamed, so their app name is not looked up (K8-3).
        val names = MyPlayAppList.names(entries.map {
            MyPlayAppList.Named(it.packageName, it.label, if (it.packageName == context.packageName) "" else appLabel(it.packageName))
        }, context.packageName)
        val shown = entries.mapIndexed { i, e -> if (names[i] == e.label) e else CarAppEntry(e.id, e.packageName, names[i], e.icon, e.kind) }
        ui.apps.clear()
        ui.apps.addAll(shown)
        ui.launcherHidden = launcherHiddenIds(hidden)
        // Restore the last navigation and media apps, so the dashboard isn't empty. Not a navigation app that
        // finished itself: its map card would stay blank instead of offering the picker.
        if (ui.activeNavAppId == null) {
            val nav = entries.filter { it.kind == CarAppKind.NAVIGATION && it.id !in finished }
            ui.activeNavAppId = (nav.firstOrNull { it.packageName == settings.lastNavApp } ?: nav.singleOrNull())?.id
        }
        if (ui.activeMediaAppId == null) {
            ui.activeMediaAppId = entries.firstOrNull { it.kind == CarAppKind.MEDIA && it.packageName == settings.lastMediaApp }?.id
        }
    }

    /** The weather (every 30 minutes) and the next calendar event (every 5), for the rail and the dashboard. */
    private suspend fun watchDashboardInfo() {
        var lastWeather = 0L
        while (true) {
            val now = System.currentTimeMillis()
            // MyPlay (R1): only when something shown in the layout in use shows the weather.
            val carHasTemperature = net.prototux.aare.car.CarData.state.value.environment?.value?.temperatureC != null
            if (!MyPlayWeather.wanted(ui.layout, settings.showWeather, ui.railWidgets, ui.dashboardCards, ui.layoutSpec, carHasTemperature, engine = ui.enginePreview)) {
                ui.weather = null
                lastWeather = 0L // R1-1: wanted again later, fetched at once, not after the old 30 minutes
            }
            else if (now - lastWeather > 30 * 60_000) {
                val where = carLocation ?: DashboardInfo.phoneLocation(context)
                if (where != null) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DashboardInfo.weather(where) }?.let { ui.weather = it; lastWeather = now }
                }
            }
            ui.nextEvent = if (DashCard.CALENDAR in ui.dashboardCards)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DashboardInfo.nextEvent(context) } else null
            kotlinx.coroutines.delay(5 * 60_000)
        }
    }

    /** Navigates to [place] in the car's navigation app (geo: query), or false without one. */
    fun navigateTo(place: String): Boolean {
        val nav = ui.app(ui.activeNavAppId) ?: ui.apps.firstOrNull { it.kind == CarAppKind.NAVIGATION } ?: return false
        val conn = connection(nav.id) ?: return false
        conn.connect(Intent(CarContext.ACTION_NAVIGATE).setData(android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(navigationQuery(place)))))
        ui.activeNavAppId = nav.id
        ui.screen = CarScreen.App(nav.id)
        return true
    }

    /**
     * HN-1: the car's maps app to the home address set on the phone; without one (or without a maps
     * app), a short notice says what to do instead. Returns whether a route was asked for.
     */
    fun navigateHome(): Boolean {
        val address = settings.myplayHomeAddress
        if (address.isEmpty()) {
            DiagLog.add("navigate home: no home address set")
            notice(context.getString(R.string.myplay_nav_home_title), context.getString(R.string.myplay_nav_home_unset))
            return false
        }
        val ok = navigateTo(address)
        DiagLog.add("navigate home: " + if (ok) "asked the maps app" else "no maps app")
        if (!ok) notice(context.getString(R.string.myplay_nav_home_title), context.getString(R.string.myplay_nav_home_no_maps))
        return ok
    }

    /**
     * MyPlay (#10): the last missed call as a notice with a Call button; only that button dials.
     * The log says what happened, never who called.
     */
    fun callBackLastMissed() {
        val title = context.getString(R.string.myplay_call_back_title)
        val granted = net.prototux.aare.ui.car.PHONE_PERMISSIONS.all { context.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (!granted) {
            DiagLog.add("call back: no permission for calls")
            notice(title, context.getString(R.string.myplay_call_back_no_permission))
            return
        }
        scope.launch {
            val now = System.currentTimeMillis()
            val missed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { CallBack.pick(CallBack.rows(context), now) }
            if (missed == null) {
                DiagLog.add("call back: no missed call in the last 24 hours")
                notice(title, context.getString(R.string.myplay_call_back_none))
                return@launch
            }
            DiagLog.add("call back: offered the last missed call")
            val who = missed.name.ifBlank { missed.number }
            val at = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(missed.dateMs))
            notice(context.getString(R.string.myplay_call_back_who, who), context.getString(R.string.myplay_call_back_when, at),
                durationMs = 10_000, asked = true, actions = listOf(context.getString(R.string.myplay_call_back_call) to {
                    DiagLog.add("call back: calling")
                    Calls.place(context, missed.number)
                }))
        }
    }

    /** Phone calls for the car's call card: polled, as no telephony listener needs fewer permissions. */
    private suspend fun watchCalls() {
        var since = 0L
        var last = TelephonyManager.CALL_STATE_IDLE
        while (true) {
            val state = Calls.state(context)
            if (state != last) { since = System.currentTimeMillis(); last = state }
            val name = CarNotificationListener.caller.value
            val call = when (state) {
                TelephonyManager.CALL_STATE_RINGING -> CarCall(ringing = true, name = name ?: context.getString(R.string.phone_incoming_call), sinceMs = since)
                TelephonyManager.CALL_STATE_OFFHOOK -> CarCall(ringing = false, name = name ?: context.getString(R.string.phone_call_fallback_name), sinceMs = since)
                else -> null
            }
            // BO-1: a call ringing wakes a dark screen (its card needs it).
            if (call?.ringing == true && ui.call?.ringing != true) setBlackout(false)
            if (call != ui.call) ui.call = call
            kotlinx.coroutines.delay(if (state == TelephonyManager.CALL_STATE_IDLE) 1_500 else 500)
        }
    }

    /** Starts the last media app playing again (the "resume music" setting). */
    fun resumeMedia() {
        scope.launch {
            // The app list and the media apps come in asynchronously: give them a moment.
            kotlinx.coroutines.delay(1_500)
            val app = media.apps.value.firstOrNull { it.packageName == settings.lastMediaApp } ?: return@launch
            media.select(app)
            // A play before the app is connected is dropped (playPause then only connects).
            val waitMs = 10_000L
            if (!media.awaitConnection(waitMs)) {
                val line = "resume music: ${app.label} wasn't ready, not playing (waited up to ${waitMs / 1_000} s)"
                Log.w(TAG, line)
                DiagLog.add(line)
                return@launch
            }
            if (media.playback.value?.playing != true) media.playPause()
        }
    }

    /** How [Settings.appOrder] names an entry: its package, or its id for AARE's own apps. */
    private fun orderKey(e: CarAppEntry) = if (e.packageName == context.packageName) e.id else e.packageName

    private fun builtinIcon(res: Int) = ContextCompat.getDrawable(context, res)?.toBitmap(128, 128)

    /** Packages of the navigation apps hosted on the car screen. */
    fun navigationPackages(): Set<String> = carApps.values.filter { it.isNavigation }.mapTo(HashSet()) { it.packageName }

    /** The connection for a car app entry, created on first use. */
    fun connection(id: String): CarAppConnection? {
        finished.remove(id)
        connections[id]?.let { return it }
        val info = carApps[id] ?: return null
        return CarAppConnection(context, info, this).also { connections[id] = it }
    }

    /** The connection the car screen draws: like [connection], but doesn't start an app that finished itself again. */
    private fun shownConnection(id: String): CarAppConnection? = if (id in finished) connections[id] else connection(id)

    private fun navConnection(): CarAppConnection? {
        val id = ui.activeNavAppId ?: ui.apps.firstOrNull { it.kind == CarAppKind.NAVIGATION }?.id ?: return null
        ui.activeNavAppId = id
        return connection(id)
    }

    private fun idOf(conn: CarAppConnection): String? = connections.entries.firstOrNull { it.value === conn }?.key

    private fun show(conn: CarAppConnection) {
        idOf(conn)?.let { ui.screen = CarScreen.App(it) }
    }

    fun acquireVisible(conn: CarAppConnection) {
        val n = (visibleCount[conn] ?: 0) + 1
        visibleCount[conn] = n
        if (n == 1) conn.setVisible(true)
    }

    fun releaseVisible(conn: CarAppConnection) {
        val n = (visibleCount[conn] ?: 1) - 1
        if (n <= 0) {
            visibleCount.remove(conn)
            // Let the other copy (dashboard card ↔ full screen) take over before stopping the app.
            main.postDelayed({ if ((visibleCount[conn] ?: 0) == 0) conn.setVisible(false) }, 500)
        } else visibleCount[conn] = n
    }

    /** Pushes car GPS/compass to subscribed apps. Any thread. */
    fun carSensorsChanged() = main.post { connections.values.forEach { it.carSensorsChanged() } }

    /** Night mode or screen size changed: tell running apps. */
    fun configurationChanged() {
        connections.values.forEach { it.configurationChanged() }
        clusterConnections.values.forEach { it.configurationChanged() }
    }

    // ------------------------------------------------------------------ notices

    /** Notice keys (LazyColumn keys): two notices in the same millisecond must not collide. */
    private var noticeSeq = 0L

    /** Keeps a notification (a message) for the notification centre. */
    fun remember(title: String, text: String, icon: Bitmap?, actions: List<Pair<String, () -> Unit>>) {
        ui.history.add(0, CarNotice("h${++noticeSeq}", title, text, icon, actions))
        while (ui.history.size > 30) ui.history.removeAt(ui.history.lastIndex)
        if ((ui.screen as? CarScreen.App)?.appId != NOTIFICATIONS_ID) ui.unseen++
    }

    fun notice(title: String, text: String, icon: Bitmap? = null, durationMs: Long = 4_000, actions: List<Pair<String, () -> Unit>> = emptyList(), message: Boolean = false, asked: Boolean = false) {
        // BO-1: a notice that wants an answer (a message, one asked for, one with buttons) wakes a dark
        // screen; a plain passing note doesn't.
        if (message || asked || actions.isNotEmpty()) setBlackout(false)
        val n = CarNotice("n${++noticeSeq}", title, text, icon, actions, message = message, asked = asked)
        ui.notices.add(n)
        main.postDelayed({ ui.notices.remove(n) }, durationMs)
    }

    /** VA-8: the phone apps on the car screen, kept a while when their screen is left. */
    val hostedApps = net.prototux.aare.launch.HostedApps.of(context)

    /**
     * SO-1 (the owner): driving off with a phone app's video playing, on screen or kept, its sound
     * carries on and its picture goes: the home comes up, with a small tile for what plays. The app
     * is kept with no time limit meanwhile. Stopping doesn't bring the picture back; the tile does
     * (or a button set to it), and only while parked. Not playing: as before (hidden, kept 2 min).
     */
    private fun startSoundOnly() {
        val shown = (ui.screen as? CarScreen.App)?.appId?.let { id ->
            ui.apps.firstOrNull { it.id == id && it.kind == CarAppKind.STANDALONE }?.packageName
        }
        val pkg = shown ?: hostedApps.keptPackage ?: return
        // Its own media session says paused: nothing sounds, as before (hidden, kept 2 min). SO-2: no
        // session of its own (MovieBox may have none) can't be paused safely (a media key would go to
        // the session that has the sound, maybe the music app), so it gets the tile too: never sound with no tile.
        val session = media.playback.value?.takeIf { it.packageName == pkg }
        if (session != null && !session.playing) return
        DiagLog.add("video: driving, $pkg's sound carries on, picture hidden" + if (session == null) " (no media session of its own)" else "")
        ui.soundOnly = pkg
        hostedApps.soundOnly = true
        if (shown != null) ui.screen = CarScreen.Dashboard
    }

    /**
     * SO-3: every sound-only tile has a stop, so the sound can always be ended while moving: the
     * app's own session is paused when it has one, and the kept app and its display go. No media
     * key is sent anywhere (it would reach whichever app has the sound, maybe the music app).
     */
    fun stopSoundOnly() {
        val pkg = ui.soundOnly ?: return
        DiagLog.add("video: $pkg stopped from its sound-only tile")
        // Its own session (only that app's): paused first, so the sound stops even if Android keeps the app.
        media.playback.value?.takeIf { it.packageName == pkg && it.playing }?.let { media.pause() }
        ui.soundOnly = null
        hostedApps.dropKeptNow()
    }

    /** SO-1: the sound-only app's picture again (its tile, or a button): only while parked; false (with a notice) otherwise. */
    fun showSoundOnlyPicture(): Boolean {
        val pkg = ui.soundOnly ?: return false
        if (!ui.videoParked) {
            notice(context.getString(R.string.myplay_sound_only_parked), "")
            return false
        }
        val app = ui.apps.firstOrNull { it.packageName == pkg && it.kind == CarAppKind.STANDALONE } ?: return false
        actions.openApp(app)
        return true
    }

    /** VA-5: a car session's runtime (not the phone's preview). */
    val isCar: Boolean get() = primary

    /** VA-1: the apps that run on the car screen as themselves (Phone apps, with root or Shizuku there). */
    private fun realApps(): Set<String> =
        if (settings.standaloneApps && AppLauncher.mayTry(context)) settings.standaloneAppPackages else emptySet() // VA-23: not the Apps page's hides

    /**
     * VA-5: opens [link] (a video link; null: just the app) in the real app on the car screen, never
     * the phone's screen: [packageName] when given and allowed, else the app that opens the link
     * ([CarVideo.appFor]: the YouTube app for YouTube). The phone's copy of that app is paused if it
     * plays. While driving the app's screen waits (paused), and the link opens once parked. Main
     * thread; false (and a notice on the car) when no app allowed on the car screen can open it.
     */
    fun openVideo(link: String?, packageName: String? = null, sentAtMs: Long = android.os.SystemClock.elapsedRealtime()): Boolean {
        val allowed = realApps()
        val pkg = packageName?.takeIf { it in allowed } ?: link?.let {
            val handlers = runCatching {
                context.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(it)), android.content.pm.PackageManager.MATCH_ALL)
                    .map { r -> r.activityInfo.packageName }
            }.getOrDefault(emptyList())
            CarVideo.appFor(it, youTubeApp, allowed, handlers)
        }
        val entry = pkg?.let { p -> ui.apps.firstOrNull { it.kind == CarAppKind.STANDALONE && it.packageName == p } }
        if (entry == null) {
            // ST-1 (the owner: "Send to car" for any link): no phone app on the car opens it, so a web
            // link opens in the car's own browser, when it is on; its picture only while parked.
            val browser = ui.apps.firstOrNull { it.id == BROWSER_ID }
            if (link != null && packageName == null && link.startsWith("http", ignoreCase = true) && browser != null) {
                DiagLog.add("send to car: no phone app on the car opens it; the car's browser")
                ui.browserLink = link
                actions.openApp(browser)
                return true
            }
            notice(context.getString(R.string.myplay_play_on_car), context.getString(R.string.myplay_play_on_car_no_app))
            return false
        }
        media.playback.value?.takeIf { it.packageName == entry.packageName && it.playing }?.let { media.pause() }
        // LB-3: the wait for parking counts from when it was sent, held before the car connected or not.
        ui.videoLink = CarVideo.Link(entry.packageName, link, sentAtMs)
        actions.openApp(entry)
        return true
    }

    /**
     * LB-4: the wheel's next ([forward]) or previous as a jump within the video a phone app on the
     * car plays, when the owner chose that; false (do the usual next or previous) otherwise.
     */
    fun videoWheelJump(forward: Boolean): Boolean {
        val p = media.playback.value ?: return false
        val at = CarVideo.positionNow(p.positionMs, p.sampledAtMs, p.playing, p.durationMs, android.os.SystemClock.elapsedRealtime())
        // Only a phone app on the car: shown, playing as sound only, or kept for a moment; not one playing on the phone itself.
        val shown = (ui.screen as? CarScreen.App)?.appId?.let { id -> ui.apps.firstOrNull { it.id == id }?.packageName }
        val onCar = p.packageName in realApps() && p.packageName in setOfNotNull(shown, ui.soundOnly, hostedApps.keptPackage)
        val to = CarVideo.wheelJump(settings.myplayVideoWheelJump, onCar, media.transport.value.canSeek,
            at, p.durationMs, forward) ?: return false
        media.seekTo(to)
        return true
    }

    /** VA-6: the video app playing (on the phone) opened on the car screen, at the same video when its session says which. */
    fun openPlayingOnCar(): Boolean {
        val p = media.playback.value ?: return false
        if (p.packageName !in realApps()) return false
        // LB-2: at the point the phone had reached, not from the start.
        val at = CarVideo.positionNow(p.positionMs, p.sampledAtMs, p.playing, p.durationMs, android.os.SystemClock.elapsedRealtime())
        return openVideo(CarVideo.linkForMediaId(p.mediaId)?.let { CarVideo.startingAt(it, at) }, p.packageName)
    }

    // ------------------------------------------------------------------ actions from the car UI

    /** LY-1: lyrics for whatever plays; the car session's own (not the phone's picture of it). */
    private val lyricsEngine: net.prototux.aare.lyrics.LyricsEngine? by lazy {
        if (primary) net.prototux.aare.lyrics.LyricsEngine(context, scope, media.playback, settings) else null
    }

    val actions = object : CarActions {
        override fun openApp(app: CarAppEntry) {
            // No screen of its own and not a recent app: the projection stays as it is until the car takes focus.
            if (app.kind == CarAppKind.EXIT) { exitToCar?.invoke(); return }
            when (app.kind) {
                CarAppKind.MEDIA -> {
                    ui.activeMediaAppId = app.id
                    settings.lastMediaApp = app.packageName
                    media.apps.value.firstOrNull { it.packageName == app.packageName }?.let { media.select(it) }
                }
                CarAppKind.NAVIGATION -> {
                    ui.activeNavAppId = app.id
                    settings.lastNavApp = app.packageName
                    // MyPlay (K9): opened on purpose, so the home screen may show it again.
                    ui.navShowsNothing = ui.navShowsNothing - app.id
                    connection(app.id)?.connect()
                }
                else -> connection(app.id)?.connect()
            }
            ui.screen = CarScreen.App(app.id)
            ui.recentAppIds.remove(app.id)
            ui.recentAppIds.add(0, app.id)
            while (ui.recentAppIds.size > 6) ui.recentAppIds.removeAt(ui.recentAppIds.lastIndex)
        }

        override fun goHome() { ui.engineHomeAsked = true; ui.screen = CarScreen.Dashboard } // MyPlay (O3): the plain home
        override fun openLauncher() { ui.launcherKinds = null; ui.screen = CarScreen.Launcher }
        override fun openMusicApps() { ui.launcherKinds = setOf(CarAppKind.MEDIA); ui.screen = CarScreen.Launcher }
        override fun assistant() { this@CarRuntime.assistant() }
        override fun mediaPlayPause() = media.playPause()
        override fun mediaNext() = media.next()
        override fun mediaPrevious() = media.previous()
        override fun mediaSeekTo(positionMs: Long) = media.seekTo(positionMs) // MyPlay (N7)
        override fun mediaSkipTo(queueId: Long) = media.skipTo(queueId) // MyPlay (N7)
        override fun lyrics() = lyricsEngine // LY-1
        override fun blackout() = setBlackout(true) // BO-1
        override fun sub() = this@CarRuntime.sub // SB-1
        override fun toggleSub() = this@CarRuntime.toggleSub() // SB-2
        override fun toggleHomeLyrics() { // LY-2: the wheel's row, a button's action
            settings.myplayLyricsHome = !settings.myplayLyricsHome
            ui.homeLyrics = settings.myplayLyricsHome
        }
        override fun mediaLibrary() = ui.app(ui.nowPlaying?.appId ?: ui.activeMediaAppId)?.packageName?.let(media::library) // MyPlay (N7)
        override fun dismissNotice(notice: CarNotice) { ui.notices.remove(notice) }
        override fun answerCall() = Calls.answer(context)
        override fun endCall() = Calls.end(context)
        override fun navigateTo(place: String) {
            if (!this@CarRuntime.navigateTo(place)) notice(context.getString(R.string.notif_navigation_title), context.getString(R.string.notif_navigation_no_app_text))
        }
        override fun callBackLastMissed() = this@CarRuntime.callBackLastMissed()
        override fun carScreenshot() { net.prototux.aare.video.CarScreenshot.take(context) }
        override fun navigateHome() { this@CarRuntime.navigateHome() }
        override fun openPlayingOnCar() = this@CarRuntime.openPlayingOnCar()
        override fun say(text: String) = notice(text, "")
    }

    /** The chosen assistant's package, or the phone's default assistant. */
    private fun assistantPackage(): String? = settings.assistantPackage ?: Assistants.phoneDefault(context)

    /**
     * Steering-wheel voice button or the rail's mic. An assistant with a car app (Lapin, for example)
     * opens on the car screen and is asked to listen with ACTION_VOICE_COMMAND; any other assistant
     * opens on the phone.
     */
    fun assistant() {
        onAssistant?.invoke()
        val pkg = assistantPackage()
        if (pkg == null) {
            notice(context.getString(R.string.notif_assistant_title), context.getString(R.string.notif_assistant_choose_text))
            return
        }
        val entry = ui.apps.firstOrNull { it.packageName == pkg && it.kind != CarAppKind.MEDIA && it.kind != CarAppKind.NAVIGATION }
        val conn = entry?.let { connection(it.id) }
        if (entry != null && conn != null) {
            // Like Android Auto's assistant: a bar over whatever is on screen, not the app full screen. Set before
            // the intent goes out: the app may open the microphone before the bar is drawn (see openMicrophone).
            if ((ui.screen as? CarScreen.App)?.appId != entry.id) ui.assistantAppId = entry.id
            conn.connect(Intent(Intent.ACTION_VOICE_COMMAND).setComponent(conn.info.service))
            return
        }
        val label = Assistants.label(context, pkg) ?: pkg
        if (Assistants.startOnPhone(context, pkg)) {
            notice(context.getString(R.string.notif_assistant_title), context.getString(R.string.notif_assistant_no_car_screen, label))
        } else {
            notice(context.getString(R.string.notif_assistant_title), context.getString(R.string.notif_assistant_cant_open, label))
        }
    }

    /** Set by a screen with its own back stack (a conversation in a messaging app): true if it handled back. */
    var screenBack: (() -> Boolean)? = null

    /** KF-1: set by a phone app's screen on the car: our focus jumps to the app's search; true if it found one. */
    var hostedSearch: (() -> Boolean)? = null

    private val backEscape = BackEscape()

    /** MyPlay (O3): Back three times quickly leaves any full-screen app, whatever the app does with Back. */
    private val quickBacks = net.prototux.aare.car.QuickBacks()

    /** MyPlay: Back held on the car: close the assistant's bar if it is open, and show the home screen. */
    fun assistantClosedThenHome() {
        ui.assistantAppId = null
        ui.engineHomeAsked = true // MyPlay (O3): the plain home, not back where the app was opened
        ui.screen = CarScreen.Dashboard
    }

    /** Back key from the car. */
    fun back() {
        if (ui.assistantAppId != null) { ui.assistantAppId = null; return }
        if (ui.screen is CarScreen.App && quickBacks.press(android.os.SystemClock.uptimeMillis())) {
            DiagLog.add("Back three times quickly: leaving ${(ui.screen as? CarScreen.App)?.let { ui.app(it.appId)?.label ?: it.appId }}")
            ui.engineHomeAsked = true
            ui.screen = CarScreen.Dashboard
            return
        }
        if (screenBack?.invoke() == true) return
        when (val s = ui.screen) {
            is CarScreen.App -> {
                val conn = connections[s.appId]
                // An app still connecting or that failed has no screen to go back in: leave it.
                if (conn != null && conn.status == CarAppConnection.Status.READY) {
                    // MyPlay: a second Back on the same page within two seconds leaves an app that ignores Back.
                    if (backEscape.leaves(android.os.SystemClock.uptimeMillis(), s.appId, conn.templateId)) {
                        // In the connection log, so the test bench can see the escape fire.
                        val line = "Back twice on the same page: leaving ${ui.app(s.appId)?.label ?: s.appId}"
                        Log.i(TAG, line)
                        DiagLog.add(line)
                        ui.screen = CarScreen.Dashboard
                    } else conn.back()
                } else ui.screen = CarScreen.Dashboard
            }
            CarScreen.Launcher -> ui.screen = CarScreen.Dashboard
            CarScreen.Dashboard -> Unit
        }
    }

    // ------------------------------------------------------------------ UI

    /** The whole car screen. */
    @Composable
    fun Root(modifier: Modifier = Modifier) {
        val mediaApps by media.apps.collectAsState()
        // Ambient, not reset by a nested CarTheme (the dark-bar rail calls it again): see LocalCarControlScale.
        val baseDensity = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(baseDensity.density, baseDensity.fontScale * ui.textScale),
            LocalCarControlScale provides ui.controlScale,
            // MyPlay (M3): the "map behind" layout's next-turn card loads maneuver icons here.
            LocalTurnIcon provides { icon, px, owner -> icons.load(icon, px, owner) },
            net.prototux.aare.ui.car.myplay.LocalTripTimeShow provides ui.tripTime, // ET-1
        ) {
            CarTheme(night = ui.night, theme = ui.theme) {
                // BO-1: while dark nothing under the black is drawn (the screen stays composed, so it
                // comes back as it was); the black is drawn instead, over every surface below.
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().drawWithContent {
                    if (ui.blackout) drawRect(androidx.compose.ui.graphics.Color.Black) else drawContent()
                }.testTag(if (ui.blackout) BLACKOUT_TAG else ROOT_TAG)) {
                CarShell(
                    state = ui,
                    actions = actions,
                    appContent = { app, mod ->
                        when (app.kind) {
                            CarAppKind.MEDIA -> {
                                val m = mediaApps.firstOrNull { it.packageName == app.packageName }
                                // AB-1: an audiobook's text only while parked (the car's own word, as for video).
                                if (m != null) androidx.compose.runtime.CompositionLocalProvider(
                                    net.prototux.aare.books.LocalBookTextAllowed provides ui.videoParked,
                                ) { media.Screen(m, ui.drivingRestricted, mod) }
                            }
                            CarAppKind.MESSAGING -> MessagingScreen(app, ui.drivingRestricted, this@CarRuntime, mod)
                            // SO-2: the phone's screen is a picture too: it follows the car alone, never passenger mode.
                            CarAppKind.PHONE_SCREEN -> MirrorScreen(this@CarRuntime, !ui.videoParked, mod)
                            // SO-1: a video picture follows the car alone, never passenger mode.
                            CarAppKind.STANDALONE -> StandaloneAppScreen(this@CarRuntime, !ui.videoParked, app.packageName, mod)
                            CarAppKind.BROWSER -> if (app.id == YOUTUBE_ID) BrowserScreen(this@CarRuntime, !ui.videoParked, YOUTUBE_URL, mod, tv = true)
                                else {
                                    // SO-2: web pages can play video: the browser follows the car alone, never passenger mode (ST-1: a sent link too).
                                    val sent = ui.browserLink
                                    androidx.compose.runtime.key(sent) {
                                        BrowserScreen(this@CarRuntime, !ui.videoParked, sent ?: settings.browserUrl, mod)
                                    }
                                    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { ui.browserLink = null } }
                                }
                            CarAppKind.CAR_DATA -> CarDataScreen(mod)
                            CarAppKind.PHONE -> PhoneScreen(this@CarRuntime, mod)
                            CarAppKind.SETTINGS -> CarSettingsScreen(settings, mod, ui.apps.filter { it.kind == CarAppKind.NAVIGATION }) { ui.drivingRestricted }
                            CarAppKind.NOTIFICATIONS -> NotificationsScreen(ui, mod)
                            else -> shownConnection(app.id)?.let { CarAppScreen(it, this@CarRuntime, mod) }
                        }
                    },
                    navMap = { app, mod ->
                        shownConnection(app.id)?.let {
                            WatchHomeMap(it, app) // MyPlay (K9)
                            CarAppScreen(it, this@CarRuntime, mod, compact = true, onOpen = { actions.openApp(app) })
                        }
                    },
                    overlay = { mod ->
                        val entry = ui.app(ui.assistantAppId)
                        val conn = entry?.let { shownConnection(it.id) }
                        if (entry != null && conn != null) {
                            AssistantBar(entry, conn, this@CarRuntime, mod,
                                onClose = { ui.assistantAppId = null },
                                onExpand = { ui.assistantAppId = null; ui.screen = CarScreen.App(entry.id) })
                        }
                    },
                    // MyPlay: so the content can take the focus back when nothing holds it (ui/car/MyPlayFocus.kt).
                    modifier = modifier.trackCarFocus(),
                )
                // SO-1: a phone app's video playing as sound only (driving): its tile, top right, over every screen but its own.
                val soundOnly = ui.soundOnly
                if (soundOnly != null && (ui.screen as? CarScreen.App)?.appId?.let { id -> ui.apps.firstOrNull { it.id == id }?.packageName } != soundOnly) {
                    val np = media.playback.collectAsState().value?.takeIf { it.packageName == soundOnly }
                    net.prototux.aare.ui.car.SoundOnlyTile(
                        // SO-2: an app with no media session of its own: its name, and no play or pause to offer.
                        title = np?.title ?: ui.apps.firstOrNull { it.packageName == soundOnly }?.label,
                        playing = np?.playing == true, parked = ui.videoParked, controls = np != null,
                        onPlayPause = { media.playPause() }, onShowPicture = { showSoundOnlyPicture() }, onStop = { stopSoundOnly() },
                        modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(12.dp),
                    )
                }
                }
            }
        }
    }

    /**
     * MyPlay (K9): a maps app on the home screen that shows nothing within [HomeMaps.WAIT_MS] (it
     * failed to start, or never sent a screen) is left out there until it is opened on purpose or
     * sends a screen after all, so the maps buttons come back instead of an empty card.
     */
    @Composable
    private fun WatchHomeMap(conn: CarAppConnection, app: CarAppEntry) {
        LaunchedEffect(conn) {
            val shown = kotlinx.coroutines.withTimeoutOrNull(HomeMaps.WAIT_MS) {
                snapshotFlow { conn.template != null }.first { it }
            }
            if (shown == null) {
                val line = "home screen: ${app.label} showed nothing within ${HomeMaps.WAIT_MS / 1_000} s, offering the maps buttons instead"
                Log.i(TAG, line)
                DiagLog.add(line)
                ui.navShowsNothing = ui.navShowsNothing + app.id
                // K9-1, K9-2: a slow start (a big maps app's first launch) still gets its place
                // back as soon as it does send a screen. Watched from the runtime's scope: this
                // composable leaves the screen with the app.
                scope.launch {
                    // K9-7: bounded, as the connection may be replaced and this one never show.
                    kotlinx.coroutines.withTimeoutOrNull(HomeMaps.LATE_WATCH_MS) { snapshotFlow { conn.template != null }.first { it } } ?: return@launch
                    if (app.id in ui.navShowsNothing) {
                        DiagLog.add("home screen: ${app.label} sent a screen after all, back on the home screen")
                        ui.navShowsNothing = ui.navShowsNothing - app.id
                    }
                }
            }
        }
    }

    companion object {
        /**
         * The settings [applyScreenSettings] reads: a change to any of them while the car is
         * connected is applied at once (MyPlay K11-1: the map apps' day/night switch too; LG-1: the
         * new screen's language). A key [applyScreenSettings] reads must be here.
         */
        internal /**
         * The settings that change which apps the car lists: applied at once. AP-1 (the settings
         * audit): the browser, the car data app and the phone apps on the car were applied only on
         * the next connection.
         */
        val APP_LIST_KEYS = setOf("hidden_apps", "phone_screen", "assistant_pkg", "app_order",
            "browser", "car_data_app", "standalone_apps", "standalone_app_pkgs",
            "myplay_video_app") // VA-4: another "Video app" changes which app is YouTube

        val SCREEN_SETTING_KEYS = setOf(
            "car_theme", "myplay_look_colours", "myplay_maps_follow_car_lights", "myplay_layout_spec", "rail_position", "style_theme", "style_layout", "style_accent", "dark_bar", "dashboard_cards", "show_weather", "ignore_driving", "rail_widgets",
            "car_text_size", "car_control_size", "myplay_home_maps", "myplay_debug_map_areas", "myplay_map_filter", "myplay_engine_preview", KEY_ENGINE_LANGUAGE, "myplay_speed_source", "myplay_debug_nav_text",
            KEY_PANEL_TIMEOUT, net.prototux.aare.ui.car.myplay.KEY_HOME_PAD, net.prototux.aare.ui.car.myplay.KEY_MAPS_IDLE_HOME, net.prototux.aare.ui.car.myplay.KEY_INFO_HOME, net.prototux.aare.ui.car.myplay.KEY_ORBIT_SHADE, net.prototux.aare.lyrics.KEY_LYRICS_HOME, net.prototux.aare.dj.KEY_DJ_HOME, net.prototux.aare.ui.car.myplay.KEY_DIAL, net.prototux.aare.ui.car.myplay.KEY_TRIP_TIME,
            net.prototux.aare.car.KEY_DRIVE_WARNINGS, net.prototux.aare.car.KEY_LIMIT_PULSE, net.prototux.aare.car.KEY_PLACES, net.prototux.aare.car.KEY_HOME_ADDRESS,
        )

        private const val TAG = "AareRuntime"
        /** BO-1: the car screen's root, and the same while dark (for tests and pictures). */
        const val ROOT_TAG = "car_root"
        const val BLACKOUT_TAG = "car_blackout"
        /** SB-1: changes this soon after MyPlay's own command are its answer, not a change from elsewhere. */
        const val SUB_OWN_MS = 4_000L
        fun carId(app: CarAppInfo) = "car:${app.service.flattenToShortString()}"
        fun mediaId(pkg: String) = "media:$pkg"
        fun messagingId(pkg: String) = "messages:$pkg"
        fun standaloneId(pkg: String) = "standalone:$pkg"
        const val PHONE_SCREEN_ID = "phone-screen"
        const val BROWSER_ID = "browser"
        /**
         * MyPlay: YouTube in the car browser, its TV interface (made for a remote: the knob's place is
         * highlighted, the video's controls come up on a button press). If YouTube does not serve it,
         * it sends its ordinary site instead.
         */
        const val YOUTUBE_ID = "youtube"
        const val YOUTUBE_URL = "https://www.youtube.com/tv"
        const val YOUTUBE_PACKAGE = "com.google.android.youtube"

        /** MyPlay (YT-3): the web YouTube entry shows only while the YouTube app itself is not on the car screen. */
        fun showsWebYouTube(realAppOnCar: Boolean): Boolean = !realAppOnCar
        const val CAR_DATA_ID = "car-data"
        const val PHONE_ID = "phone"
        const val SETTINGS_ID = "car-settings"
        const val NOTIFICATIONS_ID = "notifications"
        const val EXIT_ID = "exit-to-car"

        /**
         * Built-in apps the user may hide from the car's app grid, the same way as any third-party
         * app (`Settings.hiddenApps`, keyed by these fixed ids instead of a package). Only the grid:
         * they stay in [CarUiState.apps] for the bell, the call card and the call keys.
         * [SETTINGS_ID] is deliberately not here: hiding it would lock the user out of the car-side
         * settings from the car itself, with no way back in short of reconnecting and using the phone.
         */
        val HIDEABLE_BUILTIN_IDS = setOf(PHONE_ID, NOTIFICATIONS_ID, YOUTUBE_ID) // MyPlay (FS-2): YouTube too

        /** The built-ins of [hidden] (Settings.hiddenApps) the app grid leaves out; never Settings. */
        fun launcherHiddenIds(hidden: Set<String>): Set<String> = HIDEABLE_BUILTIN_IDS intersect hidden

        /** Started runtimes, oldest first. Main thread. */
        private val running = ArrayList<CarRuntime>()

        /**
         * The car screen being driven now, for the voice assistant's car tools: the car session's
         * runtime, or the preview's when no car is connected (opening or closing the preview
         * during a drive doesn't take the car away). Main thread.
         */
        val active: CarRuntime? get() = running.lastOrNull { it.primary } ?: running.lastOrNull()
    }
}

/**
 * TH-1: whether ORBIT takes the owner's theme (a theme other than the default, its accent, or own
 * colours). TH-1c: the car and the phone's picture of it both use this.
 */
internal fun orbitThemed(settings: Settings): Boolean =
    settings.carThemeId != "aare" || settings.carAccent != "theme" || !CustomColours.decode(settings.myplayLookColours).isEmpty

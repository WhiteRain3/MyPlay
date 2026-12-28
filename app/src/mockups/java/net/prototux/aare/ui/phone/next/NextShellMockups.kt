package net.prototux.aare.ui.phone.next

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

/**
 * The rebuilt phone app's shell (plan §16 chunk 0) at the design frames' size, 412 × 915 dp at 2×, to
 * set beside the PNGs in docs/design/phone-app. Drawn on the JVM: fonts and system bars differ from a phone.
 */
class NextShellMockups {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 824, screenHeight = 1830, density = Density.XHIGH, softButtons = false),
        theme = "android:Theme.Material.NoActionBar",
    )

    @Composable
    private fun Shell(route: String?) {
        val owner = object : OnBackPressedDispatcherOwner {
            private val life = LifecycleRegistry.createUnsafe(this as LifecycleOwner).apply { currentState = Lifecycle.State.RESUMED }
            override val lifecycle: Lifecycle get() = life
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
        CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) { NextApp(start = route) }
    }

    @Test fun home() = paparazzi.snapshot { Shell(null) }
    @Test fun carRoot() = paparazzi.snapshot { Shell("car") }
    @Test fun morePage() = paparazzi.snapshot { Shell("more/advanced") }
    @Test fun about() = paparazzi.snapshot { Shell("more/about") }

    @Test fun parts() = paparazzi.snapshot {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(NextColors.Bg)) { NextPartsGallery() }
    }

    private val noTaps = object : HomeActions {
        override fun trust(hero: Hero.Trust) = Unit
        override fun notNow(hero: Hero.Trust) = Unit
        override fun cancel() = Unit
        override fun disconnect() = Unit
        override fun tryAgain() = Unit
        override fun fix(why: Why) = Unit
        override fun preview() = Unit
        override fun setUp(item: SetupItem) = Unit
        override fun dismissUpdate() = Unit
        override fun dismissCertificate() = Unit
    }

    @Composable
    private fun Home(inputs: HomeInputs) {
        val owner = object : OnBackPressedDispatcherOwner {
            private val life = LifecycleRegistry.createUnsafe(this as LifecycleOwner).apply { currentState = Lifecycle.State.RESUMED }
            override val lifecycle: Lifecycle get() = life
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
        CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) {
            NextApp(start = "home", badges = if (inputs.update != null) setOf(NextTab.MORE) else emptySet()) {
                NextHomeContent(inputs, noTaps) {
                    net.prototux.aare.ui.phone.CarPicture("Car screen", androidx.compose.ui.Modifier.fillMaxWidth(), onPart = null)
                }
            }
        }
    }

    @Test fun homeConnected() = paparazzi.snapshot {
        Home(HomeInputs(Hero.Connected("Sedan", Link.USB, "1080p · 60 fps", "MyPlay's"), emptySet(), DesignInUse.ORBIT))
    }

    @Test fun homeTrust() = paparazzi.snapshot {
        Home(HomeInputs(Hero.Trust("k", "4f2a9c1e07b3d5a8aa", false, Link.USB), emptySet(), DesignInUse.ORBIT))
    }

    @Test fun homeNotConnected() = paparazzi.snapshot {
        Home(HomeInputs(Hero.NotConnected(Why.BLUETOOTH_OFF), setOf(Attention.FINISH_SETUP), DesignInUse.ORBIT,
            setupLeft = listOf(SetupItem.NOTIFICATION_ACCESS, SetupItem.CAR_AUDIO)))
    }

    @Test fun homeUpdate() = paparazzi.snapshot {
        Home(HomeInputs(Hero.Connected("Sedan", Link.USB, "1080p · 60 fps", "MyPlay's"), setOf(Attention.UPDATE), DesignInUse.ORBIT,
            update = net.prototux.aare.UpdateChecker.Update("2.4", "")))
    }

    @Test fun homeFailed() = paparazzi.snapshot {
        Home(HomeInputs(Hero.Failed("The car stopped the video. Code 4"), setOf(Attention.ARCHIVED), DesignInUse.DECK, errorAt = 0L))
    }

    private val noUpdateTaps = object : UpdateActions {
        override fun install(version: String) = Unit
        override fun checkNow() = Unit
        override fun setAutomatic(on: Boolean) = Unit
        override fun allowInstalls() = Unit
    }

    @Composable
    private fun Page(route: String, content: @Composable () -> Unit) = Page(route, bare = false, content)

    @Composable
    private fun Page(route: String, bare: Boolean, content: @Composable () -> Unit) {
        val owner = object : OnBackPressedDispatcherOwner {
            private val life = LifecycleRegistry.createUnsafe(this as LifecycleOwner).apply { currentState = Lifecycle.State.RESUMED }
            override val lifecycle: Lifecycle get() = life
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
        // No activity here: a registry that never launches, for the photo picker.
        val registry = object : androidx.activity.result.ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: androidx.activity.result.contract.ActivityResultContract<I, O>, input: I, options: androidx.core.app.ActivityOptionsCompat?) = Unit
        }
        val results = object : androidx.activity.result.ActivityResultRegistryOwner { override val activityResultRegistry = registry }
        CompositionLocalProvider(
            LocalOnBackPressedDispatcherOwner provides owner,
            androidx.activity.compose.LocalActivityResultRegistryOwner provides results,
        ) {
            CompositionLocalProvider(LocalDjIo provides kotlinx.coroutines.Dispatchers.Unconfined) {
                if (bare) content() else NextApp(start = route, badges = setOf(NextTab.MORE)) { content() }
            }
        }
    }

    @Test fun updatesReady() = paparazzi.snapshot {
        Page("more/updates") { NextUpdatesContent(UpdateHero.Ready("2.4"), null, 1_700_000_000_000L, true, noUpdateTaps) }
    }

    @Test fun updatesDownloading() = paparazzi.snapshot {
        Page("more/updates") { NextUpdatesContent(UpdateHero.Downloading("2.4", 42), null, 1_700_000_000_000L, true, noUpdateTaps) }
    }

    @Test fun updatesFailed() = paparazzi.snapshot {
        Page("more/updates") {
            NextUpdatesContent(UpdateHero.NeedsPermission("2.4"), null, 1_700_000_000_000L, true, noUpdateTaps)
        }
    }

    @Test fun updatesCurrent() = paparazzi.snapshot {
        Page("more/updates") { NextUpdatesContent(UpdateHero.UpToDate, null, 1_700_000_000_000L, true, noUpdateTaps) }
    }

    @Test fun whatsNew() = paparazzi.snapshot {
        Page("more/whats-new") { NextWhatsNewPage() }
    }

    @Test fun screenRoot() = paparazzi.snapshot { Page("screen") { NextScreenRoot() } }
    @Test fun screenDesign() = paparazzi.snapshot { Page("screen/design") { NextDesignPage() } }
    @Test fun screenSize() = paparazzi.snapshot { Page("screen/size") { NextSizePage() } }
    @Test fun screenWallpaper() = paparazzi.snapshot { Page("screen/wallpaper") { NextWallpaperPage() } }
    @Test fun screenMapColours() = paparazzi.snapshot { Page("screen/map-colours") { NextMapColoursPage() } }
    @Test fun screenEditor() = paparazzi.snapshot { Page("screen/wallpaper/edit") { NextPhotoEditorPage() } }

    @Test fun screenLooks() = paparazzi.snapshot { Page("screen/looks") { NextLooksPage() } }
    @Test fun screenColours() = paparazzi.snapshot { Page("screen/colours") { NextColoursPage() } }
    @Test fun screenOwnColours() = paparazzi.snapshot { Page("screen/colours/own") { NextOwnColoursPage() } }

    @Test fun carRootPage() = paparazzi.snapshot { Page("car") { NextCarRoot() } }
    @Test fun carButtons() = paparazzi.snapshot { Page("car/buttons") { NextButtonsPage() } }
    @Test fun carPad() = paparazzi.snapshot { Page("car/buttons/pad-shortcuts") { NextPadShortcutsPage() } }
    @Test fun carTiming() = paparazzi.snapshot { Page("car/buttons/timing") { NextTimingPage() } }
    @Test fun carTeach() = paparazzi.snapshot { Page("car/buttons/teach") { NextTeachPage() } }

    @Test fun car2Maps() = paparazzi.snapshot { Page("car/maps") { NextMapsPage() } }
    @Test fun car2Speed() = paparazzi.snapshot { Page("car/speed") { NextSpeedPage() } }
    @Test fun car2Sound() = paparazzi.snapshot { Page("more/advanced/sound") { NextSoundPage() } }
    @Test fun car2Messages() = paparazzi.snapshot { Page("car/messages") { NextMessagesPage() } }
    @Test fun car2Voice() = paparazzi.snapshot { Page("car/voice") { NextVoicePage() } }

    @Test fun appsRoot() = paparazzi.snapshot { Page("apps") { NextAppsRoot() } }
    @Test fun appsPhoneApps() = paparazzi.snapshot { Page("apps/phone-apps") { NextPhoneAppsPage() } }

    @Test fun moreRootPage() = paparazzi.snapshot { Page("more") { NextMoreRoot() } }
    @Test fun moreBackup() = paparazzi.snapshot { Page("more/backup") { NextBackupPage() } }
    // SV-1: what a chosen file would change, before anything is written; and a file from a newer MyPlay.
    // Paparazzi doesn't draw the sheet's window, so its contents are drawn in a plain frame over the page.
    @Composable
    private fun OverPage(title: String, sub: String?, content: @Composable () -> Unit) = OverPageOf("more/backup", { NextBackupPage() }, title, sub, content)

    @Composable
    private fun OverPageOf(route: String, page: @Composable () -> Unit, title: String, sub: String?, content: @Composable () -> Unit) = Page(route) {
        Box(Modifier.fillMaxSize()) {
            page()
            Box(Modifier.fillMaxSize().background(NextColors.Scrim))
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = NextSpace.SheetRadius, topEnd = NextSpace.SheetRadius))
                    .background(NextColors.Sheet).padding(start = 20.dp, end = 20.dp, top = 34.dp, bottom = 24.dp),
            ) {
                androidx.compose.material3.Text(title, style = NextType.SheetTitle, color = NextColors.Text)
                if (sub != null) androidx.compose.material3.Text(sub, style = NextType.Value, color = NextColors.Text2, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(16.dp))
                content()
            }
        }
    }

    // BG-1: the saved problem reports: the list, none yet, and one open (its sheet drawn in a plain frame).
    private class MockProblems(n: Int) : ProblemStore {
        private val text = "MyPlay problem snapshot\nTaken: 2026-12-19 01:55:22\nMyPlay: 0.1.82 (182)\nAndroid: 15 (SDK 35), Google Pixel 8\nCar screen: Music\n\n" +
            "Log, the last 3 minutes (4 lines; anything that looked personal taken out):\n01:53:40 car audio: AAudio\n01:54:02 audio focus: car answered GAIN\n" +
            "01:55:10 lyrics: not found (412 ms)\n01:55:21 button KEYCODE_F2 press: Something went wrong"
        private val all = (0 until n).map { i -> net.prototux.aare.ProblemSnapshot.Saved(java.io.File("myplay-problem-$i.txt"), 1797645322000L - i * 7_200_000L) }
        override fun list() = all
        override fun read(saved: net.prototux.aare.ProblemSnapshot.Saved) = if (saved == all.getOrNull(1)) text.replace("Music", "Settings") else text
        override fun delete(saved: net.prototux.aare.ProblemSnapshot.Saved) = false
        override fun share(saved: net.prototux.aare.ProblemSnapshot.Saved) = Unit
    }

    @Test fun moreProblems() = paparazzi.snapshot { Page("more/diagnostics/problems") { NextProblemsPage(MockProblems(3)) } }
    // Apps > DJ: counted and partly checked; and all music without the music permission.
    private class MockDjSongs(private val ok: Boolean) : net.prototux.aare.dj.DjSongs {
        override fun allowed() = ok
        override fun sources(picked: List<android.net.Uri>) = listOf(net.prototux.aare.dj.DjSource(net.prototux.aare.dj.DjSource.ALL, null, 255))
        override fun songs(source: String) = emptyList<net.prototux.aare.dj.DjSong>()
        override fun art(song: net.prototux.aare.dj.DjSong): ByteArray? = null
    }
    @Test fun appsDj() = paparazzi.snapshot {
        Page("apps/dj") { NextDjPage(MockDjSongs(true), kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjCheckState(true, 212, 40, 5, lastChecked = System.currentTimeMillis() - 3_600_000)), {}, {}, {}, { emptyList() }) }
    }
    @Test fun appsDjSongs() = paparazzi.snapshot {
        fun song(t: String, a: String?) = net.prototux.aare.dj.DjSong(android.net.Uri.parse("content://media/$t"), t, a, 240.0, t)
        val e = net.prototux.aare.dj.DjEntry.Status.READY
        val list = listOf(
            net.prototux.aare.dj.DjEntry(song("Harbour Lights", "The Night Shift"), e, facts = net.prototux.aare.dj.DjFacts(124.0, true, 21, 7, -9f, 348.0)),
            net.prototux.aare.dj.DjEntry(song("Paper Satellites", "Mira Vale"), e, facts = net.prototux.aare.dj.DjFacts(122.0, true, 16, 6, -10f, 301.0, rough = true)),
            net.prototux.aare.dj.DjEntry(song("Slow Weather", "Juno Park"), net.prototux.aare.dj.DjEntry.Status.CHECKING),
            net.prototux.aare.dj.DjEntry(song("Overpass", "Kite District"), net.prototux.aare.dj.DjEntry.Status.TO_CHECK),
            net.prototux.aare.dj.DjEntry(song("Lantern Room (Live)", "Ana Morrow"), net.prototux.aare.dj.DjEntry.Status.CANT_MIX, net.prototux.aare.dj.CantMix.PROTECTED),
            net.prototux.aare.dj.DjEntry(song("Sunday Long Mix", null), net.prototux.aare.dj.DjEntry.Status.CANT_MIX, net.prototux.aare.dj.CantMix.TOO_LONG),
            net.prototux.aare.dj.DjEntry(song("Field Recording 3", null), e, facts = net.prototux.aare.dj.DjFacts(null, false, -1, 3, -20f, 200.0)),
        )
        Page("apps/dj/songs") { NextDjSongsPage({ list }, kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjCheckState()), { _, _ -> }, {}, { _, l -> setOf(l[1].song.id) }) }
    }
    @Test fun appsDjSong() = paparazzi.snapshot {
        val song = net.prototux.aare.dj.DjSong(android.net.Uri.parse("content://media/1"), "Harbour Lights", "The Night Shift", 348.0, "1")
        val entry = net.prototux.aare.dj.DjEntry(song, net.prototux.aare.dj.DjEntry.Status.READY, facts = net.prototux.aare.dj.DjFacts(124.0, true, 21, 7, -9f, 348.0))
        val beats = (348.0 * 124 / 60).toInt()
        val grid = net.prototux.aare.dj.BeatGrid(doubleArrayOf(0.0, 348.0), beats, 4, 16)
        // A made-up loudness line: quiet intro, verses, two peaks, a break and an outro.
        val wave = ByteArray(348 * 50 * 2) { i -> val t = i / 100.0; (60 + 50 * kotlin.math.sin(t * 2.3) * kotlin.math.sin(t * 0.11) + if (t in 90.0..150.0 || t in 220.0..300.0) 80 else 30).toInt().coerceIn(0, 255).toByte() }
        fun b(s: Double) = (s * 124 / 60).toInt() / 4 * 4
        val P = net.prototux.aare.dj.Part.Kind.entries
        val parts = listOf(0.0 to 0, 30.0 to 1, 90.0 to 2, 150.0 to 3, 180.0 to 4, 220.0 to 2, 300.0 to 5, 348.0 to -1).zipWithNext { (s, k), (e, _) ->
            net.prototux.aare.dj.Part(P[k], b(s), b(e) - b(s), 5)
        }
        // Singing in the verses and the peaks, bar by bar (byte 5 of each bar is the voice).
        val barCount = beats / 4
        val bars = net.prototux.aare.dj.Bars(0, ByteArray(barCount * net.prototux.aare.dj.Bars.WIDTH) { i ->
            val bar = i / net.prototux.aare.dj.Bars.WIDTH
            val t = bar * 4 * 60.0 / 124
            if (i % net.prototux.aare.dj.Bars.WIDTH == 5 && (t in 34.0..85.0 || t in 95.0..145.0 || t in 225.0..290.0)) 255.toByte() else 0
        })
        val a = net.prototux.aare.dj.SongAnalysis(348.0, 0.0, 348.0, grid, 0.9f, 21, 7, -9f, emptyList(), wave, bars, parts)
        val others = listOf(net.prototux.aare.dj.DjEntry(net.prototux.aare.dj.DjSong(android.net.Uri.parse("content://media/2"), "Overpass", null, 200.0, "2"), net.prototux.aare.dj.DjEntry.Status.READY))
        Page("apps/dj/song") {
            NextDjSongPage(entry, { _, _ -> a }, { _, _ -> net.prototux.aare.dj.DjSongFix(mixIn = 30.0) }, { _, _, _ -> }, { others },
                kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjPreviewState()), { _, _, _ -> }, {},
                { _, _ -> net.prototux.aare.dj.DjMix.Rating.UP }, { _, _, _ -> }, kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjState(on = true)), { true })
        }
    }
    // DJ-APP stages 4 and 5: sample songs, history and sets.
    private fun djSong(t: String, a: String) = net.prototux.aare.dj.DjSong(android.net.Uri.parse("content://media/$t"), t, a, 240.0, t)
    private val djSongs = listOf(djSong("Harbour Lights", "The Night Shift"), djSong("Paper Satellites", "Mira Vale"), djSong("Overpass", "Kite District"),
        djSong("Glass Engine", "Mira Vale"), djSong("Slow Weather", "Juno Park"))

    @Test fun appsDjHistory() {
        val f = java.io.File.createTempFile("history", null).apply { delete(); deleteOnExit() }
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val h = net.prototux.aare.dj.DjHistory(f).apply {
            val (a, b, c, d, e) = djSongs.map { it.id }
            add(now - day - 600_000, d, a, net.prototux.aare.dj.Move.ECHO_OUT, 32)
            add(now - day, a, e, net.prototux.aare.dj.Move.FADE, 0)
            add(now - 1_500_000, a, b, net.prototux.aare.dj.Move.BASS_SWAP, 64)
            add(now - 1_200_000, b, c, net.prototux.aare.dj.Move.LONG, 128)
            add(now - 900_000, c, d, net.prototux.aare.dj.Move.CUT, 4)
        }
        val ids = h.recent()
        h.rate(ids[3].id, net.prototux.aare.dj.DjMix.Rating.UP)
        h.rate(ids[0].id, net.prototux.aare.dj.DjMix.Rating.DOWN)
        h.rate(ids[1].id, net.prototux.aare.dj.DjMix.Rating.BAD_MIX)
        paparazzi.snapshot {
            Page("apps/dj/history") { NextDjHistoryPage({ h }, { djSongs.associateBy { it.id } }, kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjPreviewState()), { _, _, _ -> }, {}) }
        }
    }

    private inner class MockSets(private val heard: net.prototux.aare.dj.DjPreviewState = net.prototux.aare.dj.DjPreviewState()) : DjSetsData {
        val set = net.prototux.aare.dj.DjSet("1", "Friday drive", "all", djSongs.take(4).map { it.id }, 58 * 60.0)
        override fun all(ctx: android.content.Context) = listOf(set, net.prototux.aare.dj.DjSet("2", "Party · 2 hours", "all", List(31) { "x$it" }, 118 * 60.0))
        override fun songs(ctx: android.content.Context, set: net.prototux.aare.dj.DjSet) = djSongs.take(4)
        override fun ready(ctx: android.content.Context) = djSongs.mapIndexed { i, s ->
            net.prototux.aare.dj.DjEntry(s, net.prototux.aare.dj.DjEntry.Status.READY, facts = net.prototux.aare.dj.DjFacts(124.0, true, 21, listOf(5, 6, 8, 9, 4)[i], -9f, 240.0))
        }
        override fun plan(ctx: android.content.Context, profile: net.prototux.aare.dj.DjProfile, minutes: Int, locked: Map<Int, String>, stop: () -> Boolean) = again(ctx, djSongs.take(4))
        override fun again(ctx: android.content.Context, songs: List<net.prototux.aare.dj.DjSong>): net.prototux.aare.dj.DjPlan {
            val moves = listOf(net.prototux.aare.dj.Move.BASS_SWAP to 64, net.prototux.aare.dj.Move.LONG to 128, net.prototux.aare.dj.Move.ECHO_OUT to 32)
            val keys = listOf(21, 16, 23, 18)
            return net.prototux.aare.dj.DjPlan(songs, songs.zipWithNext().mapIndexed { i, (x, y) ->
                net.prototux.aare.dj.PlannedMix(x.id, y.id, moves[i % 3].first, moves[i % 3].second, keys[i % 4], keys[(i + 1) % 4])
            }, 58 * 60.0)
        }
        override fun save(ctx: android.content.Context, name: String, plan: net.prototux.aare.dj.DjPlan, id: String?) = null
        override fun delete(ctx: android.content.Context, set: net.prototux.aare.dj.DjSet) {}
        override fun play(ctx: android.content.Context, set: net.prototux.aare.dj.DjSet) {}
        override val preview = kotlinx.coroutines.flow.MutableStateFlow(heard)
        override fun hear(ctx: android.content.Context, from: net.prototux.aare.dj.DjSong, to: net.prototux.aare.dj.DjSong) {}
        override fun stopHearing() {}
    }

    @Test fun appsDjStats() = paparazzi.snapshot {
        val bpms = listOf(84.0, 96.0, 104.0, 112.0, 118.0, 122.0, 124.0, 126.0, 128.0, 135.0, 142.0)
        val songs = (0 until 160).map { i ->
            val s = djSong(if (i < djSongs.size) djSongs[i].title else "Song $i", "Artist")
            net.prototux.aare.dj.DjEntry(if (i < djSongs.size) djSongs[i] else s, net.prototux.aare.dj.DjEntry.Status.READY,
                facts = net.prototux.aare.dj.DjFacts(bpms[(i * 7 + i / 3) % bpms.size], true, (i * 5 + i / 4) % 24, 6, -9f, 240.0))
        }
        val ids = djSongs.map { it.id }
        val mixes = listOf(0, 0, 0, 2, 2, 1, 0, 2, 1, 3).mapIndexed { i, k -> net.prototux.aare.dj.DjMix(i.toLong(), 0, ids[k], ids[(k + 1) % 5], net.prototux.aare.dj.Move.LONG, 64) }
        Page("apps/dj/stats") { NextDjStatsPage({ songs }, { mixes }) }
    }

    @Test fun appsDjSets() = paparazzi.snapshot { Page("apps/dj/sets") { NextDjSetsPage(MockSets()) } }
    @Test fun appsDjSet() = paparazzi.snapshot {
        val heard = net.prototux.aare.dj.DjPreviewState(net.prototux.aare.dj.DjPreviewState.What.PLAYING, djSongs[1].id, djSongs[2].id, net.prototux.aare.dj.Move.LONG, 128, 0.45)
        val m = MockSets(heard)
        Page("apps/dj/set") { NextDjSetPage(m, m.set) }
    }
    @Test fun appsDjChecking() = paparazzi.snapshot {
        Page("apps/dj") {
            NextDjPage(MockDjSongs(true), kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjCheckState(true, 70, 1_230, 0, running = true, secondsLeft = 7_400)), {}, {}, {}, { emptyList() })
        }
    }
    @Test fun appsDjLearned() = paparazzi.snapshot {
        val l = net.prototux.aare.dj.DjLearned(34,
            listOf(net.prototux.aare.dj.Learnt(net.prototux.aare.dj.Habit.DROP_SWAP, 0.92f), net.prototux.aare.dj.Learnt(net.prototux.aare.dj.Habit.BASS_SWAP, 0.7f), net.prototux.aare.dj.Learnt(net.prototux.aare.dj.Habit.SHORT_MIXES, 0.58f)),
            listOf(net.prototux.aare.dj.Learnt(net.prototux.aare.dj.Habit.ECHO_OUT, 0.74f), net.prototux.aare.dj.Learnt(net.prototux.aare.dj.Habit.SPEED_JUMPS, 0.52f)), 6, 3, badMixes = 2)
        Page("apps/dj/learned") { NextDjLearnedPage({ l }, {}) }
    }

    @Test fun appsDjPlaying() = paparazzi.snapshot {
        val s = listOf("Night Drive", "Glass Harbour", "Copper Sky", "Low Tide", "Paper Lanterns", "Northbound").map { djSong(it, "Artist") }
        val state = net.prototux.aare.dj.DjState(on = true, playing = true, now = net.prototux.aare.dj.Turn(1, s[0]), upNext = listOf(
            net.prototux.aare.dj.UpNext(s[1], 124.0, 21, net.prototux.aare.dj.Move.DROP, planned = true), net.prototux.aare.dj.UpNext(s[2], 124.0, 21, net.prototux.aare.dj.Move.BASS_SWAP),
            net.prototux.aare.dj.UpNext(s[3], 122.0, 16, net.prototux.aare.dj.Move.FILTER), net.prototux.aare.dj.UpNext(s[4], 126.0, 14, net.prototux.aare.dj.Move.DROP), net.prototux.aare.dj.UpNext(s[5], 128.0, 0, null)))
        Page("apps/dj") {
            NextDjPage(MockDjSongs(true), kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjCheckState(true, 257, 0, 5)), {}, {}, {}, { emptyList() }, { _, _ -> },
                kotlinx.coroutines.flow.MutableStateFlow(state), {}, {})
        }
    }

    @Test fun appsDjImproving() = paparazzi.snapshot {
        Page("apps/dj") {
            NextDjPage(MockDjSongs(true), kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjCheckState(true, 1_300, 0, 4, running = true, toImprove = 1_180, secondsLeft = 5_400)),
                {}, {}, {}, { emptyList() })
        }
    }

    @Test fun appsDjDuplicates() = paparazzi.snapshot {
        fun s(t: String, a: String, sec: Double, n: String) = net.prototux.aare.dj.DjSong(android.net.Uri.parse("content://media/$n"), t, a, sec, n)
        val groups = listOf(
            net.prototux.aare.dj.DjTwinGroup(listOf(s("Harbour Lights", "The Night Shift", 348.0, "h1"), s("Harbour Lights", "The Night Shift", 349.0, "h2"))),
            listOf(s("Overpass", "Kite District", 301.0, "o1"), s("Overpass (Remastered)", "Kite District", 302.0, "o2"), s("Overpass", "Kite District", 300.0, "o3"))
                .let { l -> net.prototux.aare.dj.DjTwinGroup(l, only = l[1].id) },
        )
        Page("apps/dj/songs") {
            NextDjSongsPage({ emptyList() }, kotlinx.coroutines.flow.MutableStateFlow(net.prototux.aare.dj.DjCheckState()), { _, _ -> }, {}, { _, _ -> emptySet() },
                { groups }, { _, _, _ -> }, { _, _ -> }, DjFilter.DUPLICATES)
        }
    }

    @Test fun carLyrics() = paparazzi.snapshot { Page("car/lyrics") { NextLyricsPage() } }

    @Test fun appsDjNoMusic() = paparazzi.snapshot { Page("apps/dj") { NextDjPage(MockDjSongs(false), refresh = {}) } }
    @Test fun moreProblemsNone() = paparazzi.snapshot { Page("more/diagnostics/problems") { NextProblemsPage(MockProblems(0)) } }
    @Test fun moreProblemsOpen() = paparazzi.snapshot {
        val p = MockProblems(3)
        val when_ = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        OverPageOf("more/diagnostics/problems", { NextProblemsPage(p) }, when_.format(p.list().first().atMs), "MyPlay 0.1.82 (182) · Music") {
            ProblemBody(p.read(p.list().first()), {}, {})
        }
    }

    private val preview = BackupPreview(mapOf(BackupArea.DIAL to 1, BackupArea.BUTTONS to 3, BackupArea.LOOK to 6, BackupArea.LYRICS to 2), 1)

    @Test fun moreBackupPreview() = paparazzi.snapshot {
        OverPage(androidx.compose.ui.res.stringResource(net.prototux.aare.R.string.next_backup_preview_label), backupPreviewSub(preview)) { BackupPreviewBody(preview, {}, {}) }
    }
    @Test fun moreBackupNothing() = paparazzi.snapshot {
        val none = BackupPreview(emptyMap(), 0)
        OverPage(androidx.compose.ui.res.stringResource(net.prototux.aare.R.string.next_backup_preview_label), backupPreviewSub(none)) { BackupPreviewBody(none, {}, {}) }
    }
    @Test fun moreBackupNewer() = paparazzi.snapshot {
        OverPage(androidx.compose.ui.res.stringResource(net.prototux.aare.R.string.next_backup_newer_label), null) { BackupNewerBody {} }
    }
    @Test fun moreConnection() = paparazzi.snapshot { Page("more/connection") { NextConnectionPage() } }

    @Test fun advRoot() = paparazzi.snapshot { Page("more/advanced") { NextAdvancedPage() } }
    @Test fun advCertificates() = paparazzi.snapshot { Page("more/advanced/certificates") { NextCertificatesPage() } }
    @Test fun advDeveloper() {
        net.prototux.aare.Settings(paparazzi.context).headUnitServer = true
        paparazzi.snapshot { Page("more/advanced/developer") { NextDeveloperPage() } }
        net.prototux.aare.Settings(paparazzi.context).headUnitServer = false
    }

    @Test fun archRoot() = paparazzi.snapshot { Page("more/archive") { NextArchivePage() } }
    @Test fun archLayouts() = paparazzi.snapshot { Page("more/archive/layouts") { NextOlderLayoutsPage() } }
    @Test fun archKeptBar() = paparazzi.snapshot { Page("more/archive/layouts/bar") { NextKeptPage("more/archive/layouts/bar") } }
    @Test fun aboutPage() = paparazzi.snapshot { Page("more/about") { NextAboutPage() } }

    @Test fun searchReply() = paparazzi.snapshot { Page("car", bare = true) { NextSearch({}, {}, initial = "reply") } }
    @Test fun setupStep1() = paparazzi.snapshot { Page("home", bare = true) { NextSetup {} } }

    @Test fun diagRoot() = paparazzi.snapshot { Page("more/diagnostics") { NextDiagnosticsPage() } }
    @Test fun diagCarCheckStep() {
        CarCheckRun.resetForTest(); CarCheckRun.goTo(4)
        CarCheckRun.add(net.prototux.aare.ui.phone.CheckInput.Key(0, 19, true, false, 0))
        paparazzi.snapshot { Page("more/diagnostics/car-check") { NextCarCheckPage { 100 } } }
        CarCheckRun.resetForTest()
    }
    @Test fun diagCarCheckDone() {
        CarCheckRun.resetForTest(); CarCheckRun.add(net.prototux.aare.ui.phone.CheckInput.Turn(0, 65536, 1, 0)); CarCheckRun.goTo(99)
        paparazzi.snapshot { Page("more/diagnostics/car-check") { NextCarCheckPage { 100 } } }
        CarCheckRun.resetForTest()
    }
    @Test fun diagCarData() = paparazzi.snapshot { Page("more/diagnostics/car-data") { NextCarDataPage() } }
    @Test fun diagLog() {
        listOf("08:12:01 USB attached", "08:12:01 Version 1.7 agreed", "08:12:02 TLS done").forEach { net.prototux.aare.DiagLog.add(it) }
        paparazzi.snapshot { Page("more/diagnostics/log") { NextLogPage() } }
    }
}

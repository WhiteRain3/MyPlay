package net.prototux.aare.ui.phone.next

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.junit.Rule
import org.junit.Test

/**
 * DJ-APP mockups: a rich Apps › DJ, drawn with the phone's own parts and sample data only (invented
 * titles). Not wired to anything: the shapes to agree before building. The phone app has one look, dark.
 */
@OptIn(ExperimentalLayoutApi::class)
class NextDjMockups {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 824, screenHeight = 1830, density = Density.XHIGH, softButtons = false),
        theme = "android:Theme.Material.NoActionBar",
    )

    @Composable
    private fun Shell(route: String, content: LazyListScope.() -> Unit) {
        val owner = object : OnBackPressedDispatcherOwner {
            private val life = LifecycleRegistry.createUnsafe(this as LifecycleOwner).apply { currentState = Lifecycle.State.RESUMED }
            override val lifecycle: Lifecycle get() = life
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
        val list: @Composable (Modifier) -> Unit = { m ->
            LazyColumn(m, contentPadding = PaddingValues(start = NextSpace.Gutter, end = NextSpace.Gutter, bottom = 24.dp), content = content)
        }
        CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) {
            if (route == "apps/dj") NextApp(start = route) { list(Modifier.fillMaxSize()) }
            else Column(Modifier.fillMaxSize().background(NextColors.Bg)) {
                // The pages to come have no routes yet: their top bar drawn as NextApp draws one.
                Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(NextSpace.Target), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = NextColors.Text2)
                    }
                    Text(route.substringAfterLast('/'), style = NextType.PageTitle, color = NextColors.Text, modifier = Modifier.weight(1f))
                    Box(Modifier.size(NextSpace.Target), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Search, null, tint = NextColors.Text2) }
                }
                list(Modifier.weight(1f))
                NextTabBar(NextTab.APPS) {}
            }
        }
    }

    // ---- sample data ----
    private data class S(val title: String, val artist: String, val bpm: Int?, val key: String?, val energy: Int?, val state: String, val why: String? = null)
    private val songs = listOf(
        S("Harbour Lights", "The Night Shift", 124, "8A", 7, "ready"),
        S("Paper Satellites", "Mira Vale", 122, "9A", 6, "ready"),
        S("Overpass", "Kite District", 126, "9B", 8, "ready"),
        S("Slow Weather", "Juno Park", null, null, null, "checking"),
        S("Lantern Room (Live)", "Ana Morrow", null, null, null, "bad", "Protected file: the phone can't open it"),
        S("Sunday Long Mix", "Various", null, null, null, "bad", "Over 20 minutes"),
        S("Field Recording 3", "Unknown", null, null, null, "fade", "No steady beat: plays with a simple fade"),
    )

    @Composable
    private fun StateTag(state: String) = when (state) {
        "ready" -> NextTag("Ready", TagKind.OK)
        "checking" -> NextTag("To check", TagKind.MUTE)
        "fade" -> NextTag("Fade only", TagKind.CAUTION)
        else -> NextTag("Can't mix", TagKind.WARN)
    }

    private fun facts(s: S) = listOfNotNull(s.artist, s.bpm?.let { "$it BPM" }, s.key, s.energy?.let { "energy $it" }).joinToString(" · ")

    @Composable
    private fun SongRow(s: S) {
        NextRow(s.title, icon = Icons.Outlined.MusicNote, disc = if (s.state == "bad") DiscTone.WARN else DiscTone.PLAIN,
            note = RowNote.Help(s.why ?: facts(s)), onClick = {}) {
            if (s.state == "bad") NextButton("Try again", {}, kind = ButtonKind.GHOST, small = true) else StateTag(s.state)
        }
    }

    @Composable
    private fun Progress(done: Float) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(NextColors.Track)) {
            Box(Modifier.fillMaxWidth(done).height(6.dp).clip(RoundedCornerShape(3.dp)).background(NextColors.Ok))
        }
    }

    // ---- 1. Auto DJ, the page's top ----
    @Test fun djHome() = paparazzi.snapshot {
        Shell("apps/dj") {
            item {
                NextCard {
                    NextRow("212 of 257 checked", icon = Icons.Outlined.GraphicEq,
                        note = RowNote.Help("4 can't be mixed · last checked today, 03:10")) {
                        NextButton("Check now", {}, small = true)
                    }
                    Progress(212f / 257f)
                    Spacer(Modifier.height(14.dp))
                }
                NextNote("Checking now uses the battery; while charging it is free", Icons.Outlined.BatteryChargingFull)
                Spacer(Modifier.height(12.dp))
            }
            item {
                NextCard {
                    NextValueRow("Your songs", "257", Icons.AutoMirrored.Outlined.QueueMusic, note = RowNote.Help("4 can't be mixed: see why")) {}
                    NextDivider()
                    NextValueRow("Sets", "2", Icons.Outlined.Album, note = RowNote.Help("Planned in order, ready for the car")) {}
                    NextDivider()
                    NextValueRow("Mix history", null, Icons.Outlined.History, note = RowNote.Help("What played, and how each mix went")) {}
                    NextDivider()
                    NextValueRow("Your music in numbers", null, Icons.Outlined.BarChart) {}
                }
            }
            item { NextSection("How it plays") }
            item {
                NextCard {
                    NextValueRow("Music to play", "All music (257)", Icons.Outlined.Album) {}
                    NextDivider()
                    NextValueRow("Song order", "Smart", Icons.Outlined.Shuffle) {}
                    NextDivider()
                    NextValueRow("Mix style", "Smooth", Icons.Outlined.GraphicEq) {}
                }
            }
        }
    }

    // ---- 2. The library, with reasons ----
    @Composable
    private fun Filters(selected: Int) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All 257", "Ready 212", "To check 40", "Can't mix 4", "Fade only 1").forEachIndexed { i, t -> NextChip(t, i == selected) {} }
        }
    }

    @Composable
    private fun SearchBox() {
        Row(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(NextColors.Surface2).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Search, null, tint = NextColors.Text3)
            Text("Search your songs", style = NextType.Value, color = NextColors.Text3)
        }
    }

    @Test fun djLibrary() = paparazzi.snapshot {
        Shell("apps/dj/Your songs") {
            item { SearchBox(); Spacer(Modifier.height(10.dp)); Filters(0); Spacer(Modifier.height(8.dp)) }
            item { NextCard { songs.forEachIndexed { i, s -> if (i > 0) NextDivider(); SongRow(s) } } }
        }
    }

    @Test fun djLibraryCantMix() = paparazzi.snapshot {
        Shell("apps/dj/Your songs") {
            item { SearchBox(); Spacer(Modifier.height(10.dp)); Filters(3); Spacer(Modifier.height(8.dp)) }
            item {
                NextCard {
                    listOf(
                        S("Lantern Room (Live)", "", null, null, null, "bad", "Protected file: the phone can't open it"),
                        S("Sunday Long Mix", "", null, null, null, "bad", "Over 20 minutes"),
                        S("Voice Memo 12", "", null, null, null, "bad", "MyPlay's check failed on it"),
                        S("Old Rip 04", "", null, null, null, "bad", "Damaged, or a kind of file the phone can't read"),
                    ).forEachIndexed { i, s -> if (i > 0) NextDivider(); SongRow(s) }
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                NextCard {
                    NextRow("Field Recording 3", icon = Icons.Outlined.MusicNote, note = RowNote.Help("No steady beat found: it plays, faded in and out")) {
                        NextTag("Fade only", TagKind.CAUTION)
                    }
                }
            }
            item { NextNote("Songs under 45 seconds aren't listed: too short to mix") }
        }
    }

    // ---- 3. One song ----
    private data class Part(val from: Float, val to: Float, val name: String, val color: Color)
    private val parts = listOf(
        Part(0f, .12f, "Intro", Color(0xFF6B7A90)), Part(.12f, .38f, "Verse", Color(0xFF7FA7D9)), Part(.38f, .55f, "Peak", Color(0xFFE0B35A)),
        Part(.55f, .62f, "Break", Color(0xFF9C8CD9)), Part(.62f, .70f, "Build", Color(0xFF5FC9B8)), Part(.70f, .88f, "Peak", Color(0xFFE0B35A)), Part(.88f, 1f, "Outro", Color(0xFF6B7A90)),
    )

    @Composable
    private fun Wave() {
        Canvas(Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 16.dp, vertical = 12.dp)) {
            val n = 120
            val w = size.width / n
            for (i in 0 until n) {
                val x = i / n.toFloat()
                val part = parts.first { x >= it.from && x <= it.to }
                val loud = (0.35f + 0.65f * ((kotlin.math.sin(i * 0.37) * 0.5 + 0.5) * (if (part.name == "Peak") 1.0 else 0.6)).toFloat())
                val h = size.height * 0.72f * loud
                drawRoundRect(part.color, Offset(i * w + 1, (size.height * 0.72f - h) / 2), Size(w - 2, h), CornerRadius(2f))
            }
            // Vocal bars under the wave.
            listOf(.14f to .34f, .40f to .54f, .68f to .80f).forEach { (a, b) ->
                drawRoundRect(NextColors.Text2, Offset(a * size.width, size.height * 0.86f), Size((b - a) * size.width, 6f), CornerRadius(3f))
            }
            // Mix in and out marks.
            listOf(.12f, .88f).forEach { m -> drawLine(NextColors.Int, Offset(m * size.width, 0f), Offset(m * size.width, size.height * 0.8f), 3f) }
        }
    }

    @Composable
    private fun Tile(value: String, label: String, modifier: Modifier) {
        Column(modifier.clip(RoundedCornerShape(16.dp)).background(NextColors.Surface2).padding(12.dp)) {
            Text(value, style = NextType.Hero, color = NextColors.Text, maxLines = 1)
            Text(label, style = NextType.Help, color = NextColors.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    @Test fun djSong() = paparazzi.snapshot {
        Shell("apps/dj/Harbour Lights") {
            item {
                Text("The Night Shift · 5:48", style = NextType.Value, color = NextColors.Text2, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
                NextCard {
                    Wave()
                    FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        parts.distinctBy { it.name }.forEach { p ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(p.color))
                                Text(p.name, style = NextType.Help, color = NextColors.Text2)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.width(14.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(NextColors.Text2))
                            Text("Singing (estimate)", style = NextType.Help, color = NextColors.Text2)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tile("124", "BPM", Modifier.weight(1f)); Tile("8A", "A minor", Modifier.weight(1f))
                    Tile("7", "Energy", Modifier.weight(1f)); Tile("−9", "LUFS", Modifier.weight(1f))
                }
            }
            item { NextSection("Put it right") }
            item {
                NextCard {
                    NextValueRow("Tempo", "As found: 124", Icons.Outlined.Speed, note = RowNote.Help("Heard at half or double? Try ×2 or ÷2")) {}
                    NextDivider()
                    NextValueRow("Mix in from", "0:42", Icons.Outlined.Timer, note = RowNote.Help("Found: first beat")) {}
                    NextDivider()
                    NextValueRow("Mix out from", "5:06", Icons.Outlined.Timer, note = RowNote.Help("Found: outro")) {}
                    NextDivider()
                    NextValueRow("How often", "Normal", Icons.Outlined.Tune, note = RowNote.Help("Never, normal or more often")) {}
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
                NextButton("Hear a mix into another song", {}, Modifier.fillMaxWidth(), icon = Icons.Outlined.Headphones, kind = ButtonKind.GHOST)
            }
        }
    }

    // ---- 4. Sets, with the planned order ----
    @Composable
    private fun EnergyCurve() {
        Canvas(Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 16.dp, vertical = 10.dp)) {
            val pts = listOf(4, 5, 5, 6, 7, 7, 8, 9, 8, 9)
            val p = Path()
            pts.forEachIndexed { i, e ->
                val x = i / (pts.size - 1f) * size.width
                val y = size.height - (e / 10f) * size.height
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(p, NextColors.Ok, style = Stroke(4f))
        }
    }

    @Composable
    private fun Mix(text: String) {
        Row(Modifier.fillMaxWidth().padding(start = 70.dp, end = 16.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(2.dp).height(18.dp).background(NextColors.Edge2))
            Text(text, style = NextType.Help, color = NextColors.Text3)
        }
    }

    @Composable
    private fun SetSong(n: Int, s: S, locked: Boolean) {
        NextRow("$n. ${s.title}", note = RowNote.Help(facts(s)), lead = {
            Box(Modifier.size(NextSpace.IconDisc), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.DragHandle, null, tint = NextColors.Text3) }
        }) {
            Icon(if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, if (locked) "Locked in place" else "Not locked",
                tint = if (locked) NextColors.Int else NextColors.Text3, modifier = Modifier.size(20.dp))
        }
    }

    @Test fun djSet() = paparazzi.snapshot {
        Shell("apps/dj/New set") {
            item {
                NextCard {
                    NextValueRow("Start with", "Harbour Lights", Icons.Outlined.MusicNote) {}
                    NextDivider()
                    NextValueRow("Length", "1 hour", Icons.Outlined.Timer) {}
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Chill drive", "Steady", "Party", "Build-up").forEachIndexed { i, t -> NextChip(t, i == 3) {} }
                }
            }
            item { NextSection("Planned: 14 songs · 58 min", extra = { NextButton("Plan again", {}, kind = ButtonKind.TEXT, small = true) }) }
            item {
                NextCard {
                    EnergyCurve()
                    NextDivider(0.dp)
                    SetSong(1, songs[0], locked = true)
                    Mix("Bass swap · 16 bars · 8A → 9A")
                    SetSong(2, songs[1], locked = false)
                    Mix("Long blend · 32 bars · 9A → 9B")
                    SetSong(3, songs[2], locked = false)
                    Mix("Echo out · 8 bars · 9B → 10B")
                    SetSong(4, S("Glass Engine", "Mira Vale", 128, "10B", 9, "ready"), locked = false)
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NextButton("Hear it", {}, Modifier.weight(1f), icon = Icons.Outlined.Headphones, kind = ButtonKind.GHOST)
                    NextButton("Save for the car", {}, Modifier.weight(1f))
                }
                NextNote("Drag to reorder; a lock keeps a song in its place")
            }
        }
    }

    // ---- 5. Mix history ----
    @Composable
    private fun Played(time: String, from: String, to: String, how: String, rated: Boolean?) {
        NextRow("$from → $to", note = RowNote.Help("$time · $how"), lead = {
            Box(Modifier.size(NextSpace.IconDisc), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.GraphicEq, null, tint = NextColors.Text2) }
        }) {
            Icon(Icons.Outlined.ThumbUp, "Good mix", tint = if (rated == true) NextColors.Ok else NextColors.Text3, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Icon(Icons.Outlined.ThumbDown, "Bad mix", tint = if (rated == false) NextColors.Warn else NextColors.Text3, modifier = Modifier.size(22.dp))
        }
    }

    @Test fun djHistory() = paparazzi.snapshot {
        Shell("apps/dj/Mix history") {
            item { NextSection("Today, drive home", first = true, extra = { NextButton("Add to a set", {}, kind = ButtonKind.TEXT, small = true) }) }
            item {
                NextCard {
                    Played("18:42", "Harbour Lights", "Paper Satellites", "Bass swap · 16 bars", true)
                    NextDivider()
                    Played("18:47", "Paper Satellites", "Overpass", "Long blend · 32 bars", null)
                    NextDivider()
                    Played("18:53", "Overpass", "Glass Engine", "Quick cut · 4 beats", false)
                }
            }
            item { NextSection("Yesterday") }
            item {
                NextCard {
                    Played("08:05", "Glass Engine", "Harbour Lights", "Echo out · 8 bars", true)
                    NextDivider()
                    Played("08:11", "Harbour Lights", "Slow Weather", "Simple fade", null)
                }
            }
            item { NextNote("Your thumbs stay on this phone and shape later mixes") }
        }
    }

    // ---- 6. Your music in numbers ----
    @Composable
    private fun Bars(labels: List<String>, values: List<Int>) {
        val max = values.max().toFloat()
        Row(Modifier.fillMaxWidth().height(140.dp).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            labels.zip(values).forEach { (l, v) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height((80 * v / max).dp).clip(RoundedCornerShape(4.dp)).background(NextColors.Int.copy(alpha = .75f)))
                    Text(l, style = NextType.Tag, color = NextColors.Text3, maxLines = 1)
                }
            }
        }
    }

    @Test fun djStats() = paparazzi.snapshot {
        Shell("apps/dj/Your music in numbers") {
            item { NextSection("Speed (BPM)", first = true) }
            item { NextCard { Bars(listOf("<90", "90", "100", "110", "120", "130", "140+"), listOf(8, 14, 22, 41, 78, 36, 13)) } }
            item { NextSection("Keys (Camelot wheel, 1–12)") }
            item { NextCard { Bars(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12"), listOf(9, 12, 7, 15, 18, 11, 22, 31, 26, 17, 14, 10)) } }
            item { NextSection("Played most") }
            item {
                NextCard {
                    NextRow("Harbour Lights", icon = Icons.Outlined.MusicNote, note = RowNote.Help("The Night Shift")) { NextValue("23 plays") }
                    NextDivider()
                    NextRow("Overpass", icon = Icons.Outlined.MusicNote, note = RowNote.Help("Kite District")) { NextValue("17 plays") }
                    NextDivider()
                    NextRow("Paper Satellites", icon = Icons.Outlined.MusicNote, note = RowNote.Help("Mira Vale")) { NextValue("15 plays") }
                }
            }
        }
    }
}

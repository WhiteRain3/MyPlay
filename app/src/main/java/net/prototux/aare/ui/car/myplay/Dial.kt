package net.prototux.aare.ui.car.myplay

import androidx.core.content.edit
import net.prototux.aare.Settings

/**
 * DE-1 (the owner: the pad is editable, the dial isn't): ORBIT's dial, one place per pad direction
 * and one in the middle (the push), each set to any world, Audiobooks, the lyrics, home, a phone app
 * or nothing. The defaults are the dial as it was: up Navigate (the maps app), right Calls, down
 * Settings, left Music, the middle Apps. Pure, apart from the setting.
 */
enum class DialSlot(val id: String) { UP("up"), RIGHT("right"), DOWN("down"), LEFT("left"), CENTRE("centre") }

sealed interface DialTarget {
    val id: String

    data class Of(val world: World) : DialTarget { override val id get() = "world:${world.id}" }
    /** MyPlay's audiobooks (AB-1), as their media app. */
    data object Audiobooks : DialTarget { override val id get() = "audiobooks" }
    /** The Music world with the lyrics open (LY-1; parked only, else the Music world). */
    data object Lyrics : DialTarget { override val id get() = "lyrics" }
    /** Back to the home. */
    data object Home : DialTarget { override val id get() = "home" }
    /** An app of the car's app grid, by its id there ("media:…", "car:…", "phone:…"). */
    data class App(val appId: String) : DialTarget { override val id get() = "app:$appId" }
    data object Nothing : DialTarget { override val id get() = "nothing" }
    /** BO-1: the car screen dark until the next key, knob turn or touch. */
    data object Blackout : DialTarget { override val id get() = "blackout" }
    /** SB-1: the Sub sheet (AudiSub's sub); nothing while AudiSub isn't connected. */
    data object Sub : DialTarget { override val id get() = "sub" }
    /** SB-2: the sub on or off in one press. */
    data object SubToggle : DialTarget { override val id get() = "sub_toggle" }

    /** DJ: Auto DJ's screen. */
    data object Dj : DialTarget { override val id get() = "dj" }

    companion object {
        fun byId(id: String?): DialTarget? {
            val s = id?.trim() ?: return null
            return when {
                s.startsWith("world:") -> World.entries.firstOrNull { it.id == s.removePrefix("world:") }?.let(::Of)
                s.startsWith("app:") -> s.removePrefix("app:").takeIf { it.isNotBlank() }?.let(::App)
                s == "audiobooks" -> Audiobooks
                s == "lyrics" -> Lyrics
                s == "home" -> Home
                s == "nothing" -> Nothing
                s == "blackout" -> Blackout
                s == "sub" -> Sub
                s == "sub_toggle" -> SubToggle
                s == "dj" -> Dj
                else -> null
            }
        }
    }
}

object Dial {
    val DEFAULT: Map<DialSlot, DialTarget> = mapOf(
        DialSlot.UP to DialTarget.Of(World.NAVIGATE),
        DialSlot.RIGHT to DialTarget.Of(World.CALLS),
        DialSlot.DOWN to DialTarget.Of(World.SETTINGS),
        DialSlot.LEFT to DialTarget.Of(World.MUSIC),
        DialSlot.CENTRE to DialTarget.Of(World.APPS),
    )

    /** The ring's order round the dial (the knob's turn), the middle apart. */
    val ROUND = listOf(DialSlot.UP, DialSlot.RIGHT, DialSlot.DOWN, DialSlot.LEFT)

    /** "up=world:navigate;centre=app:media:…"; anything unknown skipped; missing places take the default. */
    fun decode(s: String?): Map<DialSlot, DialTarget> {
        val stored = s.orEmpty().split(';').mapNotNull { e ->
            // The value may hold ':' and '=' itself (an app id): split at the first '=' only.
            val i = e.indexOf('=')
            if (i <= 0) return@mapNotNull null
            val slot = DialSlot.entries.firstOrNull { it.id == e.substring(0, i).trim() } ?: return@mapNotNull null
            val target = DialTarget.byId(e.substring(i + 1)) ?: return@mapNotNull null
            slot to target
        }.toMap()
        return DEFAULT + stored
    }

    fun encode(m: Map<DialSlot, DialTarget>): String =
        DialSlot.entries.joinToString(";") { s -> "${s.id}=${(m[s] ?: DialTarget.Nothing).id}" }

    /** [a] and [b] trade places. */
    fun swap(m: Map<DialSlot, DialTarget>, a: DialSlot, b: DialSlot): Map<DialSlot, DialTarget> {
        val full = DEFAULT + m
        return full + mapOf(a to full.getValue(b), b to full.getValue(a))
    }

    /** The knob's cycle: round the dial, then the middle again (the Reviewer: the push's place stays reachable). */
    private val KNOB = ROUND + DialSlot.CENTRE

    /** The place the knob turns to from [from] by [steps]: from the middle, forward is up and back is left. */
    fun turn(from: DialSlot, steps: Int): DialSlot {
        val i = KNOB.indexOf(from)
        return KNOB[(i + steps).mod(KNOB.size)]
    }

    /** The pad's direction for a place round the dial. */
    fun slotOfPad(index: Int): DialSlot? = ROUND.getOrNull(index)

    /** Every target a place can be given: the worlds, Audiobooks, the lyrics, home, Blackout, nothing, then [apps] (id, label). */
    fun choices(appIds: List<String>): List<DialTarget> =
        World.entries.map { DialTarget.Of(it) } + listOf(DialTarget.Audiobooks, DialTarget.Lyrics, DialTarget.Home, DialTarget.Blackout, DialTarget.Sub, DialTarget.SubToggle, DialTarget.Dj, DialTarget.Nothing) +
            appIds.map { DialTarget.App(it) }
}

/** DE-1: the dial's places. Backed up; the default is the dial as it was. */
const val KEY_DIAL = "myplay_dial"
var Settings.myplayDial: Map<DialSlot, DialTarget>
    get() = Dial.decode(prefs.getString(KEY_DIAL, null))
    set(v) = prefs.edit { putString(KEY_DIAL, Dial.encode(v)) }

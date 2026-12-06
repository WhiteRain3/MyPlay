package net.prototux.aare.host

/**
 * VA-5: a video on the car screen in the real app (never the phone's screen mirrored): a link
 * shared to "Play on car" on the phone, or "Open on car" from the car's music panel for the
 * video app that is playing. Pure parts here; [CarRuntime.openVideo] does it.
 */
object CarVideo {
    /** A link to open in [packageName] on the car screen; null [link]: just the app. [atMs]: when asked (elapsedRealtime). */
    data class Link(val packageName: String, val link: String?, val atMs: Long = 0)

    /** VA-12: how long a link waits (driving) before it is dropped, so it can't open much later. */
    const val WAIT_MS = 10 * 60_000L

    private val URL = Regex("""(?:https?://|vnd\.youtube:)[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val YOUTUBE_HOSTS = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")
    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")

    /** The first link in shared [text] ("Watch this: https://youtu.be/…"), trimmed of closing punctuation. */
    fun linkIn(text: String?): String? = text?.let { URL.find(it)?.value?.trimEnd('.', ',', ')', ']', '!', '?') }

    /** Whether [link] is a YouTube video or page. */
    fun isYouTube(link: String): Boolean {
        if (link.startsWith("vnd.youtube:", ignoreCase = true)) return true
        val host = link.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
        return host in YOUTUBE_HOSTS
    }

    /**
     * Which app opens [link] on the car: the YouTube app for a YouTube link ([youTubeApp]), else the
     * first of the apps allowed on the car screen ([allowed]) that opens it ([handlers], in the
     * phone's order). Null when none of them can.
     */
    fun appFor(link: String, youTubeApp: String?, allowed: Set<String>, handlers: List<String>): String? =
        if (isYouTube(link)) youTubeApp?.takeIf { it in allowed }
        else handlers.firstOrNull { it in allowed }

    /**
     * VA-6: a link to the video a media session is playing, from its media id when that is a
     * YouTube video id (or already a link); null when it says nothing usable.
     */
    fun linkForMediaId(mediaId: String?): String? {
        val id = mediaId?.trim().orEmpty()
        if (id.isEmpty()) return null
        if (linkIn(id) == id) return id
        return if (VIDEO_ID.matches(id)) "https://youtu.be/$id" else null
    }

    /** LB-4: how far the wheel's next jumps on in a video app's video. */
    const val JUMP_ON_MS = 30_000L
    /** LB-4: how far the wheel's previous jumps back. */
    const val JUMP_BACK_MS = 10_000L

    /**
     * LB-4: where the wheel's next ([forward]) or previous should jump to in the video playing, or
     * null for the usual next or last video: when the owner hasn't chosen to [jump], the playing app
     * isn't a [videoApp] on the car, or it [canSeek] not. Never before the start, nor past
     * [durationMs] when that is known (0: a live stream, no end known).
     */
    fun wheelJump(jump: Boolean, videoApp: Boolean, canSeek: Boolean, positionMs: Long, durationMs: Long, forward: Boolean): Long? {
        if (!jump || !videoApp || !canSeek) return null
        val to = if (forward) positionMs + JUMP_ON_MS else positionMs - JUMP_BACK_MS
        val atLeast0 = to.coerceAtLeast(0)
        return if (durationMs > 0) atLeast0.coerceAtMost(durationMs) else atLeast0
    }

    /** LB-2: below this, "where the phone was" is the start anyway; no time is added. */
    const val MIN_START_MS = 5_000L

    /**
     * LB-2: where a session's video is now, in ms: its last [positionMs], moved on by the time since
     * [sampledAtMs] while [playing]; never past [durationMs] when that is known.
     */
    fun positionNow(positionMs: Long, sampledAtMs: Long, playing: Boolean, durationMs: Long, nowMs: Long): Long {
        val moved = if (playing && sampledAtMs > 0) (nowMs - sampledAtMs).coerceAtLeast(0) else 0
        val at = (positionMs + moved).coerceAtLeast(0)
        return if (durationMs > 0) at.coerceAtMost(durationMs) else at
    }

    /**
     * LB-2: [link] to start at [positionMs] when it is a YouTube link with no start time of its own
     * (YouTube's `t`, in whole seconds); else [link] as it is. Under [MIN_START_MS]: as it is.
     */
    fun startingAt(link: String, positionMs: Long): String {
        if (positionMs < MIN_START_MS || !isYouTube(link) || startSeconds(link) != null) return link
        if (link.startsWith("vnd.youtube:", ignoreCase = true)) return link
        val fragment = link.substringAfter('#', "")
        val base = link.substringBefore('#')
        val sep = if ('?' in base) '&' else '?'
        return base + sep + "t=" + (positionMs / 1000) + (if (fragment.isNotEmpty()) "#$fragment" else "")
    }

    private val START = Regex("""^(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s?)?$""")

    /**
     * LB-2: a YouTube link's own start time in seconds (`t=95`, `t=95s`, `t=1m35s`, `t=1h2m3s`,
     * or `start=95`); null when it has none or [link] isn't YouTube.
     */
    fun startSeconds(link: String): Long? {
        if (!isYouTube(link)) return null
        val query = link.substringBefore('#').substringAfter('?', "")
        val value = query.split('&').firstNotNullOfOrNull { part ->
            val k = part.substringBefore('=')
            if ((k == "t" || k == "start") && '=' in part) part.substringAfter('=') else null
        } ?: return null
        if (value.isEmpty()) return null
        val m = START.matchEntire(value.lowercase()) ?: return null
        val (h, min, sec) = m.destructured
        if (h.isEmpty() && min.isEmpty() && sec.isEmpty()) return null
        return (h.toLongOrNull() ?: 0) * 3600 + (min.toLongOrNull() ?: 0) * 60 + (sec.toLongOrNull() ?: 0)
    }
}

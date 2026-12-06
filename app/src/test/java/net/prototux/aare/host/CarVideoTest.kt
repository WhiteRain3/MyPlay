package net.prototux.aare.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** VA-5, VA-6: which link a share carries, which app opens it on the car, and the playing video's link. */
class CarVideoTest {
    @Test fun theLinkInSharedText() {
        assertEquals("https://youtu.be/dQw4w9WgXcQ?si=abc", CarVideo.linkIn("Watch this! https://youtu.be/dQw4w9WgXcQ?si=abc"))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", CarVideo.linkIn("(https://www.youtube.com/watch?v=dQw4w9WgXcQ)."))
        assertEquals("vnd.youtube:dQw4w9WgXcQ", CarVideo.linkIn("vnd.youtube:dQw4w9WgXcQ"))
        assertNull(CarVideo.linkIn("no link here"))
        assertNull(CarVideo.linkIn(null))
    }

    @Test fun youTubeLinks() {
        assertTrue(CarVideo.isYouTube("https://youtu.be/x"))
        assertTrue(CarVideo.isYouTube("https://m.youtube.com/watch?v=x"))
        assertTrue(CarVideo.isYouTube("vnd.youtube:x"))
        assertFalse(CarVideo.isYouTube("https://notyoutube.com/watch?v=x"))
        assertFalse(CarVideo.isYouTube("https://example.com/youtube.com"))
    }

    @Test fun theAppThatOpensIt() {
        val morphe = "app.morphe.android.youtube"
        val box = "com.movieboxpro.android"
        val allowed = setOf(morphe, box)
        assertEquals(morphe, CarVideo.appFor("https://youtu.be/x", morphe, allowed, listOf("com.google.android.youtube", morphe)))
        assertNull("the YouTube app is not allowed on the car", CarVideo.appFor("https://youtu.be/x", "com.google.android.youtube", allowed, emptyList()))
        assertEquals(box, CarVideo.appFor("https://moviebox.example/v/1", morphe, allowed, listOf("com.android.chrome", box)))
        assertNull("only a browser opens it", CarVideo.appFor("https://example.com", morphe, allowed, listOf("com.android.chrome")))
    }

    @Test fun thePlayingVideosLink() {
        assertEquals("https://youtu.be/dQw4w9WgXcQ", CarVideo.linkForMediaId("dQw4w9WgXcQ"))
        assertEquals("https://youtu.be/abc", CarVideo.linkForMediaId("https://youtu.be/abc"))
        assertNull("not a video id", CarVideo.linkForMediaId("root/recent/42"))
        assertNull(CarVideo.linkForMediaId(null))
        assertNull(CarVideo.linkForMediaId(" "))
    }
    // LB-2: a shared link keeps its own start time; the playing video opens where the phone was.

    @Test fun sharedLinksKeepTheirStartTime() {
        assertEquals("https://youtu.be/dQw4w9WgXcQ?t=95", CarVideo.linkIn("Look at this https://youtu.be/dQw4w9WgXcQ?t=95."))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1m35s", CarVideo.linkIn("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1m35s!"))
        assertEquals(95L, CarVideo.startSeconds("https://youtu.be/dQw4w9WgXcQ?t=95"))
        assertEquals(95L, CarVideo.startSeconds("https://youtu.be/dQw4w9WgXcQ?si=abc&t=95s"))
        assertEquals(95L, CarVideo.startSeconds("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1m35s"))
        assertEquals(3723L, CarVideo.startSeconds("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1h2m3s"))
        assertEquals(40L, CarVideo.startSeconds("https://www.youtube.com/embed/dQw4w9WgXcQ?start=40"))
        assertNull(CarVideo.startSeconds("https://youtu.be/dQw4w9WgXcQ"))
        assertNull(CarVideo.startSeconds("https://youtu.be/dQw4w9WgXcQ?t="))
        assertNull(CarVideo.startSeconds("https://youtu.be/dQw4w9WgXcQ?t=soon"))
        assertNull("only YouTube's t", CarVideo.startSeconds("https://example.com/v?t=95"))
        assertNull("a fragment isn't the query", CarVideo.startSeconds("https://youtu.be/dQw4w9WgXcQ#t=95"))
    }

    @Test fun shortsAndLiveAreYouTube() {
        assertTrue(CarVideo.isYouTube("https://youtube.com/shorts/dQw4w9WgXcQ?si=abc"))
        assertTrue(CarVideo.isYouTube("https://www.youtube.com/live/dQw4w9WgXcQ"))
        assertTrue(CarVideo.isYouTube("https://music.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("https://youtube.com/shorts/dQw4w9WgXcQ", CarVideo.linkIn("Short: https://youtube.com/shorts/dQw4w9WgXcQ"))
    }

    @Test fun thePlayingVideoStartsWhereThePhoneWas() {
        assertEquals("https://youtu.be/dQw4w9WgXcQ?t=95", CarVideo.startingAt("https://youtu.be/dQw4w9WgXcQ", 95_400))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=95", CarVideo.startingAt("https://www.youtube.com/watch?v=dQw4w9WgXcQ", 95_000))
        assertEquals("https://youtu.be/dQw4w9WgXcQ?t=95#x", CarVideo.startingAt("https://youtu.be/dQw4w9WgXcQ#x", 95_000))
        assertEquals("near the start: as it is", "https://youtu.be/dQw4w9WgXcQ", CarVideo.startingAt("https://youtu.be/dQw4w9WgXcQ", 4_999))
        assertEquals("its own time wins", "https://youtu.be/dQw4w9WgXcQ?t=10", CarVideo.startingAt("https://youtu.be/dQw4w9WgXcQ?t=10", 95_000))
        assertEquals("not YouTube", "https://example.com/v", CarVideo.startingAt("https://example.com/v", 95_000))
        assertEquals("vnd.youtube:dQw4w9WgXcQ", CarVideo.startingAt("vnd.youtube:dQw4w9WgXcQ", 95_000))
    }

    @Test fun wherePlaybackIsNow() {
        assertEquals("playing: moved on", 13_000L, CarVideo.positionNow(10_000, 1_000, true, 0, 4_000))
        assertEquals("paused: where it stopped", 10_000L, CarVideo.positionNow(10_000, 1_000, false, 0, 4_000))
        assertEquals("never past the end", 12_000L, CarVideo.positionNow(10_000, 1_000, true, 12_000, 9_000))
        assertEquals("a clock going back moves nothing", 10_000L, CarVideo.positionNow(10_000, 5_000, true, 0, 4_000))
        assertEquals("no sample time", 10_000L, CarVideo.positionNow(10_000, 0, true, 0, 4_000))
    }
    // LB-4: the wheel's next and previous in a video app's video.

    @Test fun theWheelJumpsWhenChosen() {
        assertEquals(130_000L, CarVideo.wheelJump(true, true, true, 100_000, 600_000, forward = true))
        assertEquals(90_000L, CarVideo.wheelJump(true, true, true, 100_000, 600_000, forward = false))
    }

    @Test fun theWheelGoesToTheNextVideoOtherwise() {
        assertNull("not chosen (the default)", CarVideo.wheelJump(false, true, true, 100_000, 600_000, forward = true))
        assertNull("a music app", CarVideo.wheelJump(true, false, true, 100_000, 600_000, forward = true))
        assertNull("can't seek", CarVideo.wheelJump(true, true, false, 100_000, 600_000, forward = false))
    }

    @Test fun theJumpStaysInTheVideo() {
        assertEquals("not before the start", 0L, CarVideo.wheelJump(true, true, true, 4_000, 600_000, forward = false))
        assertEquals("not past the end", 600_000L, CarVideo.wheelJump(true, true, true, 590_000, 600_000, forward = true))
        assertEquals("live: no end known", 130_000L, CarVideo.wheelJump(true, true, true, 100_000, 0, forward = true))
    }
}

# YT-1: the "bluish overlay" on YouTube

The owner opened YouTube in MyPlay and saw "a bluish overlay on top of it, filter maybe".

Cause: over a phone app on the car screen, the knob's stop (`MirroredKeyStop`) lies over the whole app
and holds the car focus from the moment the app opens (VA-3). Its focus look (`carFocusHighlight`)
draws a 30 % "veil" under the content, meant to make the ring read on a button filled with the accent
colour. The stop has no content of its own, so the veil covered the app's whole picture: once the
knob or a key had been used, a tint of the theme's colour over the video. Not the map colour filter
(maps only), not Blackout, not the lyrics card, not the parked-only cover.

Fix: the stop's highlight without the veil (`carFocusHighlight(shape, veil = false)`): the thin rings
round the app stay, to show the knob is in the app; the picture is drawn as it is.

`mirrored-stop-before-after.png` (`MirroredStopTintTest`, 1280x720): a stand-in frame (black, white,
red, grey) under the stop with the car focus on it; before on the left, after on the right; night above,
day below. The test asserts every stripe's colour comes through exactly, day and night.

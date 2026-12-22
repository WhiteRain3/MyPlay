# ET-2: the route's time never goes out of frame

The owner (with Waze): the time left and arrival "just goes out of frame". Drawn by `TripTimeScreensTest`
(Robolectric, 1280x720, the largest text size, 130 %), with long but real values:
"1 h 47 min" left, arriving 11:42 PM (12 h), and "23 h 59 min" left, arriving 23:59 (24 h).

`<face>-before-after.png`: before (0.1.83) on the left, after on the right; rows: 12 h night, 12 h day,
24 h night, 24 h day. `after-*.png`: the after pictures full size.

| Face | Before | After |
|---|---|---|
| ORBIT speed disc (bottom left) | two lines under the speed; the arrival sat on the ring, out of the disc at the bottom | one line measured at its own height in the ring: whole, compact ("1h 47m · 11:42 PM"), smaller down to 18 sp, else the time left alone |
| ORBIT plain hub | the second line was never fitted ("23 h 59 min" could run into the ring) | measured: compact, then smaller down to 18 sp |
| DECK trip line | "time left · distance" beside the arrival, never fitted | beside it while it fits (compact first), else under it, then smaller down to 18 sp, then the time left alone |
| Maps app's trip card (Waze's screen) | the arrival and "time left · distance" never fitted | each line measured into the card: compact, smaller down to 18 sp, then the time left alone; the colours kept |

The test asserts, for every face, both routes and a 2-day route, at 100 % and 130 % text: every text in the
face's part is drawn whole (its own width fits the width it has), has no "…", stays inside its part and the
screen, and, on ORBIT, inside the ring's inner circle.

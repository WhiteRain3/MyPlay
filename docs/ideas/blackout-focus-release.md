# Blackout: a real "screen off" by giving video focus back? (BO-1 follow-up)

BO-1 (0.1.80) ships Blackout as a pure black frame: the projection keeps running and only the
picture is black. The dispatcher asked whether a real "off" is possible: releasing projection video
focus so the car takes its screen back. This note is from our protocol code and docs only. Nothing
here has been tried in a car.

## What the protocol offers

`VideoFocusRequestNotification` (phone to head unit) carries a `mode` and a `reason`:

- modes: `PROJECTED`, `NATIVE`, `NATIVE_TRANSIENT`, `PROJECTED_NO_INPUT_FOCUS`
- reasons: `UNKNOWN`, `PHONE_SCREEN_OFF`, `LAUNCH_NATIVE`

No mode means "screen off". `NATIVE` means the head unit shows **its own UI** (its home, radio,
car settings, or its own map), not a dark screen.

## What MyPlay already does with it

- `VideoChannel.requestNativeFocus()` sends `NATIVE` with reason `LAUNCH_NATIVE`. It is shipped as
  "exit to car": Home held, the Radio key, and the Exit tile (`CarSession.exitToCar`).
- When the car answers with a native focus notification, `VideoChannel.setFocus` stops the stream,
  and starts it fresh when projected focus comes back. Some head units throw their decoder away
  (LG GEN5, #109), and this already handles that. `CarSession` pauses the encoder, and its stall
  check is re-timed.
- So the "release" path is real, shipped and link-safe: the session stays up while the car shows
  its own screen.

## Why it doesn't fit Blackout as asked

1. **It isn't dark.** The car shows its own screen, which is usually brighter and busier than ours.
   The owner would then need the car's own "screen off" (Audi MMI has one in its menu) on top.
2. **Our input stops.** With native focus, the car's keys and knob go to the car's own UI, not to
   us. So "any key wakes Blackout" can't hold. Coming back is through the car's Android Auto entry
   (or its projection key). We can ask for `PROJECTED` again (`requestProjectedFocus`, already used
   as the "no answer" retry), but head units may ignore a projected request they didn't start.
3. **`PHONE_SCREEN_OFF` is unknown ground.** The reason exists in the protocol, but nothing in our
   code or docs says what a head unit does with it. Some may show a placeholder, some nothing, some
   may refuse. It would be a first try in the car, which is against "don't risk the session".

## Cost while dark (what 0.1.80 does instead)

- Nothing under the black is drawn: the car screen's root skips drawing its content while dark.
  The screen stays composed, so it comes back exactly as it was.
- The encoder is **not** paused. It is configured to repeat the last frame every 200 ms on a still
  screen, so the car's decoder never starves. `CarSession`'s stall check would otherwise see
  silence and redraw. A repeated black frame costs very little.
- Things still moving under the black (a maps app's surface, an animation) can still make frames.
  They are black frames, and cheap to encode.

## Possible follow-up (not planned)

An option, off by default, for "Blackout hands the screen to the car". It would use the existing
`exitToCar()` (shipped and link-safe), with the car's projection entry as the way back. It is worth
trying once in the car, only if the owner wants the car's own screen-off. Its wake rules would
differ from Blackout's (no wake by our keys), so it would need its own name and notes.

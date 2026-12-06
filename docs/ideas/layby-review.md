# Ideas from a look at Layby (2026-12-06)

What this is: a short skim of Layby (github.com/WhiteRain3/layby, a fork of macchinina/layby),
read for ideas that would make what MyPlay already has better. Ideas only, written here in my own
words. No code, assets or text were taken from it, and none should be: it is MIT, and the owner
wants no MIT obligations. If any of these is built, write it fresh from MyPlay's own code.

Left out on purpose (the owner doesn't want them): lyrics, phone videos. Also left out as not
MyPlay's kind of thing: web players, live TV, audiobooks, sports fixtures, ad blocking, a VPN, and
Layby's anonymous usage statistics. Those statistics are on by default, and MyPlay sends nothing.

Nothing here is built. The dispatcher decides.

## Send to car (PlayOnCarActivity, CarVideo)

1. **LB-1: accept "Open with" as well as "Share".**
   - MyPlay's share target takes only SEND text/plain.
   - Layby also takes a VIEW of a link, so it shows in the "Open with…" chooser.
   - For MyPlay this would be a VIEW filter for the YouTube hosts only, never for every web link,
     so MyPlay doesn't take over the browser.
   - It should go through the same `CarVideo.linkIn`, `appFor` and parked checks as a shared link.
   - Small. Risk: Android may then offer MyPlay as a default for YouTube links. That needs
     `autoVerify` off and a low priority.
2. **LB-2: keep the start time of a shared link.**
   - A shared `youtu.be/…?t=95` or `watch?v=…&t=1m35s` should start at that point on the car.
   - Check that `openVideo` passes the whole link, `t` included, to the video app, and that
     Shorts and `/live/` links count as YouTube in `isYouTube`.
   - A unit test per link shape would cover it. Very small.
3. **LB-3: a link sent while no car is connected.**
   - Layby holds a link shared before the car screen is up and opens it when the screen comes.
   - MyPlay has `VideoLinkGate` and its 10-minute window. Check that the same holds when the
     share comes before the car session starts, not only while it runs.
   - If it doesn't, keep the one pending link in memory only, for the same 10 minutes. Never save
     it to disk: it can be private.

## Sound only while driving (SoundOnlyTile, CarRuntime)

4. **LB-4: steering-wheel skip means "jump in the video".**
   - Layby maps next and previous (and fast-forward and rewind) to a jump of 30 s forward and
     10 s back while a video plays.
   - In MyPlay's sound-only mode, next and previous go to the hosted app's media session. For
     YouTube that skips to the next video, which is surprising when you only meant to skip an
     intro.
   - Idea: a per-owner choice, "Wheel next/previous in video apps: next video / jump 30 s and
     10 s". The jump would be done with `seekTo(position ± n)` on the app's media controller,
     when it reports a position.
   - Default unchanged. Small to medium.
5. **LB-5: start moving and stop with hysteresis.**
   - Layby counts as driving above about 7 km/h and as stopped only below about 1 km/h.
   - MyPlay's `ParkedBySpeed` already waits 3 s under 1 km/h before "parked", which covers the
     same jitter. Nothing to do. Noted only so nobody adds it twice.

## Phone mirror (MirrorPanel, ProjectionDisplay)

6. **LB-6: one projection consent, re-pointed.**
   - Layby makes its virtual display once per screen-share permission. When the car screen goes
     away and comes back in the same session (for example after a switch to Maps), it moves the
     display to the new surface instead of asking again.
   - MyPlay's ProjectionDisplay already swaps surfaces for screenshots. Check that a
     car-screen detach and reattach in one session (Maps and back) keeps the mirror's consent and
     doesn't show the phone's "start recording?" prompt again.
   - If it does show the prompt again, that is a real annoyance worth fixing. Needs a car test.
7. **LB-7: a late "projection stopped" from an old session.**
   - Layby ignores a stop callback that belongs to an earlier projection, so it can't end the new
     one.
   - Worth a look at MyPlay's MediaProjection callback, so that a stale `onStop` can't tear down
     a fresh mirror. Code review only.
8. **LB-8: "Stop" from the notification ends at once.**
   - Layby notes that on newer Android a screen-share service can't re-announce itself as
     foreground without a fresh permission. So its notification's Stop ends the service right
     away, with no second `startForeground`.
   - Check MyPlay's mirror stop path for the same trap on Android 14 and newer.

## Steering-wheel buttons (ButtonTable, CarInputs)

9. **LB-9: covered by LB-4.** Layby's button mapping beyond the media keys is thinner than
   MyPlay's ButtonTable and learned buttons. The only new idea is the jump-in-video choice.

## Drive view (the ORBIT skin's driving screen, CarData)

10. **LB-10: fewer redraws while moving.**
    - Layby drops its drive view to about 4 frames a second while moving, since the car sends its
      speed about once a second. While parked it draws at full rate.
    - Idea: check whether MyPlay's driving screen redraws on every frame or animation while
      moving. If it does, update only when a car value changes. That saves phone battery and heat,
      and the phone-hot notice already exists.
    - Medium: Compose recomposition audit.
11. **LB-11: trip distance and drive time on the drive view.**
    - Layby adds up distance from the car's speed and shows the trip and the time since moving
      began.
    - MyPlay has the odometer and the car's own trip in CarData, and a drive-summary log line.
      Idea: an optional "this drive: 12 km · 18 min" line on the drive view, from the same numbers
      as the drive summary.
    - Kept on the phone only, nothing stored past the session.
12. **LB-12: fuel or battery and range where the car gives them.**
    - CarDataScreen already shows fuel percent and range. Idea: when the car reports range, the
      drive view could show "Range 230 km" in small type, and turn amber at the car's own "low"
      flag.
    - Only from the car's data, never estimated.

## Install help (not asked, small)

13. **LB-13: Android Auto's "rejected apps" memory.**
    - Layby's install guide says Android Auto remembers an app it once rejected, so the fix is:
      uninstall, clear Android Auto's cache, reinstall.
    - If MyPlay's help or diagnostics don't say this, a line in our own words would save a support
      round. Text only.

## Suggested order, if any

LB-2 (tests only) → LB-6, LB-7, LB-8 (checks, likely small fixes) → LB-4 (owner choice) →
LB-10 → LB-11 and LB-12 → LB-1.

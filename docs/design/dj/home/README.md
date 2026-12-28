# Auto DJ inside the normal home (DJ-5, design)

**Nothing here is built.** It waits for the owner's yes. The home screens in the pictures are the app's own, rendered
from the code at 0.1.93 over a test map. The Auto DJ strip, the round button and the mark on the song's ring are drawn on top.

## In short

- **Next** mixes into the next song at the next good spot, as today. **Next again** changes at once.
- Auto DJ gets **the lyrics' place** at the top of the home. It shows there for the last 20 seconds before a change,
  through the mix, and for 4 seconds after. Then the lyrics come back, or the place is empty.
- The song's corner always says **what comes next**, and a mark on its ring shows where the mix starts.
- To pick another song: **turn, push, turn, push**. No page opens.
- **Back** on the Auto DJ page moves it up into that place.

## Driving and parked

- **Driving:** the lyrics are never shown, so the place is normally empty but for the round button. Near a change the
  strip appears there with **one title and one time**, as Auto DJ's page and Next up already do while driving. After a
  "next" it adds a few fixed words ("Next again: change now"). No artist and nothing that scrolls.
- **Parked:** the strip and the lyrics take turns, and the strip adds the artist.
- The turn, the speed, calls, notices and alerts always come first.
- The strip has its own condition. **The lyrics' rule (parked only) is not touched.**

Pictures 1 to 6 are driving (52 km/h). 7, 7b and 8 are parked (0 km/h).

## Pictures

1280x720. Each number has `-orbit-night` and `-orbit-day`. 1, 2, 3, 4, 6, 7 and 7b also have `-deck-night` and `-deck-day`.

| Picture | Shows |
|---|---|
| `1-idle` | No change near: a round button beside the bell, the next title in the corner |
| `2-change-coming` | The last 20 seconds |
| `3-next-pressed` | After one "next": the time left, and that next again changes now |
| `4-mixing` | The mix, with its progress |
| `5-new-song` | 4 seconds after the change |
| `6-choosing` | Another next song, one title at a time |
| `7-lyrics-before`, `7b-change-coming-parked`, `8-lyrics-after` | Parked: the lyrics, the strip in their place, the lyrics again |
| `9-every-strip-night`, `-day` | Everything the strip can say |
| `10-back-docks-night` | Back from the Auto DJ page |

To draw them again: copy `src/DjHomeBases.kt` into the app's tests beside `HomeLyricsCardTest.kt`, run it, take it out
again, then `node src/render.js <app/build/reports/dj-home> .`

## What the code does today (0.1.93)

- One "next" asks for a mix at the next good spot. A second one before it asks for the next bar, so it still waits.
- **During a mix, "next" does nothing from the home.** `DjPlayer` withdraws the command. On Auto DJ's own page a push
  during a mix hurries only the newer moves (bass swap, drop swap and so on). A plain mix ignores it.
- **The lyrics show only while parked** (`sources.lyrics.allowed`). While driving their place is always empty,
  so Auto DJ takes nothing away there.
- **The owner's home pad has "next song" on up**, if the pad is still as it was set up. Up, up is then "next, next again",
  with no waiting and no four pushes.
- The home's ring is normally hidden, and the first turn only wakes it. A new knob stop would cost a turn to wake it, more turns to reach it, then a push.
- `03-auto-dj-on-home` (approved, "Mix in 0:42" and the ring's mark in the corner) was never built. This design replaces it.

## Every state

"Next" is a double push, up on the owner's home pad, or a next key: anything that sends "next" to the player.
"Pad" below is only for an open strip. Everywhere else **the home pad stays exactly as set**.

| State | The place shows | Turn | Push | Next | Next again | Back |
|---|---|---|---|---|---|---|
| Idle, driving | The round button | Wakes the ring, on the button | Ring hidden: as set today (the dial). On the button: opens the strip | Mix at the next good spot; the strip appears | Change now | As today |
| Idle, parked with lyrics | The lyrics | Wakes the ring, on the lyrics | On the lyrics: opens the strip | As above; the strip takes the lyrics' place | Change now | As today |
| Change coming (20 s) | Next, title, time | Wakes the ring, on the strip | On the strip: opens it | Mix at the next good spot, if that is sooner | Change now | As today |
| Next pressed | The same, "Next again: change now" | As above | As above | Change now | Nothing more to do | As today |
| Next pressed, song not loaded | "Changes as soon as it is ready", no time | As above | As above | Cuts the moment it is loaded | Same | As today |
| Mixing, old song still leads | Mixing, title, progress, time | As above | Opens the strip: the choice is for after this mix | Ends the mix now: only the new song | Goes to the row below | As today |
| Mixing, new song leads | The same | As above | As above | First 2 s: ends the mix only. After that: a normal next, for the song after | Change now | As today |
| New song (4 s) | "Now:" and its title; parked, the artist too | As above | Opens the strip | First 2 s: nothing. After that: a normal next | Change now | As today |
| Choosing | One title, "2 of 5" | Next or previous title; stops at the ends | Takes it and closes | Closes, then a normal next | Change now | Closes, nothing changed |
| Choosing, one turn back from the first | "Open Auto DJ" | Forward to the songs | Opens the page | As above | As above | Closes |
| Paused | "Next: title", "Paused", while the ring is on it; else the button | As above | Opens the strip | Plays on, and mixes at the next good spot | Change now | As today |

**The pad in an open strip:** down is "not this one", as in Next up. Left and right are the same as a turn. Up does nothing.
It closes by itself after 8 seconds, as the sub's sheet does.

## Edge cases

| Case | What happens |
|---|---|
| No next song yet | Button only. "Next" shows "Looking for the next song", then cuts when it has one if pressed again |
| Song not checked yet | Can be chosen; its second line is "2 of 5 · not checked yet". It gets a simple mix, as today |
| Chosen song still loading when the old one ends | As today: silence is avoided where possible, and the strip says "Changes as soon as it is ready" |
| Chosen with little time left | Taken if it can load in time; the time on the strip moves to the new mix. "Next" changes at once |
| Call | The strip goes, the music pauses and carries on after the call, as today. An open strip closes |
| Notice | It has the top: the strip steps aside and comes back. The mix goes on. An open strip closes only for a notice with buttons |
| Map alert | It sits at the bottom, so both show. Its buttons have the knob first |
| Lyrics off, or none for the song | The button in their place |
| Drives off while lyrics show | They go at once, as today; the button takes their place |
| Too narrow (under 240) | The button only; the corner still names the next song. From 240 to 360: title and time only |
| Long title | Smaller, then "…". The time is never cut |
| Sub sheet, dial or music panel open | It has the knob. The strip stays visible under the sub's dimming but cannot be opened |
| Another app full screen, or a split with no MyPlay home | No strip. "Next" and "next again" work the same |
| Another app starts playing | Auto DJ pauses, and the button and strip go at once. "Next" is that app's own |
| Information-only home | It has no ring at all, so the strip shows but cannot be opened. The dial, a taught button or touch opens Auto DJ |
| Touch | A tap opens the strip. Then the arrows change the song and a tap on the title takes it |

## Decisions, and why

1. **Next again is a plain cut.** A few milliseconds of fade against a click, no wait for the bar. If a mix is running, the old
   song is dropped and the new one goes on from where it is.
2. **For 2 seconds after the new song takes over, "next" does not skip it.** The owner sees "0:01", presses for "now", and
   the change has just happened by itself. Without this rule that press would throw away the song they wanted.
3. **A skip never counts against a mix.** Today cutting a mix short says a little against its length. That goes, because it now
   means "I want the song". Skipping a song soon after it came in still says a little against that song, as today.
   Changing now says nothing else.
4. **Four fast pushes.** Up, up on the pad needs nothing new. For the knob, today's third push means "previous" at once, so four
   fast pushes restart the song: the opposite of what was meant. There is no way to tell three from four without waiting.
   So only while Auto DJ is the player, the third push waits 0.25 s for a fourth. **This differs from the brief:** three pushes
   in Auto DJ get 0.25 s slower. One and two do not, and other players keep today's timing.
5. **One place, one thing.** Lyrics, strip or button, never two. The right edge never moves; the button grows left into the strip.
   Height and text sizes are the lyrics strip's.
6. **20 seconds.** Long enough to change your mind: turn, push, a few turns, push. Mixes themselves run about 3 to 24 bars.
7. **The first turn wakes the ring on the strip or button while Auto DJ plays.** Otherwise it could be six turns away. On other
   music the ring wakes where it was. DECK's ring is always visible, so there it is one more stop.
8. **Choosing shows one title, not a list.** The mix's name and the key stay on the Next up page. Taking a song and "not this one"
   teach what they teach there.
9. **After a push takes a song, a second push within 0.4 s is ignored,** so a double push out of habit does not reopen the strip.
10. **"Open Auto DJ" is one turn back from the first song.** Turn, push, one turn back, push. The dial and a taught button stay too.
11. **Back shows the strip for 4 seconds** after the page shrinks into it, so it is clear where Auto DJ went. If the page was
    opened from inside a list or an app, Back does the same: Auto DJ always goes home.
12. **The corner's second line is "Next: title" instead of the artist** while Auto DJ plays. The strip alone would hide the
    answer most of the time. It stays the same while the strip is up, so nothing jumps.
13. **A title while driving** is what the song's corner already shows, so this adds no new kind of text. The lyrics stay parked only.

## Starting it from the normal player

Auto DJ mixes **only music files on the phone**. Spotify and YouTube keep their normal "next", and nothing of this shows with them.

- The music panel gets an **Auto DJ** button, only when the song playing is also in Auto DJ's own list (same title, artist
  and length). A push loads that file at the same place in the song, and the other player pauses. There is a short gap:
  the two apps cannot be mixed.
- For all other music the button is not there. The dial, a taught button and Auto DJ in the media list work as today.

## The phone's setting

On the Auto DJ page, in the card with the music, song order and mix style: **Auto DJ on the home screen**.

| Choice | Means |
|---|---|
| Near a change (default) | As drawn |
| Always | The strip stays up with the next song and the time, also in place of the lyrics |
| Off | No strip or button; the corner shows the artist, as today. Next and next again still work |

Help line: "Shows the mix coming up, in the lyrics' place". Backed up with the other settings.

## Checks when it is built

- Next again: the old song is silent within 20 ms, with no click, in a plain mix, in every move and while loading.
- Three against four pushes, with and without Auto DJ playing.
- The ring's outline follows the strip as the bell and the sub come and go.
- The strip's text at least 4.5:1 on its glass, by night and day.

No new library, permission or network use.

## Questions for the owner

1. **In the corner, "Next: title" instead of the artist while Auto DJ plays?** Recommended: yes.
2. **Is 20 seconds before a change right, with the small round button the rest of the time?** Recommended: yes. "Always" is in the settings.
3. **May three pushes (previous) take 0.25 s longer while Auto DJ plays,** so that four fast pushes safely mean "change now"? Recommended: yes.

## As built

Real screens from the app, in [`built/`](built): each sheet shows, driving, the button, a change coming, "next" pressed, the mix
and choosing; then parked, the lyrics, a change coming and the new song. `panel-orbit-night.png` is the music panel's button.

- Under 240 wide, a push on the button opens Auto DJ's page, as there is no strip to choose in.
- DECK has no music panel, so the panel's button is ORBIT's only.
- Not tried on a phone or in the car.

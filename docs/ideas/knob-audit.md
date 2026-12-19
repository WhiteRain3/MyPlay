# KA-1: car screens by knob only (findings, no code)

Audited on claude/myplay `262dfc21` (0.1.80 plus the BO-1 lows), 2026-12-19, by the ideas
session. Nothing here is built; the owner reviews, the dispatcher decides.

**How it was done.** The car screens were drawn by the app's own Compose code on Robolectric at
1280×720 (night and day; some at the Audi's 901×543 for comparison) and walked with knob input
only:

- turn = Tab or Shift+Tab;
- push = DPAD_CENTER;
- the pad's four directions;
- Back through the screen's Back handler.

Menu (home or apps; hold for the assistant) goes through the button table, so it was checked in
the code (ButtonTable, CarInputs), not in the pictures. After every step the ringed item and a
picture were recorded. The ring was drawn as the car draws it after a key (knob-input mode).

**Not covered here, needs the car.**

- Hosted phone apps' own focus ring: they draw on a virtual display that the test can't show.
- How fast or smooth transitions are: Robolectric's clock is not the car's.
- The car's real key codes.

The test-only walk code was thrown away; nothing in `app/` changed.

Severity: **annoying** (gets in the way while driving), **ugly** (looks wrong), **minor**.

## Top 10, in plain English

1. **Back doesn't close a message card.** With a message on screen, Back does nothing. The only way out is to turn to "Dismiss" and push.
2. **Music opens with the knob on "Next".** Opening Music, or the music panel from home, puts the ring on Next. One push meant as "pause" skips the song.
3. **The steering wheel's play/pause doesn't work during Blackout.** The first press only wakes the screen, so the music keeps playing. You have to press again.
4. **Long settings are cut off.** "Passenger mode: no driving …" and "Phone audio in the car (next …" lose the part that explains them.
5. **Settings is one long list of 22.** The dial's own settings are at the very end, 21 clicks away. The list doesn't wrap round, though home, Apps and Music do.
6. **Every setting has the same icon.** "Blackout: screen dark" (an action) looks like a setting. "Car" as a setting name is easy to confuse with the Car page.
7. **The clock on every page is dim grey.** In daylight it is hard to read. On the Apps page it is bright white, so the pages don't match.
8. **Words differ between screens.** "Colors" (ORBIT) vs "Colours" (DECK). "2 min ago" (calls) vs "2 min. ago" (messages). "10:31 PM" vs "12:33" on the same DECK screen. "9400 m" instead of "9.4 km".
9. **Small text where it matters.** "km/h" under the speed, the lyrics' second line, a setting's current value, "N more" and the page hints are all about 11 to 13 px.
10. **Every knob push waits a quarter of a second.** A push waits 250 ms to see if a second push is coming, because a double push means "next song". The whole car UI feels slightly late. The wait can be changed on the phone, but only by someone who knows why.

## All findings

| # | Screen | Issue | Severity | Suggested fix | Picture |
|---|---|---|---|---|---|
| 1 | Message card (ORBIT) | Back doesn't close the card. The ring stays on it, and the walk logged Back twice with no change. | annoying | Back on a card dismisses it, like the Dismiss button. A second Back goes back as usual. | ![](knob-audit/notice-back.jpg) |
| 2 | Music world (ORBIT) | Opens with the ring on **Next**, not Play/Pause. The turn order is next → library → art → up next → prev → play, not left to right. | annoying | Open on Play/Pause. Order the stops prev, play, next, library, then the up-next rows. Drop the art as a stop unless a push on it does something. | ![](knob-audit/music-opens-on-next.jpg) |
| 3 | Music panel from home (ORBIT) | Also opens on **Next**. It also has a seek-bar stop, which a turn passes through but which only does anything with left and right. | annoying | Open on Play/Pause. Leave the seek bar out of the turn order, or say "left/right: seek" when it is ringed. | ![](knob-audit/panel-opens-on-next.jpg) |
| 4 | Blackout | Every key's first press only wakes the screen. The wheel's play/pause, next and previous don't act until a second press (BlackoutGate swallows them). | annoying | Let the media keys through without waking, since music is what Blackout is for. Wake only on the knob, the pad and Back. | ![](knob-audit/blackout.jpg) |
| 5 | Settings (ORBIT) | Long labels are cut short: "Passenger mode: no driving …" and "Phone audio in the car (next …". The part cut off is the explanation. | annoying | Short labels ("Passenger mode", "Phone audio"), with the explanation as a second line under the ringed row only. | ![](knob-audit/settings-truncated.jpg) |
| 6 | Settings (ORBIT) | 22 rows in one list. The dial's five rows are last (21 clicks). Unlike home, Apps and Music, the list stops at the ends. Car and Calls also stop. | annoying | Group into a few headed parts (Screen, Driving, Dial, Sound), or put the most-used first. Pick one rule for every list (wrap or stop) and use it everywhere. | ![](knob-audit/settings-end.jpg) |
| 7 | Settings (ORBIT) | A push on a choice row (e.g. "Dial: left") moves silently to the next value, one way only. With six worlds, going back one means five pushes. | minor | Show the choices as a small wheel or list (turn to pick, push to set, Back to cancel), as the DECK and phone pages do. | ![](knob-audit/settings-push.jpg) |
| 8 | Settings (ORBIT) | The same "sliders" icon is on every row, toggles and actions alike. "Blackout: screen dark" is an action that looks like a setting. The first row "Car" reads like the Car world. | ugly | An icon per row (as DECK has for toggles: switch icon). Blackout as an action ("Turn the screen dark") with its own icon. Rename "Car" to what it opens (e.g. "Car data"). | ![](knob-audit/orbit-colors.jpg) |
| 9 | All world pages (ORBIT) | The clock at the top right is dim grey on dark at night, and almost invisible in daylight. On the Apps page it is bright white. | ugly | One clock style for every page, with the home clock's contrast. | ![](knob-audit/clock-day.jpg) ![](knob-audit/clock-apps.jpg) |
| 10 | Settings, ORBIT vs DECK | "Colors" in ORBIT, "Colours" in DECK. | minor | One spelling. "Colors" is upstream's string (`setup_choice_colors`); MyPlay's own strings mostly say "Colours". | ![](knob-audit/deck-colours.jpg) |
| 11 | Messages vs Calls | "2 min. ago" (message list) vs "2 min ago" (call list). | minor | One relative-time formatter for both. | ![](knob-audit/notice-list.jpg) ![](knob-audit/calls-list.jpg) |
| 12 | DECK home | The arrival time is "10:31 PM" while the clock is "12:33" (12-hour vs 24-hour on one screen). The distance is "9400 m". | ugly | Follow the phone's 24-hour setting for both. Show "9.4 km" from 1 km up. | ![](knob-audit/deck-home.jpg) |
| 13 | Speed hub (ORBIT, day) | "km/h" is tiny grey text. In daylight the white disc on the light grey map barely stands apart. | ugly | "km/h" at least 14 sp in the text colour. Give the day disc a darker edge or shadow. | ![](knob-audit/hub-day.jpg) |
| 14 | Lyrics card | The next line under the lyric ("And the radio keeps…") is about 12 px: unreadable at a glance. | ugly | 16 sp or more, or leave it out while driving. | ![](knob-audit/lyrics-small.jpg) |
| 15 | Song corner (ORBIT home) | The knob's ring is the same purple as the song's progress arc right inside it. Two purple rings: hard to tell the ring is on it. | ugly | Draw the knob ring in the ring's usual light colour, or as a halo, so it differs from the progress arc. | ![](knob-audit/song-ring.jpg) |
| 16 | Message card buttons | The buttons are small (about 60 px tall, "Reply" about 86 px wide). The ring on Dismiss touches "Mark read". The card's text is about 14 px. | ugly | Buttons at least 76 px (the music buttons' size), more space between them, and 16 sp text. | ![](knob-audit/notice-buttons.jpg) |
| 17 | Letter ring (search) | The ringed letter's big disc hides its neighbours: E is half covered and G is clipped. The space, delete and search keys are small icons in mid grey. | ugly | Push the ringed letter outward or shrink its disc. Make the three keys bigger, with a label under the ringed one. | ![](knob-audit/letter-ring.jpg) |
| 18 | Music world vs music panel | The library button is last on the Music page (prev, play, next, library) but first in the panel (library, prev, play, next). DECK puts it last. | minor | The same order everywhere: library last. | ![](knob-audit/music-panel.jpg) |
| 19 | Page hints | They differ: "Back: back" (Settings, Calls, Car), "Back: up" (library), "Back: close" (messages), "Push to go there" (Navigate). The Music page has no hint at all, in ORBIT and DECK. | minor | One pattern, "turn: … · push: … · Back: …", on every page, with what Back really does ("Back: home"). | ![](knob-audit/navigate.jpg) |
| 20 | "N more" counter (lists) | "15 more" sits right under the page hint and crowds it. The counters are about 12 px grey. | ugly | More room under the hint, or show the position on the arc only (the dot already does it). | ![](knob-audit/settings-truncated.jpg) |
| 21 | Navigate world (ORBIT) | One row, "Maps", on an empty page. The page costs an extra push every time. | minor | With one maps app (and no saved places), the dial's Navigate opens the maps app straight away. | ![](knob-audit/navigate.jpg) |
| 22 | Car world (ORBIT) | Read-only lines take the ring like buttons, and a push does nothing. The ring colour (amber) suggests an action. | minor | Show it as a page that scrolls with the knob, with no push ring, and say "turn: read on" (already the hint). | ![](knob-audit/car-world.jpg) |
| 23 | Message list | Every entry has the same bell icon (a message and a calendar alike). | minor | The app's own icon, or one per kind (message, calendar, other). | ![](knob-audit/notice-list.jpg) |
| 24 | Apps ring (ORBIT) | Only the ringed app has its name (in the middle). The others are icons only, so finding an app means turning round to read each. | minor | Optional small names under the icons, or the first letter on apps without an icon. | ![](knob-audit/apps-ring.jpg) |
| 25 | Dial (ORBIT) | The dial's lower right edge almost touches the song's title ("Night Drive"). | ugly | Hide or fade the song corner's text while the dial is open, or move the dial a little left. | ![](knob-audit/dial.jpg) |
| 26 | DECK apps page | The second row starts under the second column, not the first, so the grid looks shifted. | ugly | Align every row to the first column. | ![](knob-audit/deck-apps.jpg) |
| 27 | DECK music page | No hint line, while every other DECK page has one. | minor | Add "turn: choose · push: play · Back: home". | ![](knob-audit/deck-music.jpg) |
| 28 | Every screen | A knob push waits 250 ms before acting, because a double push means "next song" (ButtonTable G-1). Every push in the UI feels late. | annoying | Only wait for a double push where it means something (home and the song corner). The wait already has a phone setting (`myplay_gesture_double_ms`), but nothing tells the owner that it's why pushes feel late. | none (code: `ButtonTable.DEFAULTS`, `GestureEngine.DOUBLE_MS`) |
| 29 | Worlds, Back | Back from a world goes straight home, not to the dial. That is fine, but the engine's own notes (`Moves.back`) say "to the dial". | minor | Decide which one is wanted, and make the hint say it ("Back: home"). | ![](knob-audit/settings-day.jpg) |
| 30 | Settings (ORBIT, day) | Unringed rows are grey on light grey. The values ("Dark") are small and pale blue. | ugly | Day text at the night text's contrast; values at 14 sp in a darker blue. | ![](knob-audit/settings-day.jpg) |

## What worked well (no change needed)

- Every home stop, dial world, app, setting, call row and message button could be reached with the knob, and nothing trapped the ring. PadWalkTest already checks this on the older layouts.
- On an incoming call the ring goes straight to Answer, and turning only moves between Answer and Decline. In a call, Hang up is one or two clicks away.
- Blackout wakes on any input and on a ringing call or a message, so the screen never stays dark when it matters.
- Back closes the music panel and the letter ring, and goes up one folder in the library.

## Method notes (for whoever builds the fixes)

- Pictures: from the screenshot tests' own output, plus a temporary walk added to OrbitHomeTest and then removed. The pictures here are cut down to 960 px or cropped.
- Robolectric runs here again: the one jar Maven Central refused (429) was put in `~/.m2` for this machine only. No build file changed.

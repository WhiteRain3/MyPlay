# KA-3: the knob audit's visual fixes, before and after

Drawn by the app's own screenshot tests (Robolectric: OrbitHomeTest, DeckHomeTest,
HomeLyricsCardTest), night and day, at 1280×720 and the Audi's 901×543. `before/` is
claude/myplay at 0b1b6df (0.1.80 plus fixes), `after/` the same pictures with KA-3 parts 1 and 2.
Robolectric's phone is on 12 hours and in English: the clocks read like 1:25, an arrival like
10:31 PM (the phone's own time format, as the maps app's trip card), and "ago" is Android's own
("2 min. ago" in English, the phone's language elsewhere).

| Picture | What changed |
|---|---|
| orbit-settings-* | Settings in parts, the ringed row's part on the title line (Settings · Driving); an icon per setting; no Blackout row; "Car data"; the clock bright; values and hints larger |
| orbit-home-* | The clock bright on every page; "km/h" larger, in the text colour; the knob's ring on the song in the text colour, not the progress arc's |
| orbit-notice-* | The message buttons the music buttons' height, more room between them, larger words |
| orbit-notice-list-* | How long ago in one form, the same call as the calls (Android's own, in the phone's language) |
| orbit-phone-* | Calls: how long ago as the messages say it; the list wraps round |
| orbit-car-* | The Car data page's hint larger |
| deck-home-* | The arrival in the phone's time format (10:31 PM), as the maps app's trip card; "9.4 km", not "9400 m" |
| deck-apps-page-* | Every row of the grid starts under the first column |
| deck-music-* | A hint line, as every other DECK page has |
| deck-settings-* | "Colours" (was "Colors") |
| lyrics-* | The next line larger (16 to 20 sp, was 14 to 17) |

Still to come (later parts, after the Worker's KA-2): the letter ring, and the dial's Navigate
opening the maps app straight away when it is the only entry. The music stop order (library
last) is in the Worker's KA-2.

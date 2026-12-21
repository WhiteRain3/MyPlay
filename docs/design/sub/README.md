# SB-1: the sub on the car screen (AudiSub)

Drawn by `SubSheetTest` (Robolectric, 1280x720). The glyph sits under the clock and the bell,
top right. With no AudiSub (or an older one without the API), none of this shows.

| Picture | What it shows |
|---|---|
| `glyph-states-strip.png` | ORBIT night, left to right: on (level 62), off, Full bass with its countdown, out of reach (searching / out of range); ORBIT day Full bass; DECK on |
| `orbit-glyph-*.png` | The same, full screen |
| `orbit-sheet-night.png` | The sheet as it opens: the arc is ringed (turn = bass, push = on/off) |
| `orbit-sheet-chips-night.png` | Pad down, then right: the ring on Full bass |
| `orbit-sheet-armed-night.png` | Full bass pushed once with hold-to-enable on: armed, "Push again for Full bass", the 3 s ring draining along the chip (a second push turns it on; a turn, Back or the time running out disarms it). A touch holds 1.5 s instead |
| `orbit-sheet-fullbass-day.png` | Day, Full bass on with its countdown on the chip |
| `orbit-sheet-no-bass-knob-night.png` | AudiSub's "bass knob wired" off: only on/off |
| `deck-*.png` | DECK's glyph and sheet |
| `orbit-sub-toggle-off-note-night.png` | SB-2: "Sub on/off" from a button or the dial: the 1.5 s note |
| `orbit-sub-toggle-not-connected-night.png` | SB-2: the same with no AudiSub or the sub out of reach: "Sub not connected", nothing sent |

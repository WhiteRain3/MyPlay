# KA-4 and FC-1: Back and Menu, the same everywhere on the car screen

The rule, in order, for a short Back or a short Menu (a held Menu is still the assistant):
1. an overlay is open: it closes (Menu does exactly what Back does there), and nothing else happens;
2. else the home's focus ring is showing: it goes, and nothing else happens; the next turn or pad key
   shows it again on the same item (with the home pad on, as before: the first turn shows it);
3. else the key's usual job: Back back, Menu home (or the apps on the home).

Overlays register while open (`OverlayBackHandler` / `RegisterOverlay`, `ui/car/CarOverlays.kt`);
CarInputs applies the rule; the log says which overlay a press closed.

| Overlay | Back before | Menu before | Back after | Menu after |
|---|---|---|---|---|
| Sub sheet | closes (a second push armed: disarms) | the apps (the sheet went with the home) | same | closes it (disarms first) |
| Music panel | closes | the apps | same | closes it |
| Notifications list | closes | the apps | same | closes it |
| The dial (ORBIT's chooser) | closes | the apps | same | closes it |
| Lyrics (Music world) | closes | home | same | closes it |
| Library (Music world) | goes up, then closes | home | same | goes up, then closes |
| A notice on the home (message card or passing note) | dismisses | the apps | same | dismisses it |
| A notice with buttons over a phone app | dismisses | home | same | dismisses it |
| A passing note over a phone app (no buttons) | went to the app (its own Back) | home | dismisses it | dismisses it |
| Letter ring (search) | KB-3: leaves, the text kept | home | same | leaves, the text kept |
| Map wheel (a maps app's actions) | closes (twice quickly: home) | home | same | closes it |
| Map move mode | leaves it | home | same | leaves it |
| A ringing call | declines it (documented) | home | same | same (not an overlay) |
| Blackout | wakes only (documented) | wakes only | same | same |
| The home's focus ring (FC-1) | went back / nothing | the apps | hides it | hides it |
| A world's page (Music, Navigate, ...) | back | home | same | same (a page, not an overlay) |

Not overlays on the car screen: the problem report's "Delete all" confirm is on the phone; the dial's
places are edited on the phone (Car > Dial) and as rows in the car's Settings list (a page).

FC-1 applies to the home's ring, the one that hides by itself after the panel time. The ring on a
world's page and the highlight inside a phone app on the car screen (Waze, YouTube) have no time-out:
they are where the knob is, so Back and Menu keep their jobs there at once (else every Back would need
two presses). The ring hides at once (no fade).

`fc1-ring-shown.png`, `fc1-after-back-or-menu.png`: the ring on the song, then after Back or Menu.

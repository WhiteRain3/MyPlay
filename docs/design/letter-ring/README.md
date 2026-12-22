# KB-3: the letter ring's pad (the owner's mapping)

Drawn by `LetterRingTest.theRingPicture` (1280x720, night, "Bah" typed, six places found, the knob on F).

| Key | Before (KA-2, 0.1.81) | After (KB-3) |
|---|---|---|
| Pad left | nothing | deletes the last character; held, it repeats, and after about 1 s clears all ("Cleared") |
| Pad right | Search | Search (unchanged) |
| Pad down | letters / numbers | a space |
| Pad up | a space | the page: abc, then Abc (the next letter only in capitals, as a phone's shift), then ABC (capitals until turned again), then 123, then abc |
| Back | deletes the last character; empty: leaves; held: clears | leaves the ring, the text kept |
| Knob push | types the letter ringed at the push's down (KA-2) | unchanged |

The four pad keys are drawn round the inner circle where they are on the pad (⌫ left, search right,
space down, and up showing what it turns to: ⇧, ABC, 123 or abc); each is also a tap. The page shows
under the field (abc / Abc / ABC / 123). `kb3-before-after-strip.png`: before; after on abc, Abc, 123.
Every place the ring is used (MyPlay's search in hosted apps' search screens and fields, through
`LocalLetterRing`) gets it; audiobooks' search uses the same hosted search.

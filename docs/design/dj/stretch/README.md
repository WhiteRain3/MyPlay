# Stage 1: changing a song's speed without changing its pitch

Tested on the PC on 2026-12-22. **Result: by the measurements, our own method is good enough to build on.** It
equals or beats Sonic, which is already in the app, on closeness to the original sound, so Signalsmith (MIT) is not needed.
**Nobody has listened yet.** Measurements miss things ears catch, so the samples below still decide.

## Listen

Best on headphones. Sample 2 is the worst case: 8% is the most Auto DJ will ever use.

| File | What |
|---|---|
| `1-original.mp3` | The song as it is |
| `2-ours-8-percent-faster.mp3` | Our method |
| `3-sonic-8-percent-faster.mp3` | Sonic |
| `4-mix-130-and-122-meet-at-126.mp3` | That song (130 BPM) mixed into a computer-made one (122), both moved to 126: 16 beats alone, a 32-beat blend, the bass handed over in the middle |

Listen for a stutter or flutter in held notes, soft or doubled drum hits, and bass that wobbles.

## How ours works

The song is copied untouched, and a few times a second a short piece is skipped or repeated with a
10 ms blend, away from drum hits and where the sound best repeats itself. The pieces are sized from the
song's beat grid, so the error never builds up and each beat lands almost exactly in place.

## Measured

Four songs (computer-made house, rock and piano, and one real recording) at +3%, +8% and -5%, the average of
each song's three speeds, with the range over the four songs. Lower is better.

| | Ours | Sonic |
|---|---|---|
| Difference from the song's own sound | 1.7 to 2.8 dB | 2.1 to 2.8 dB |
| Difference from the same music really played at that speed (computer-made songs) | 2.4 to 4.6 dB | 3.0 to 4.6 dB |
| Bass level straying (worst 1% of moments) | 0.7 to 1.9 dB | 0.8 to 1.9 dB |
| Sharpness of drum hits (1.00 = as the original) | 1.00 | 0.99 to 1.03 |
| A beat out of place, worst | 3.4 to 6.0 ms | not known: Sonic does not report its place |
| Between beats out of place, 95% of the time | up to 11 ms | not known |
| Rough timing of all hits, from the sound alone (piano is unreliable here) | 4 to 8 ms, piano 23 | 5 to 9 ms, piano 16 |
| Work, one PC core | about 0.4 to 0.8% of real time | about 0.3 to 1.0% |

- In sound, the gain over Sonic is clear on rock and the real song, smaller on piano, and nil on house. Taken over all hits, the
  timing is about the same. The deciding reason is that ours knows exactly where in the song it is, which keeping two decks together needs.
- We also tried classic WSOLA and joins without the beat grid. The second matched the sound slightly better, but its
  beats were up to 12 ms out.
- Rubber Band (GPL) was run on the PC as a yardstick only, through ffmpeg with its default settings. It is steadier in time but
  softened the drum hits on three of the four songs. None of it is in MyPlay.

## Not known

- How it sounds to a person, and over the car's speakers.
- The cost on the phone. A PC core is faster than a phone's, but there is a lot of room.
- More kinds of music: only one real song could be used here, as this machine cannot reach music sites. Singing was not tested.
- It leans on a right beat grid. With a wrong one the sound is still clean but the beats are not in place.
- The design's target was two decks within 5 ms. One deck can be up to 6 ms out on a beat, so the engine test will be
  95% of beats within 5 ms for each deck, none over 8 ms.

## Doing it again

`gen.py` makes the songs, `Stretch.java` holds the methods (ours is `beats`), `ev.py` measures:
`python ev.py beats,sonic 1.03,1.08,0.95 house`. It needs numpy and scipy, a `real.f32` (48 kHz stereo floats), and the
media3-common and Guava jars at the paths at the top of `ev.py`. This is a test tool, not app code.

The real song is "Vibe Ace" by Kevin MacLeod (incompetech.com), licensed under Creative Commons Attribution 3.0
(https://creativecommons.org/licenses/by/3.0/); samples 1 to 4 are cut from it, and 2 to 4 are changed as described.

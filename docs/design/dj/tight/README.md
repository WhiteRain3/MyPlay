# DJ-4: on the right beat, shorter, and not the same songs again

After a drive with 0.1.90: drop swaps came on the wrong beat, mixes took too long, and the same songs came again and again, some of them
the same recording in several files.

## What was wrong

- The old finder was all but always sure of itself, also when wrong: of 96 songs with known beats it called 95 sure, and had beats and bars right in 51. Of all drop swaps it would have made between the songs here, 15 percent had both basses within 20 ms.
- The queue forgot everything when Auto DJ stopped, always took the best fit, and began with the same calm songs.

## How it finds the beats now (`BeatFinder.kt`)

Our own code; no library, no model, nothing copied. The ideas are textbook ones: autocorrelation for the rough tempo, a Fourier line over the whole
song for the exact one, a softmax regression for the bar.

1. `Lattice`: one straight net of sixteenths through the whole song; bent along the hits only where a song really drifts. Tempo to about 0.001 BPM.
2. `BarFinder`: which sixteenth is the "one". Twenty rows of evidence (drums by pitch, changes of notes and bass, sections beginning and ending), weighted;
   the weights are fitted on the known songs below. It gives a likelihood, and unless two of the three kinds of evidence agree, that is cut to 0.6 of it.
3. `DropFinder`: the moment the bass comes back, measured by itself, not taken from the grid. A drop is `sure` only when two ways to measure it agree and
   the grid's beat is within 20 ms.

## What may be done where (`TransitionPlanner.lands`)

| Move | Only when |
|---|---|
| Drop swap | both drops sure, their basses at most 12 ms apart, both songs' hits within 10 ms of the grid there |
| Bass swap, long blend, cut | both songs' bars sure (0.6 or more) after a full listen, hits within 10 ms there |
| Filter blend | always; where the bars are not sure at most 12 beats, and only when an echo out is clearly worse |
| Echo out | always |

Results of the older finder stay. They are improved from the stored drawing when read (about 20 ms a song on a PC), mixed in the safe ways only, and
listened to again: first what is about to play, then new songs, then sets, liked and lately played, then the rest.

The same move costs more each time in a row, and a third echo out in a row only comes where nothing else can be done (hardly ever here).

## Lengths

Bass swap 8+8 to 32+16 beats, filter 8+8 to 16+16, aiming at 24 in all. Long blends in Long style, or where both songs have 8 bars of ending and opening.
How long a mix is liked to be is learned twice as freely as other things.

## Learning

Each mix keeps how doubtful it was. A thumb down on a doubtful one counts against doubt and against that pair, and hardly against the kind of move.
Thumbs down from before this version count a fifth for drop swaps, bass swaps, long blends and cuts, 0.6 for the others. Nothing is deleted.

## The same recording, and the same songs

- `DjTwins.kt`: same length (2 s), tempo and key, and the same run of loudness and bass (0.98 alike; 0.93 when title and artist are the same too).
  Before a song was listened to: same name and length. One file of each is played; a word about one is about all; no file is ever deleted.
  The result of one file is not given to another: encoders put 25 to 50 ms of silence before a song, enough to miss a beat. Spare files are checked last.
- `DjPast`: a song rests for 60 others or 3 hours of play, whichever is more, also across days; at most two thirds of a small library rest.
  Songs played more cost more, half as much after three weeks, and there is a little luck.

## Measured (on a PC; `src/`)

Known songs: 96 pieces of free game music (Freedoom, Frets on Fire, Simutrans and others) made from their notes, so beats and bars are known.
Real songs: 204 recordings from free games, against madmom 0.16 (used on the PC only; its models are not free for commerce, nothing of it is in
the app and nothing was fitted to it). It is wrong at times too.

| | before | now |
|---|---|---|
| Known songs: tempo and every beat right | 56 of 96 | 81 of 96 (7 more at half or double) |
| Known songs, where it calls the bars sure: right | - | 65 of 66 |
| Real songs, the same, by madmom | - | 76 of 82 |
| The bars alone, by songs not fitted to | - | 84 of 89 |
| Drops called sure, within 20 ms of the bass | - | 62 of 63 |
| All drop swaps it would do: basses within 20 ms | 15 % of 721 | 97 % of 63 |
| ... middle error | 772 ms | 5 ms |
| Known songs, pairs: bars agree in blends over 12 beats | 39 % | 95 % |
| Real songs, pairs: the same, by madmom | 31 % | 74 % |
| Real songs, 12 evenings: the same, by madmom | 32 % | 69 % |
| ... middle length of a blend | 15 s | 7 s |
| 1,300 songs, 750 played in 30 evenings: the top ten's share | 23.5 % | 6.9 % |
| ... played again within 60 songs | 38 % | 0 % |

- The weights of the bar finder were fitted on the known songs, so 65 of 66 and 95 % flatter; 84 of 89 is the fair figure (each song left out in turn).
- The limits for drops were chosen on these very songs: 97 % flatters. There are few of them (63 pairs of some 30 songs).
- Drop swaps are rare now: of 1,356 possible before, 74 are left; 3 in 12 evenings where there were 27.
- The 69 % of the evenings comes from a handful of songs that fit many others, and where madmom and we disagree on the "one".

## To listen to

Made with the app's own mixer on a PC; each pair is the same two songs, by 0.1.90 and now. The kind of move was picked by hand to show the difference.

- `1-drop-swap-before.mp3`, `1-drop-swap-after.mp3`: the two drops 483 ms apart (one beat), now 11 ms. Fear into collective1.
- `2-bass-swap-before.mp3`, `2-bass-swap-after.mp3`: 32 beats, now 16. Dvaered Journey into To be happy.

| Music | By | Licence | In |
|---|---|---|---|
| Fear | Obsidian Shell | [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) | 1 |
| collective1 | Nikola Whallon | [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/) (or GPL-3) | 1 |
| Dvaered Journey | Askyel | [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) | 2 |
| To be happy | Renich | [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) | 2 |

Changed: cut, sped up or slowed down, and mixed. The samples are under [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) too.
Taken from the Debian packages marsshooter-data (1), naev-data (1, 2) and pink-pony-data (2); each has its licences in
`/usr/share/doc/<package>/copyright`.

How the moves are spread now, 288 mixes in 12 evenings of real songs each. Hardly an echo out was the only thing possible (0 to 2 of them in each style):
they were chosen, so their cost was put right rather than the order of the songs.

| Style | Filter | Bass swap | Cut | Echo out (before this) | Echo outs in a row, at most |
|---|---|---|---|---|---|
| Smooth | 42 % | 23 % | 7 % | 26 % (26 %) | 2 (3) |
| Quick | 32 % | 9 % | 34 % | 24 % (50 %) | 2 (9) |
| Long | 44 % | 6 % | 23 % | 23 % (41 %) | 2 (8) |

- The price: in Long, a third of the mixes are now filter blends of 12 beats between songs whose bars are not sure; the bars agree in half of those.

Sorting 1,300 songs into recordings: 0.3 s at first, 0.02 s after that (a PC, made-up songs of random length and speed).

## Not done

- No pop, rock or hip-hop recordings with known beats were at hand.
- Not tried on a phone or in the car.

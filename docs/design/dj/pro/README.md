# Pro Auto DJ: how it should mix

Design for making Auto DJ mix like a working DJ instead of fading every pair the same way. The PC examples below
come from the real mixing engine and the new planner on this branch. **None of it is in the app yet, and nobody has
listened yet.** That is the next step.

## Listen

Best on headphones or in the car. In every one, the program chose the move, the place and the length by itself.

| File | What happens | Change-over at |
|---|---|---|
| `0-before-todays-crossfade.mp3` | **Today's Auto DJ**, same two songs as number 1. The bass drops out for about 7 seconds in the middle | 0:14 to 0:30 |
| `1-after-bass-swap.mp3` | The new way: the next song slips in without its bass, then the two basses change places on one beat | 0:30 |
| `2-filter-blend.mp3` | The old song thins out from below while the new one opens up | 0:22 |
| `3-echo-out.mp3` | 130 to 146 BPM, too far apart to blend: the old song stops into its own echo, the new one starts clean | 0:16 |
| `4-quick-cut.mp3` | Two loud, fast songs: straight over on the beat, the bass held back for one beat first | 0:14 |
| `5-long-harmonic-blend.mp3` | Same key, similar energy: 64 beats together (35 seconds). The new song, without singing, slips in under the last sung lines; the change-over falls where the singing stops | 0:31 |

Listen for: does the change come at the right moment, does anything clash, does the energy sag, is the echo too much?

## 1. What it learns about each song

Done once per song at the existing check while charging, and kept. All our own code, no new library, no trained model.

| What | How | Checked on the PC |
|---|---|---|
| Beats, bars, phrases | As today | On 12 real songs: nearly always within 5 ms of the drums. Quiet openings without drums can't be judged this way |
| Parts (intro, verse, peak, break, build, outro) | Every bar gets its level in three bands, how busy it is, how much is held notes, and its notes. The song is then cut where the bars change most, with cuts every 8 or 4 bars preferred | Read against the bar figures of a few songs: breaks and drops fall on the right bar. No hand-marked songs to score it with |
| Singing, per bar | A voice's overtones slide and waver; drums, keys and most synths don't. We measure how much of the sound moves that way. A sliding guitar or synth lead counts too, which is fine: two leads clash like two voices | See below |
| Key (Camelot neighbours) | As today | Not checked against known keys on real songs |
| Loudness (LUFS) | As today, now from both channels | Within 0.3 dB of ffmpeg's meter on 14 songs |
| Energy, 1 to 10 | As today for the song, new for each part | By eye only |

**Singing.** Compared with Demucs, a strong voice separator. It was used on the PC only: its trained part is for personal
and research use, and nothing of it goes into MyPlay. On the 34 songs used for tuning, we find 95% of the sung bars and wrongly
mark 12% of the others. On 34 further songs we wrongly mark 10%, but those had almost no singing (15 bars, of which we
found 4). **All the real singing came from one band.** So: good on that band, unproven on pop, rap or male voices.

## 2. How it chooses

For each pair it tries every move and length at every sensible place in both songs (part starts, and every 4 bars inside a
part). It adds up what a listener would mind and takes the lowest total. On a PC that takes about 0.1 s.

| Situation | Move |
|---|---|
| Speeds within 8%, keys that go together | **Bass swap**, 32 to 64 beats |
| Same, but the energy differs or there is little room | **Filter blend**, 24 to 48 beats |
| Keys next to each other, similar energy, speeds within 3% | **Long blend**, 64 to 128 beats |
| Speeds more than 8% apart, or keys that clash | **Echo out**, then a clean start |
| Both songs loud and busy at the change-over | **Quick cut** on the first beat of a bar |
| Beat not sure | Plain fade, as today |

What counts against a choice:

- **Two people singing at once** costs most. Over 1,892 test pairs with the Smooth style, the planner's own count of it stayed near zero. With Long blend, a few mixes had more.
- Clashing keys, for every bar in which both songs play held notes.
- Stretching: free up to about 1%, then rising steeply to the 8% limit. Echo and cut never stretch.
- Leaving a song before two thirds of it was heard, or in the middle of a sung line.
- The new song arriving weak: no bass yet, or a drop in loudness.
- Using the same move twice running.

Always true:

- The change-over falls on the first beat of a bar in both songs, at a part's start where possible.
- **Only one bass at a time.** They change places within half a beat.
- Speed glides from the old song's to the new one's during the blend, so the new song ends up at its own speed.
- Songs are matched in loudness. A quiet opening is turned up a little (6 dB at most). The limiter guards the total.
- A too short opening or ending is stretched by looping 4 bars, on the beat. Checked on one test mix; no example above uses it.

**The style setting becomes a character.** Quick cut leans to cuts, echoes and short blends; Smooth is balanced; Long blend
leans to 64 beats and more. It tips the scales and forbids nothing.

**A push while driving** takes the best quick move from the next few bars. The screen only names it: "Bass swap · 16 bars".

## 3. The order of songs (last stage, not started)

**This matters as much as the moves.** We tried every pair among 44 mixed songs. In that random order 86% of the changes were
echo outs, mostly because the speeds were more than 8% apart. The blends only come often when the order puts songs together
that fit. (Among pairs with close speeds, 41% got a blend or a cut.)


- Prefer Camelot neighbours and small steps in speed, judged by how good the mix between the two would be.
- An energy curve: warm up, climb, peak, rest. Never more than three peaks in a row.
- No artist again within the next 5 songs, when there are enough artists.
- The chosen folder or playlist stays the only source, and "as listed" stays as listed.

## 4. Cost

Measured on one PC core. The phone figures are guesses, to be measured on the phone in stage 1.

| | Today | New | Guess for the phone |
|---|---|---|---|
| Looking at a song of 4.6 minutes, without decoding | 1.6 s | 2.5 s | 5 to 10 s, only while charging |
| Kept per song | 25 KB | 27 KB | same |
| Mixing, during a blend | not measured again | 1.5% of a core | 3 to 6% of a core, only during blends |
| Choosing the mix | next to nothing | 0.1 s, the first time 0.3 s | up to 1 s, once a song |

- Choosing must move off the sound thread, where it happens today, or it would cause a gap.
- Every song has to be looked at once more, at the next charge. Until then a song mixes the way it does today.

## 5. Stages

1. **Analysis**: parts, singing, loudness; everything checked again. Nothing to see yet.
2. **Moves**: the planner and the five moves, the name on the screen, the push.
3. **Order**: the set.

Each with tests, screenshots, the Reviewer, and its own merge.

## 6. What the phone's DJ pages get (proposal, being agreed with the phone worker)

All of it stays on the phone, out of backups, and without titles in logs. Songs go by the same nameless id as today.

| What | Names | When |
|---|---|---|
| Why a song can't be mixed | `CantMix`: UNREADABLE, PROTECTED, TOO_LONG, FAILED (our check broke on it), UNKNOWN (marked before reasons were kept). A song with no clear beat is **not** here: it plays, but only fades | Now, before stage 1 |
| The library | `DjLibrary.songs(context, source)`: list of `DjEntry(song, status, why, analysis)`; `retry(context, id)` | Now |
| Check progress | `DjCheckState` gains `checking` (id) and `lastChecked`; `DjCheck.checkNow(context)`, `stopNow()` | Now |
| Parts and singing | `SongAnalysis.parts` (INTRO, VERSE, PEAK, BREAK, BUILD, OUTRO; in beats, `grid.timeAt` gives seconds) and `SongAnalysis.sung()` (spans in seconds). We can't tell a chorus from any other peak, so there is no CHORUS | Stage 1 |
| Key as Camelot | `Keys.camelot(key)`, next to `Keys.name(key)` | Stage 1 |
| The owner's fixes | `DjSongFix(tempoFactor, mixIn, mixOut, weight NEVER / NORMAL / MORE)`, `DjFixes.get / put`. The speed fix is applied where an analysis is read, so everything sees the same beats. Mix points move to the nearest bar | Speed and weight: stage 1. Mix points: stage 2 |
| History and thumbs | `DjHistory.recent(limit)`: `(id, time, from, to, move, beats, rating)`; `rate(id, UP / DOWN / NONE)`. The last 500 | Stage 2 |
| Hearing a mix on the phone | `DjPreview.play(context, from, to)`, `stop()`, `state`: PREPARING, PLAYING, FAILED, or BUSY when Auto DJ is on or a car is connected (the car would get the sound) | Stage 2 |
| Sets | `DjSets.plan(seed, profile, minutes, locked)`: list of `PlannedMix(from, to, move, beats, keyFrom, keyTo)`; `save`, `load`, `all` | Stage 3 |

How thumbs count: a thumb down makes that same change between those two songs unlikely, and leans a little against that kind of
move everywhere; a thumb up does the opposite. The lean is limited, so a few taps can't switch a move off. Fixes always win.

## 7. Not known

- Whether it *sounds* right. Meters can't tell, so the examples decide.
- Pop, hip-hop and live recordings: the test music is game music, electronic and rock.
- How a wrong beat or key shows. A sure-looking wrong beat would make a blend sound bad.

## The music

All from Ubuntu's game packages, which state the licences. The mixes are cut, stretched, filtered and blended from these
songs, and are shared under [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/).

| Song | By | Licence | In |
|---|---|---|---|
| Sirius Remix | Askyel | CC BY-SA 3.0 | 0, 1 |
| Void Sensor (qubodup cut) | Zeropage | [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/) | 0, 1, 2 |
| White Valley | DJ Helium | CC BY-SA 3.0 | 2 |
| Vérmocsár | Obsidian Shell | CC BY-SA 3.0 | 3 |
| Sky Vibe: High Frequency | Speedsound, modified by Constantin Pelikan | CC BY-SA 3.0 | 3, 4 |
| To be happy | Renich | CC BY-SA 3.0 | 4 |
| Farkaskönny; Farewell | Obsidian Shell | CC BY-SA 3.0 | 5 |

Packages: naev-data, supertuxkart-data, marsshooter-data, pink-pony-data. `src/` holds the PC tools; their paths need adjusting.

## Aside: the lag on the two decks

Looked into only, nothing built. Read from the code, **not measured**. From turning a knob to hearing it in the car:

| Step | Now | Could be |
|---|---|---|
| Our mixing block | 10 ms | 10 ms |
| The DJ's output buffer on the phone | 100 ms or more | 0 |
| Android's mixer, and catching the sound again for the car | 20 to 130 ms, uneven | 0 |
| Filling one Android Auto packet (2048 samples) | 43 ms | 43 ms |
| Head start sent to the car (200 ms, in whole packets) | 213 ms | 85 ms |
| The car's own buffer | about 100 ms assumed | same |
| **Total** | **about 490 to 600 ms** | **about 240 ms** |

- After the car runs out of sound, the queue may grow to about 510 ms for 30 seconds, instead of about 260.
- The gain, about 250 to 350 ms, needs the decks' sound sent straight to the car instead of being played on the phone and
  caught again. That also removes the uneven delivery the 200 ms head start is there for.
- Only making the buffers smaller saves about 150 ms, but risks the crackle that head start cured.
- Even at best about a quarter of a second remains, so scratching or tight cutting by hand still won't work. The picture's
  own delay to the car comes on top and wasn't looked at.
- Before building anything: measure it in the car with the lyrics' Measure function.

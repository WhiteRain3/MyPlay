# Pro Auto DJ: how it should mix

How Auto DJ mixes like a working DJ instead of fading every pair the same way. The PC examples below come from the real
mixing engine. The owner listened to them on 23 December 2026: "Samples sound good". **Not tried on a phone or in the car.**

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

**A push while driving** takes the best quick move from the next few bars. Over 23 mixes with real songs it started after 0.6 to
5.3 seconds. The screen only names the move: "to bass swap" before it, "Bass swap, 8 bars" during it.

**Whole sets on the PC**: 24 songs, 49 minutes through the real engine. No silence, no clipping. The deepest dip was 11 dB, in
one filter blend out of a song that itself falls away there.

## 3. The order of songs

`SetPlanner` looks six songs ahead and counts, for every way on:

- **Can the two be blended?** First a guess from speed and key. For the ten best candidates the real planner of section 2 is asked.
- **Energy**: three songs of warm-up, then waves of nine songs that climb, peak and rest. Measured against the songs chosen
  from, so a calm library has its peaks too. A fourth peak in a row is avoided strongly.
- **Artists**: not again within 5 songs, or fewer when there are few artists.
- **Songs that go with few others** are taken when their chance comes, so they aren't left over at the end.
- **The owner's fixes**: "never" is left out; "more often" is preferred, and may come again after 20 other songs.

The folder or playlist stays the only source. "As listed" stays as listed. The other orders (speed, key, energy) weigh that one thing more.

Measured with 203 real songs, by the moves the planner then takes:

| First 20 songs | Echo outs | Most peaks in a row |
|---|---|---|
| Random order | 17 of 19 | 1 |
| Today's order | 2 of 19 | 7 |
| New order | 0 of 19 | 3 |

With the artist rule on (folders stood in for artists) the new order had 2 echo outs, and today's had none. Over the whole library
it is about 1 in 7, much like today's 1 in 6, because the songs that fit nothing have to be played some time. So the real gain
over today's order is the energy and the artists, not fewer echo outs. An earlier version of this note quoted 86% echo outs;
that was for random order, not for the app.

## 4. Cost

Measured on one PC core. The phone figures are guesses, to be measured on the phone in stage 1.

| | Today | New | Guess for the phone |
|---|---|---|---|
| Looking at a song of 4.6 minutes, without decoding | 1.6 s | 2.5 s | 5 to 10 s, only while charging |
| Kept per song | 25 KB | 27 KB | same |
| Mixing, during a blend | not measured again | 1.5% of a core | 3 to 6% of a core, only during blends |
| Choosing the mix | next to nothing | 3 ms, the first times more | well under 1 s, once a song |
| Choosing the next song | next to nothing | under 0.1 s (ten mixes tried) | about 1 s in the background, once a song |

- Choosing happens off the sound thread. Meanwhile the song plays on. If no answer comes within 8 seconds or the song runs out, it mixes as before.
- Every song has to be looked at once more, at the next charge. Until then a song mixes the way it does today.

## 5. Stages

1. **Analysis**: parts, singing, loudness, the owner's fixes. On `claude/myplay`.
2. **Moves and order**: the planner, the five moves, the set, the name on the screen, the push.
3. **The rest**: mix points by hand, history and thumbs, hearing a mix on the phone, sets.

## 6. What the phone's DJ pages get

All of it stays on the phone, out of backups, and without titles in logs. Songs go by the same nameless id as today.

| What | Names | When |
|---|---|---|
| Why a song can't be mixed | `CantMix`: UNREADABLE, PROTECTED, TOO_LONG, FAILED (our check broke on it), UNKNOWN (marked before reasons were kept). A song with no clear beat is **not** here: it plays, but only fades | In 0.1.88 |
| The library | `DjLibrary.songs(context, source)`: list of `DjEntry(song, status, why, facts)`; `analysis(context, id)` for one song; `retry(context, id)` | In 0.1.88 |
| Check progress | `DjCheckState` gains `checking` (id) and `lastChecked`; `DjCheck.checkNow(context)`, `stopNow()` | In 0.1.88 |
| Parts and singing | `SongAnalysis.parts` (INTRO, VERSE, PEAK, BREAK, BUILD, OUTRO; in beats, `grid.timeAt` gives seconds) and `SongAnalysis.sung()` (spans in seconds). We can't tell a chorus from any other peak, so there is no CHORUS | Stage 1 |
| Key as Camelot | `Keys.camelot(key)`, next to `Keys.name(key)` | Stage 1 |
| The owner's fixes | `DjSongFix(tempoFactor, weight NEVER / NORMAL / MORE, mixIn, mixOut)`, `DjFixes.of(context).get / put`. The speed fix is applied where an analysis is read, so everything sees the same beats | Speed and never: stage 1. More often: stage 2. Mix points: stage 3 |
| History and thumbs | `DjHistory.of(context)`: `recent(limit)` gives `DjMix(id, time, from, to, move, beats, rating)`, newest first; `rate(id, UP / DOWN / NONE)`; `clear()`. The last 500 | Stage 3 |
| Hearing a mix on the phone | `DjPreview.play(context, fromSong, toSong)`, `stop()`, `state.what`: OFF, PREPARING, PLAYING, FAILED, or BUSY when Auto DJ is on or a car is connected (the car would get the sound). It stops by itself when either happens | Stage 3 |
| Sets | `DjSets.plan(context, source, profile, minutes, locked, stop)` gives `DjPlan(songs, mixes, seconds)`; `again(context, songs)` for the owner's own order; `save`, `all`, `songs`, `delete`. Profiles: CHILL, STEADY, PARTY, BUILD_UP. A saved set is played with `Dj.start(context, set.playId)`, or is chosen as the source, and keeps its own order | Stage 3 |

**Mix points**: the bar nearest to `mixIn` is where the song takes the lead when it comes in; the one nearest to `mixOut` is where it
gives the lead to the next. A push doesn't wait for `mixOut`. A point that can't be kept is passed over.

**Sets**: `locked` says which song must come at which place, counted from 0; the first song is `0 to id`. The planner sees locked songs
coming and leads up to them. The real mix can differ a little from the planned one. Planning 20 songs from 203 took under 1 second on the PC.

How thumbs count: a thumb down makes that same change between those two songs unlikely, and leans a little against that kind of
move everywhere; a thumb up does the opposite. The lean is limited, so a few taps can't switch a move off. Fixes always win.

## 7. Not known

- How whole sets sound: only the examples were listened to.
- How long the choosing takes on the phone. On the PC a pair now takes 3 ms on one core.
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

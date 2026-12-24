# DJ: Auto DJ and two decks (design)

Approved by the owner on 2026-12-22 ("Build both", through the dispatcher). The speed test is done
([stretch/README.md](stretch/README.md)) and Auto DJ and the two decks are built (see [Built so far](#built-so-far)). The pictures below are drawings, not screenshots. Figures marked *estimate* have
not been measured; stage 1 measures them.

## In short

- **Auto DJ** plays the songs stored on the phone and mixes each into the next, on the beat. It
  works while driving: turn for the mix style, push to mix now.
- **Two decks** is hands-on mixing with the knob and the pad. Parked only, behind the same check
  as video. Drive off and Auto DJ carries on with the mix; the music does not stop.
- **Only music files on the phone.** Spotify and YouTube do not let other apps mix their sound, and
  MyPlay will not try to get round that.
- **No new library, no new permission, no network use.** The mixing and beat finding are our own code
  on Android's own decoder.

## Decided

1. The look and the controls are as drawn below.
2. While Auto DJ plays, a double push means "mix into the next song now", also from the home screen.
3. The sub does not follow the bass kill.

## Pictures

Each has a `-night.png` and a `-day.png`, 1280x720, in ORBIT's colours. A is violet, B is amber, and
both always carry their letter or place too, so colour is never the only sign.

| Picture | Shows |
|---|---|
| `01-auto-dj-driving` | Now, next, the time to the mix, the mix style |
| `02-auto-dj-mixing` | A mix running: the ring fills as the next song takes over |
| `03-auto-dj-on-home` | The normal home while Auto DJ plays: the song's ring shows where the mix comes |
| `04-two-decks-crossfader` | Two decks, knob on the crossfader (how it opens) |
| `05-two-decks-tempo-a` | Knob on deck A's speed, Sync on: B follows |
| `06-two-decks-tempo-b` | Knob on deck B's speed, Sync off: the beats drift, the ring is on Sync |
| `07-two-decks-filter` | Knob on the filter, a 4-beat loop on |
| `08-two-decks-eq` | Knob on the EQ, Low all the way down (bass kill) |
| `09-load-a-track` | Choosing a song for a deck, best match first |
| `10-parked-to-driving` | The car moves off: the notice, and Auto DJ finishing the mix |

To draw them again: `node docs/design/dj/src/render.js`. DECK (the other look) gets its own drawing of
the same parts when stage 1 is built; it is not mocked up here.

## What the car's controls really send

The code records these about the owner's box (`car/ButtonTable.kt`):

- Every key comes as an instant down and up, so **a hold never arrives**. Nothing here needs a hold.
- The steering wheel has **no next or previous keys**, and its click arrives as the knob's push. So
  in this car "steering-wheel keys" means one, two or three pushes. Cars that do send play/pause,
  next and previous get the same actions from those keys.

### Auto DJ

| Control | Does |
|---|---|
| Turn | Mix style: Quick cut, Smooth, Long blend (stops at the ends) |
| Push | Mix into the next song now, from the next bar. Ignored while a mix runs, so a double push is harmless |
| Back | Home; the music carries on |
| Media next | Mix now |
| Media previous | This song from its start; within its first 5 seconds, mix back to the last one |
| Pad | Nothing |

On the home, one, two or three pushes do what they do today; next and previous become the mixes above.

### Two decks

| Control | Does |
|---|---|
| Turn | The knob's mode: crossfader, tempo A, tempo B, filter, EQ |
| Menu | Next mode (elsewhere Menu stays Home; Back is the way out here) |
| Pad left, right | Pick deck A or B. The ring, the filter and the EQ act on it. Going to a tempo mode picks that deck |
| Pad up, down | Move along the deck's stops: Load, Sync, Cue 4 to 1, **Play/Pause**, Loop 1, 2, 4, 8 beats |
| Push | Do the ringed stop. The ring goes back to Play/Pause after 5 s |
| Two, three pushes | Next, previous cue. A single push waits 0.25 s for these, as on the home |
| Media play/pause, next, previous | The picked deck's play/pause, next cue, previous cue |
| Back | Leaves; Auto DJ takes over what is playing |

- In EQ mode, up and down pick Low, Mid or High instead of the stops, and push resets that band.
- Play, cue jumps and loops wait for the next beat (loops and cues never break the beat).
- If Menu does not reach MyPlay, "next DJ mode" is also an action for any taught button.
- Load opens a wheel list, best match first; pad right opens the existing letter ring to search
  (its keys from 0.1.84: left deletes, right searches, down is a space, up changes abc/ABC/123, Back leaves).
  Loading onto a deck that is playing and audible asks for a second push.
- Full bass is never turned on by any of this.

## Driving and parked

- Two decks shows only while `CarUiState.videoParked` is true: the car's word, else its own speed at
  0 for 3 s, else unknown, which counts as moving. Passenger mode never lifts it. The check is made
  where the screen is drawn and again where each deck command is taken.
- The Auto DJ screen shows two titles, one time and the style. No waveforms, lists, BPM or search. The
  next turn, the speed and the clock stay. Choosing a different playlist is parked only, or on the phone;
  while driving, opening Auto DJ carries on the last one.
- Calls, map alerts and message notices show over it as they do elsewhere.

**When the car moves off** the same engine keeps running and only its driver changes, so there is no
gap in the sound:

| Decks at that moment | What Auto DJ does |
|---|---|
| Both playing | Finishes the fade towards the deck being mixed in, over at most 16 beats |
| One playing | Carries on with it; a song loaded on the other deck becomes the next one |
| Only the faded-out deck playing | Brings that deck up over 4 beats |
| A loop on | Let go at the loop's end |
| Filter or EQ moved | Eased back to normal over 8 beats |
| Speed changed | Eased back slowly once the mix is over |
| Both paused | Stays paused. Driving off never starts sound |

The notice shows for 5 seconds. Parked again, the decks do not reopen by themselves (it may be a red
light); they are a stop on the Auto DJ screen.

## The audio engine

**Choice: our own two-deck mixer in Kotlin, on Android's own parts.**

```
file -> MediaExtractor + MediaCodec -> deck A's sound -> speed -> EQ, filter -> gain \
file -> MediaExtractor + MediaCodec -> deck B's sound -> speed -> EQ, filter -> gain -> sum, limiter -> one AudioTrack
```

One mixer means both songs are counted on one sample clock, so once lined up they stay lined up.

| Option | Verdict |
|---|---|
| Own mixer, one `AudioTrack` | **Chosen.** Sample-exact, testable on the PC without a phone, no new library |
| Two ExoPlayers | No. Two separate outputs whose start cannot be placed exactly; 20 ms apart is already heard as a double beat |
| ExoPlayer decoding into our mixer | Possible, but its buffering and clock work against exact cues and loops |
| Oboe (C++) | No. Its gain is low delay, which car Bluetooth cancels out; it adds a C++ build to every release |

- **Sound path:** float samples at the output's own rate, blocks of about 10 ms, about 100 ms buffered.
  Nothing is allocated while playing. EQ and filter are standard biquads; every change is ramped over
  10 to 20 ms so nothing clicks. The bass kill is a steep low cut at about 200 Hz.
- **Speed:** up to 1.5% is done by plain resampling (the pitch shift is about a quarter of a semitone).
  Beyond that, our own time-stretch keeps the pitch: short pieces skipped or repeated between the beats, sized
  from the beat grid. It knows exactly which song sample is playing, which the beat lock needs. On the PC it measured as good as or
  better than media3's Sonic (Apache-2.0, already in the app), which stays the fallback. See [stretch/README.md](stretch/README.md);
  the owner listened to samples: "Sounds good".
- **Loudness:** each song's level is measured, so quiet and loud songs mix evenly.
- **Formats:** what the phone decodes: MP3, AAC/M4A, FLAC, Ogg, Opus, WAV. Protected files are skipped and
  counted ("3 songs can't be mixed").

### Licences

MyPlay is GPL-3.0-or-later. The build adds **no dependency**.

| Part | Licence | State |
|---|---|---|
| MediaCodec, MediaExtractor, AudioTrack, MediaStore, SAF, JobScheduler | Android platform | Used |
| `media3-session`, `media3-common` 1.11.1 (session, `SimpleBasePlayer`, Sonic) | Apache-2.0 | Already in the app |
| Robolectric, JUnit | MIT, EPL | Already in the tests |
| Oboe | Apache-2.0 | Not used |
| Rubber Band, aubio | GPL | Not used |
| SoundTouch | LGPL-2.1 | Not used |
| Signalsmith Stretch | MIT | Not used. The best candidate if our own stretch disappoints; only with the owner's OK, passed on by the dispatcher |

Published methods are written afresh from their descriptions; no code is copied.

## Finding the beat

Once per song, kept on the phone: decode to mono at 22 kHz; mark where the sound jumps; find the
tempo (60 to 200 BPM); follow the beats; fit a steady grid, or a bending one for live drummers; find the
bar's first beat from the bass and the chord changes; find 8-bar phrases where the music changes. The same
pass gives the key, the energy (1 to 10), the loudness, the waveform and up to four automatic cue points
(first beat, first full section, break, outro).

- Each song gets a **confidence**. Low confidence (rubato, no drums, odd time) means no beat match for
  that song: a plain 4 s fade, no pretending.
- Half and double time are treated as equal (70 mixes with 140).
- Wrong grids will happen. Parked, a song's grid can be doubled, halved or have its first beat moved.
- When: the next three songs as they come up, the rest only while the phone charges. A song that is not ready
  in time gets the plain fade.
- Kept about 30 KB a song (*estimate*), in the app's own storage, never backed up. The log gets counts and
  timings, never titles, file names or folders.

## The mix

The plain mix, which now only comes where none of the DJ's moves is found, or not in time ([pro](pro/README.md), [tight](tight/README.md)).
In 288 simulated mixes of real songs per style, none lacked a move; 2 to 4 had a song whose beat is not sure, which gives a plain fade of 4 seconds.
How often the answer comes too late on a phone is not known: the log now says so ("fell back to the plain mix", with its beats and how many were too late).

| Style | Length | Sound |
|---|---|---|
| Quick cut | 4 beats (2 s at 120 BPM) | Swap on the bar, bass and all |
| Smooth | 16 beats (8 s) | Fade; the bass changes hands in one bar at the middle |
| Long blend | 32 beats (16 s) | Slow fade, mids and highs first; bass handed over at the middle |

- The mix starts on a phrase of the playing song and brings the next in on one of its own, ending
  before the first song does. If there is no room, it steps down to the shorter style.
- The next song is sped up or slowed down to match, **never more than 8%**, then eased back to its own speed
  after the mix, too slowly to notice. More than 8% apart: a quick cut without beat matching.
- The fade keeps equal power; only one bass line plays at a time.
- **Order:** as listed, or *Smart* (default): the next song is the one closest in speed, key and energy, from those not yet
  played, never the same artist twice running if it can be helped. Speed, key or energy can also lead alone.

## Delay

The owner's sound goes over the car's Bluetooth: typically 150 to 300 ms (*estimate*), plus our 100 ms.

- Both decks are late by the same amount, so the mix itself is not affected.
- The knob is heard a quarter to half a second late. That rules out scratching and lining up beats by ear, so
  they are not offered; Sync and moves placed on the beat do that work.
- The ring and waveforms are drawn at the *heard* moment, from `AudioTrack.getTimestamp`, with a
  "sound delay" setting in case the car reports it wrongly.

## Battery

*Estimates, to be measured in stage 1:* playing costs about what a music app does, plus a second decoder
during a mix. The stretch is the heaviest part and runs only on a song whose speed is changed by more than
1.5%. Finding the beat takes some seconds a song, once. Decks and waveforms are drawn only while on screen;
paused for 10 minutes, the service stops. When the phone reports heat, background beat finding stops.

## Fitting into MyPlay

- **Media session:** the audiobooks' library service and session, shared (see below), with a
  `SimpleBasePlayer` that reports the mixer. The now-playing card, home song, phone notification and
  media keys then work as for any player. The "now" song changes when the next becomes the louder.
- **Lyrics:** the session reports the song's own position and its real speed (say 1.016), which the
  lyrics clock already follows. They stay parked only.
- **Audio focus:** one request for both decks. A navigation voice lowers the music; a call pauses both
  decks in step and they resume in step; another player starting pauses the DJ for good; Bluetooth
  dropping pauses it.
- **Sound to the car:** same kind of stream as the audiobooks', so either route (Bluetooth, or MyPlay's
  own "Sound to the car") should carry it. Not tried.
- **Permissions:** music files use the permission lyrics already have; a folder uses Android's folder picker.
- **Opening it:** the Apps world, a dial place, or a button. Picking folders is on the phone
  (Apps > DJ).

### Work in other people's areas (through the dispatcher)

1. **One library service, shared with the audiobooks** (agreed with the Worker, 2026-12-21: made on this
   branch, reviewed by the Worker against `BookTree` and the saved place; needed for stage 1).
   `MediaDiscovery.scan` keeps one library service per app, reached as `media:<package>`, so a second one would be
   dropped or take the audiobooks' place. So no second service: `AudiobookService` keeps its name, its one session and
   its root as they are, and gains:
   - a second root for the DJ's playlists, given only when MyPlay asks for it with a root hint. Every other
     caller, and the Audiobooks entry, still gets the audiobooks;
   - ids starting `dj:` for the DJ's songs, handed to the DJ's code before `BookTree` sees them;
   - a swap of the session's player (`MediaSession.setPlayer`): the audiobooks' ExoPlayer or the DJ's
     `SimpleBasePlayer`. The one leaving is paused first and a book's place is saved, so they never play together.

   App ids, the dial and the session tracker need no change. To check when building: that the now-playing card
   follows a player swap cleanly.
2. `CarInputs` (Worker): next, previous and Menu offered to the DJ first (as `videoWheelJump` is today), and two new button actions,
   "open DJ" and "next DJ mode", on no button by default (names in `CarInputs.actionNameRes` and `ButtonsScreen.actionName`).
   The Worker will write down, after KA-4, one way for a screen to take the controls first and say whether pushes wait:
   they wait on two decks, not on Auto DJ.
3. `MyPlaySkin`, ORBIT and DECK (Worker): the new screens and the mix part of the song's ring.
4. The phone app (phone app worker): the Apps > DJ page.

Items 2 and 3 are thin adapters added **after 0.1.84**, which changes the Back, Menu and focus rules and the letter ring;
this branch is rebased on it first and the control tables above checked against it.

New code goes in its own `dj/` and `ui/car/myplay/dj/` folders. The code says "two decks", since DECK is already a look.

## Stages and tests

1. **Auto DJ.** Engine and beat finding first, checked on the PC; then service, screens, phone page.
2. **Two decks,** with the parked check and the hand-over.

| Tests | Check |
|---|---|
| Beat grid | Made-up drum tracks from 60 to 200 BPM: tempo within 0.05 BPM, beats within 10 ms; half/double; a drifting drummer; silence and speech give low confidence |
| Crossfade | Equal power within 0.5 dB; one bass at a time; starts and ends on a phrase; no jumps; never past 8% |
| Engine | Two click tracks at 122 and 126 BPM, mixed offline, each keep 95% of beats within 5 ms and none over 8 ms for the whole mix; loops exact; no clipping |
| Parked check | Unknown, moving, 0 for under 3 s and passenger mode all refuse two decks; every row of the hand-over table; no sound started by driving off |
| Session | Focus loss and return, "now" changes once per mix, position and speed for the lyrics |
| Screens | Knob and pad walks, 1280x720 pictures, no waveform or list while moving |

Not covered by any test: how it sounds, and anything in the car. Release notes will say "not tried in the car".

## Built so far

In `app/src/main/java/net/prototux/aare/dj/`, with its tests beside the app's others. Not tried on a phone or in the car.

| File | What |
|---|---|
| `SongAnalyzer`, `BeatGrid`, `SongAnalysis` | Finding and keeping the beats, bars, phrases, key, energy, loudness and cues |
| `Tape`, `Stretcher` | Loops and jumps on the beat; the two ways to change speed, behind one interface |
| `Dsp`, `Mixer` | EQ with bass kill, filter, limiter; two decks on one clock |
| `MixPlan`, `AutoDj` | Where and how two songs meet, the song order, and playing it through |
| `DecodedSong`, `SongDecoder` | A song file decoded to the phone's storage while it plays, so any place can be read at once |

Measured on the PC:

- **Beats:** made-up steady songs from 60 to 200 BPM: tempo within 0.01 BPM, beats within 4 ms. Speech, free piano and noise get no confidence.
- **Mixes:** two click tracks (five pairs of tempos, all three styles): 95% of beats within 5 ms and none over 8 ms, for the whole mix.
- **Work:** beat finding takes 1.5 s for a five-minute song, decoding not counted; playing and mixing about 0.3% of one core. 35 KB kept a song.
- The speed change measures the same as the prototype in the listening samples.

Changed from the plan: a song is decoded to a hidden temporary file (about 58 MB for five minutes, freed when it leaves the deck),
because cues and loops need any place at once. Songs over 20 minutes are not mixed. Sonic is not wired in as a fallback: ours
needs none so far, and the interface leaves room for it.

**Auto DJ, playable** (built 2026-12-22):

| File | What |
|---|---|
| `DjPlayback`, `DjAudio`, `DjOutput`, `DjFocus` | Choosing, fetching and mixing song after song; the audio thread; the one `AudioTrack`; one audio focus |
| `DjPlayer`, `Dj` | What the shared media session shows; the one DJ of the app |
| `DjSongs`, `DjQueue`, `AnalysisStore`, `DjCheck`, `DjSettings` | The phone's music and picked folders; the order; what is known of each song; checking while charging; settings |
| `ui/car/myplay/DjUi.kt` | The driving screen, round on ORBIT and square on DECK |

- **Decoded songs** lie in the app's own cache folder (`cacheDir/dj`), never on shared storage. The file is deleted the moment it
  is opened, and leftovers of a crash are swept at the start. With under about 200 MB free after the song, it is not decoded and the
  screen says the phone's storage is nearly full; the song playing plays on. The space is checked again for every
  22 seconds of sound, as a file need not say how long it is. A song's space is freed as soon as nothing uses it, so three are held at most.
- **Session:** a media id starting `dj:`, from MyPlay itself only, puts the DJ's player in the audiobooks' session. Choosing a book stops
  Auto DJ, and the other way round; the book keeps its place. The second root of the plan was not needed.
- **Controls:** the DJ screen has the knob, except while a call, a map alert or a card with buttons is up. Media next and
  previous are the mix and the way back, through the session, so a double push on the home mixes too.
- **Opening it:** a dial place or a button ("Auto DJ" in both lists). Not in the Apps world yet.
- **Left out:** the mix's place on the home's song ring. The clock now sits on that part of the ring and would hide it.
- **Backup:** the order and the style; not the source or the folders, which belong to the phone.

**Two decks, playable** (built 2026-12-22):

| File | What |
|---|---|
| `TwoDecks` | The hand mixer over the same `Mixer`: play, cue, loops, sync, tempo, crossfader, filter, EQ; taking over from Auto DJ and giving back |
| `DjDesk` | The decks for the screen, on the main thread; every command is refused unless the car is parked |
| `ui/car/myplay/DecksUi.kt` | The screen, the knob's modes and stops, the song list |
| `ui/car/ScreenKeys.kt`, `car/CarInputs.kt` | A screen on top may take Menu (`onMenu`) and play/pause, next, previous (`onMedia`) first; a ringing call still goes before it |

- **Opening it:** pad up (or a tap on "Two decks") on Auto DJ's screen, while parked. What Auto DJ plays goes on without a gap.
- **Parked:** the car's own word, as for videos (`CarUiState.videoParked`); no word counts as moving, and passenger mode lifts nothing. It is checked
  where the screen is drawn, for every command, and when the car's word, its session or the screen changes (`Dj.checkParked`). The decks are gone
  in the next frame, the notice shows for 5 s, and they do not come back by themselves at the next stop.
- **Handing over:** both decks heard: the fade is finished within 16 beats, on the beat. One heard: it plays on, and the other song comes next. All paused: it stays paused.
- **Sync:** a deck that starts takes the playing one's speed and begins on its next beat, bar on bar. Songs too far apart, or without a clear beat, have no Sync.
- **A call or an alert** has the knob; the mode buttons make room for it.
- **EQ** only takes away: Low, Mid and High go from off to normal, never above. The sub is never touched.
- "Two decks: next knob mode" is a button action, for cars whose Menu does not reach MyPlay.

Screenshots of both are in [built/](built/).

Still to do: the phone's page, and trying it on a phone and in the car (nothing here has been).

## Left out

Scratching, headphone cueing (the car has one output), effects beyond the filter, recording, streaming services. The sub does not
follow the bass kill (decided).

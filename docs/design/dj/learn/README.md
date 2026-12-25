# DJ-3: thumbs, Next up and what Auto DJ learns

`1` to `5` are the drawings the owner said yes to, `built/` the car's screens as they are. What differs: NEW stands beside NOW and
the thumb's message in the place of the style bar, both to keep clear of the turn and its lanes. The phone's page (5) is not in this part.

## The pad on Auto DJ's screen

| Pad | Does |
|---|---|
| up | thumb up; again within 4 s takes it back |
| down | thumb down; again within 4 s: "Bad mix noted · song kept" |
| up, within 4 s after down | takes it back, after one press or two; what was said before holds again |
| right | Next up: turn chooses, push takes it, down is "not this one", Back or left leaves |
| left | the two decks, only while parked (was: up) |

- A thumb is for the mix while one runs and for 30 s after, else for the song.
- Down twice: the mix was badly made. The song and its artist are left as they were, also when the first press was about the song;
  then the last mix is blamed. Where there was no mix yet, the second press takes the thumb back.
- Next up has the planned song and up to four more, the best first, each with its mix and key. Parked, "All songs" leads to the whole list with the letter ring.
- "Not this one" takes the song off the list, and it hardly comes after this song again.
- NEW: the song came to the phone after this version first ran, and Auto DJ plays it for the first time. All songs there were at first count as seen;
  so does a whole collection that comes at once (over 50 songs, and more than a quarter of all).
  A song whose file is changed, its tags for one, is known by its place on the phone, or by title and length where it has both. Its thumbs and its check are not carried over.

## How it learns (`DjTaste.kt`)

- Each thumb is kept with what the mix was like: move, length, place, change of speed, keys and energy, two voices, and a little of the song
  and its artist. From these a logistic regression with a prior of "no opinion" is worked out anew each time it is needed, so taking back a thumb leaves no trace.
- A bad mix is its own kind (`DjMix.Rating.BAD_MIX`), counted apart. It says nothing of song or artist. That very change is hardly made again,
  beats that may be off are trusted less, and the same move costs up to 1.2 more between two songs about as far apart in speed and key.
- A thumb for a mix counts half after four months, one for a song after a year. For a new song it counts one and a half times.
- What is only done counts a little: on to the next song within 30 s of a mix, a mix cut short, another song chosen in Next up.
- To find out what it doesn't know, it leans a little by chance, less where it knows more (Thompson sampling, at about a third).
- Limits: all thumbs together move a way to mix by 0.6 at most, less than between a good and a poor place. Two voices at once can only be liked less.
  Speeds too far apart are never beat-matched, whatever is liked.
- Songs that came since then and were never played are worked in about every fifth song, unless more than a quarter are new.
- Everything is in small files of ids on the phone; artists are hashed with a number drawn for this install. No network. "Clear mix history" clears the thumbs too.

## Tried

- One thumb for one mix (48 of them, one after the other), then others of the 288 real changes per style planned again, 135 to 552 in all (`src/BadMix.kt`): how many with the same move got another one.

| Style | Songs alike, plain down | Songs alike, bad mix | Songs unlike, plain down | Songs unlike, bad mix |
|---|---|---|---|---|
| Smooth | 34 % | 74 % | 37 % | 44 % |
| Quick | 27 % | 56 % | 25 % | 30 % |
| Long | 36 % | 72 % | 34 % | 38 % |

- Made-up owners who rate by chance around a taste of their own, 20 runs of 40 thumbs each (`DjTasteTest`): how much they like what is played goes from
  1.3 to 2.5 (0.6 without learning), and for the other one from 0.7 to 2.0 (-0.4 without).
- 392 pairs of real songs of similar speed (`src/Leans.kt`): with no thumbs yet, 19 percent get another kind of mix, by itself 0.03 worse on average. With 50 thumbs
  each way: drop swaps from 14 to 25 for one who likes them; the worst single mix loses 0.9; never more voices at once than before.
- Not tried on a phone or in the car.

## Check now

It runs as a foreground service with its notification and Stop, so that Android doesn't end it after some minutes: type `mediaProcessing`
(Android 15 and later, six hours a day), `dataSync` before. New permissions: `FOREGROUND_SERVICE_MEDIA_PROCESSING`, and `FOREGROUND_SERVICE_DATA_SYNC` up to
Android 14. It reads the phone's songs and uses no network. Where Android refuses it, it runs as a job as before.

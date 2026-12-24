# DJ-3: a push finds the good spot, drop swaps, and tone changes one can hear

The owner tried 0.1.89 in the car (23 December 2026): the changing of highs and lows can't be heard, a push starts at once
and "pretty much just crossfades", and mixing drop into drop would be "half the fun".

## Listen

Made on a PC with the app's own mixing engine. **Not tried on a phone or in the car.**

| File | What it is | What to listen for |
|---|---|---|
| `a-before-todays-push.mp3` | 0.1.89, with songs not checked again since the update | Push at 0:15. A crossfade starts 2 s later, and for 7 s there is hardly any bass |
| `b-after-push-next-good-spot.mp3` | The same songs and the same push, new | Push at 0:15. The new song hits at 0:27, bass and all |
| `c-drop-swap.mp3` | Drop swap | The old song breaks down at 0:11; from 0:27 both build up together. At 0:41, where the old one would drop, the new one does |
| `d-bass-swap-clear-eq.mp3` | Bass swap | The new song creeps in thin from 0:15, the highs change over at about 0:22, the bass goes for two beats, and at 0:30 the new bass hits |

## What was built

- **One push** mixes at the next good place: where a phrase or a part begins, a sung line ends or the song drops, about 10 and at
  most 30 seconds on, and short. The style still sets the character. The screen counts down: "10, to next phrase".
- **A second push** cuts on the next bar. It also shortens a mix that already runs, until the next song has the lead.
- **Drop swap**: where both songs have 4 or more quiet bars and then all comes in, their quiet parts run together and the new
  song drops in place of the old one. Only at speeds within 8 percent, and by itself no sooner than 40 percent into the song. In
  an order of 203 test songs, 12 of the mixes were drop swaps.
- **Tone**: the new song starts thin; halfway the highs change over; the bass goes for one or two beats and comes back as the
  new song's. A filter blend sweeps further.
- **Simple mix** is what the screen says when there is no real move, with "not checked yet" or "no clear beat".
- **Checking**: listens straight from the decoder. On a PC 785 ms per minute of music before, about 320 ms now, without the decoding;
  tempo, bars, key, energy and the order of the parts are the same for all 204 test songs. The phone's own speed is not known yet:
  the log says how many songs took how long.
- **Songs checked before 0.1.89** are not to check again. Their bars and parts are worked out from the stored drawing: 96 percent of the bars
  are called quiet or full as by listening; the kind of mix is the same for 362 of 392 pairs, the exact place for 138. It
  can't tell singing. They are listened to again after all the others.
- **At the charger**: planned when the app starts, kept over a restart, with short waits when Android breaks it off. Stop, Pause and a
  notification. The log says when it starts, why it stops, and counts.

## The music

From Ubuntu's game packages, which state the licences. The mixes are cut, stretched, filtered and blended from these songs, and are
shared under [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/).

| Song | By | Licence | In |
|---|---|---|---|
| Sirius Remix | Askyel | CC BY-SA 3.0 | a, b, d |
| Void Sensor (qubodup cut) | Zeropage | [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/) | a, b, c, d |
| Demon Hill | 0zone0ne | CC BY-SA 3.0 | c |

Packages: naev-data, supertuxkart-data.

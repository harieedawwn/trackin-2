# Effects and gestures

| State | Enter | What the hand does |
|---|---|---|
| CHARGE | start | index up: red. Middle up: blue. An open palm starts nothing |
| MERGE | both charged, tips closer than 0.30 palm | hold 1.25 s, faster when the hand moves. Opening above 0.42 backs out |
| HELD | merge done, a single mode charged, or thumb takes the charged finger | any pose holds it, a fist too. Hand gone about 1.3 s: fades |
| FLY | thumb held the fingertip, then gap above 0.55 palm within 0.3 s and that finger is straight | flies along the finger in perspective |
| COOL | left the picture, far enough, or 1.15 s | blast |

- A fist never loads a flick (another finger must be relaxed or open). Thumb on the folded middle finger while the index points up is the normal "one" sign, not a flick.
- Lengths are in palms and view heights, so distance to the camera does not matter.

**Add an effect:** a `Kind`/`Mode`, its particle rules in `Particles`, a density function and colours in `orb.frag`, a light colour in `FxRenderer.LIGHT` (and `C` in `tools/preview/preview.html`), a chip name in `Texts`. Add its poses to `CoreTest` and its moments to `tools/preview/stub/Dump.kt`.

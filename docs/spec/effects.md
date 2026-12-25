# Effects and gestures

Limits come from the hand model run on real hands: raised fingers measure 0.75-0.95 straight, folded ones below 0, a thumb on a fingertip 0.17-0.24 palm.

| State | Enter | What the hand does |
|---|---|---|
| CHARGE | start, or 0.45 s after a shot (2.2 s after purple) | index up: red. Middle up: blue. An open palm starts nothing |
| MERGE | both charged, tips closer than 0.30 palm | hold 1.15 s, faster when the hand moves. Parted for 0.3 s backs out |
| HELD | merge done, a single mode charged, or the thumb loads the charged finger | any pose holds it, a fist too. Hand gone about 1.3 s: fades |

Letting go (`Flick.kt`), works for every orb; each orb flies and detonates on its own (`flights`, `blasts`):
- **Flick:** thumb holds ONE finger 0.09-0.30 s (setting), then that finger springs open within about 0.2 s and stays open. Sliding to the other finger, opening slowly or opening a fist never fires.
- **Swing:** knuckles (not fingertips) pass 5-16 palms/s (setting), then brake.
- **Direction in depth:** out of the palm. Palm seen: at the lens. Back of the hand: into the scene. The setting "Bắn" overrides it.

Purple detonation: 0.16 s of implosion and darkness, then flash, shake, a black core with a burning rim, two more waves, embers. 3 s in all.

**Rift** (`Rift.kt`, `rift.frag`): thumb and index pinched with another finger open for 0.13 s, pull, let go (at least 5.5 cm). Real metres in the room: depth from palm size, place from `View3D`. Hard strokes through it add damage; about 5 tear it. One at a time. The hand hides it (bones for the shape, skin colour for the border).

**Orb anchor:** just past the fingertip of the raised finger(s), weighted by how straight they are. A thumb resting on a folded finger changes nothing.

**Fire** (`Fire.kt`, `gl/Fluid.kt`, `fluid.frag`, `fire.frag`): `Fire` only says where heat and push enter; the flame is a fluid simulation. Raised finger: tip flame. Four fingers: fire in the palm. Fist while burning: charges in 1.5 s and turns blue. Opening after 0.3 charge: burst. Hard swing (harder than for orbs, fanning is normal): fireball. Do not add noise when drawing the flame: it looks like wood grain; detail belongs in the simulation.

**Add an effect:** a `Kind`/`Mode`, its rules in the engine, a shader, a light colour in `FxRenderer.LIGHT` (and `C` in `tools/preview/preview.html`), an entry with a thumbnail in `Texts.effects`, guide steps. Add its poses to `CoreTest` and its moments to `tools/preview/stub/Dump.kt`.

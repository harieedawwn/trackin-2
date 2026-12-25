# Tracking and timing

1. **One camera stream.** CameraX `Preview` to a `SurfaceTexture`; each frame is copied upright into a ring of 7 GPU textures with its timestamp. Tracker, follower and screen see the same pixels: never add an `ImageAnalysis` stream. Stabilisation is off, noise reduction and sharpening are on their fast settings.
2. **Slow and exact: the hand model** (`HandTracker`). One hand, VIDEO mode, own thread. A frame is copied for it only when it can use one (`wants`), about 20 a second while the hand is followed well.
3. **Fast: the follower** (`HandFollower`, `HandFlow.kt`). Every camera frame leaves the GPU as 144x256 grey (36 KB). 63 patches on the hand are followed with Lucas-Kanade; one rigid motion by consensus plus small local differences. A model answer about an older frame is carried forward along the stored motions and blended in: small differences are noise (weak pull), large ones mean the follower was wrong (full pull). One blurred frame without an answer does not lose the hand.
4. **Playout.** `PlayoutDelay` shows a frame when its landmarks exist, usually one display refresh later. Cap 140 ms.
5. **Which model:** AUTO measures full, then light if full takes over 14 ms, then GPU if still over 9 ms, on real hand frames, and remembers the fastest. A flag on disk around GPU use sends a crashing phone back to the CPU.
6. **Holding the frame rate:** `StageRenderer.govern` lowers effect cost in 4 steps, never camera or tracker; thermal warnings set a floor; `PerfHint` reports work times so clocks rise in time.
7. **Focus:** continuous by default. Tap: focus and brightness, held 5 s. Hand: focus only, when it has just come in or its size changed by about a third, nearly still, at most every 2.5 s; more often makes the picture pump.

Error of the index fingertip in pixels of a 256-high picture, real hand cut out and waved over a busy street with motion blur (median):

| Clip | Interpolating between answers | Predicting | Follower |
|---|---|---|---|
| fast, answers every 3 frames, 3 late | 2.7, shown 100+ ms late | 33 | 1.3 |
| wild | 5.9 | 67 | 3.1 |
| fast, answers every 5 frames, 5 late | - | - | 1.5 |

About 1.5 ms per frame on a desktop core. `hand_lite.task` is MediaPipe's own light landmark model packed with the same palm detector; `tasks-vision` is pinned to 0.10.35 because GPU hand tracking is reported broken on some phones from 1.2.3.

## Staying in the room
- `Motion` keeps recent phone rotations and returns the one for a frame's timestamp; `View3D` turns screen points into room points and back.
- `SceneAnchor` runs on the follower thread only while a rift exists: it follows background corners and corrects for walking and hand sway. Background distance is assumed equal to the effect's, so the effect sticks to the scenery. Test with 14 cm of sway: 1.8% error, 11% with the gyroscope alone.
- Plain walls give nothing to follow: only rotation is corrected there.

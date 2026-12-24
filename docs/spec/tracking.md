# Tracking and timing

1. **One camera stream.** CameraX `Preview` goes to a `SurfaceTexture`. Each frame is copied upright into a ring of 8 GPU textures with its sensor timestamp. A small copy (long edge 416/512/640) is read back through a pixel buffer and a fence, so the render thread does not wait. Tracker and screen see the same pixels: never add an `ImageAnalysis` stream.
2. **Newest frame only.** `HandTracker` has a one-slot mailbox; a frame that did not start is replaced. MediaPipe runs in VIDEO mode, synchronously, on its own thread, one hand.
3. **CPU or GPU is measured.** AUTO starts on CPU, tries GPU after 60 hand frames, keeps it only if at least 10% faster. A flag is committed to disk around risky GPU use: if the app dies, the next launch stays on CPU.
4. **Sticky playout.** `PlayoutDelay` shows the picture just late enough that the shown frame lies between two tracked frames; landmarks are interpolated at that frame's timestamp. Cap 140 ms. "Phản hồi nhanh" sets the delay to 0 and predicts.
5. **Smoothing** is a One Euro filter with one speed for the whole hand, in palms per second.
6. **Holding the frame rate.** `StageRenderer.govern` lowers effect cost in 4 steps (never the camera or tracker) when draws are late, and on thermal warnings.

Simulated error of the drawn hand against the shown frame (`CoreTest.effectSticksEvenWithSlowTracker`): at most 1% of picture height with a 70 ms tracker; 13% without playout.

`tasks-vision` is pinned to 0.10.35 because GPU hand tracking is reported broken on some phones from 1.2.3.

## Staying in the room
- `Motion` keeps recent phone rotations and returns the one for a frame's timestamp; `View3D` turns screen points into room points and back.
- `SceneAnchor` runs on the tracker thread only while a rift exists: it follows background corners and corrects for walking and hand sway. Background distance is assumed equal to the effect's, so the effect sticks to the scenery. Test with 14 cm of sway: 1.8% error, 11% with the gyroscope alone.
- Plain walls give nothing to follow: only rotation is corrected there.

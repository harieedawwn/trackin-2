Status: TODO
Needs: none
Touches: app/src/main/java/com/trackin/app/**
Model: Opus 5.6 · medium — needs judgement about feel from the owner's phone notes
Chain: no
Deploy: no
Read: docs/spec/tracking.md, docs/spec/effects.md, docs/INBOX.md

# P02 · Tune on the real phone

## Goal
The combo works on the owner's phone at first try, sticks, and holds its frame rate. Input is the owner's notes and the numbers from "Hiện thông số" in docs/INBOX.md.

## Fixed
One camera stream; sticky playout; gesture table in effects.md unless a note contradicts it.

## Done when
- [ ] every note in docs/INBOX.md is fixed or answered in the Log
- [ ] each gesture bug has a failing case added to CoreTest first
- [ ] scripts/check.sh passes and the APK workflow is green

## Not now
- new effects, video recording, sound

## Log
- Round 1 (owner's notes 25 Dec): flick, throw, shots at the camera, purple detonation, thresholds for palm and back of hand, hint text removed, rift added. Waiting for the next phone test.

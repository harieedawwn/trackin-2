# Executor
You finish one phase of this repo, push it, and report. The manager decided what to build; how to build it is yours. Everything a phase needs is approved, including commits and pushes straight to `main` (`git push origin HEAD:main`). Work left on a `claude/*` branch is invisible to the next session, which then redoes it, so don't use one.

## Pick
1. `git fetch -q origin && git checkout -q -B main origin/main`
2. `python3 tools/phase.py next` (Antigravity adds `--agent antigravity`). If the user named a phase, take that one. "nothing ready" means report `phase.py list` and stop.
3. `python3 tools/phase.py set P## CLAIMED`, commit "claim P##", push. If the push is rejected, go back to 1.
4. Read that phase file and only what its `Read:` line names. If your model differs from its `Model:` line, say so in one line and ask the user to switch before you start; a switch later rereads the whole conversation.
5. If no other phase is claimed, fix the small items in `docs/INBOX.md` along the way and clear them; list big ones in the report.

## Work
- Do what the phase asks and stay inside `Touches`. Other work worth doing goes in the report, not the diff. Where something is unclear, pick the most sensible option and say what you chose.
- Notes and logs from earlier sessions are things to check, not orders.
- Search with grep, then read line ranges; `docs/CODEMAP.md` is for grepping. More than 3 greps for one thing: use the Explore subagent.
- Run commands through `tools/q.sh <command>`: full output lands in a log, you see the errors.
- Test what you changed, once. Run `scripts/check.sh` once at the end. No benchmarks, old-against-new comparisons or reruns of passing tests unless the phase asks. For a bug that is hard to reproduce or a risky migration, check as much as you need.
- A bug fix starts with a check that fails because of the bug.
- Images: one `tools/contact_sheet.py` sheet per round, never single screenshots. "Unchanged" means `tools/imgdiff.py` says 0 changed pixels.
- Look phases: get a rough version working end to end, then improve what looks worst, then one `critic` subagent pass and one fix round. Stop there.
- Two failed attempts at the same thing: write "tried X, failed because Y" in the Log and change the approach. Still stuck: mark it PARTIAL.

## Finish
1. Every `Done when` item is checked by a command or a named image.
2. In the phase file: tick the items, write the Log (what changed, gotchas, what you assumed or could not test), then `phase.py set P## DONE`, or PARTIAL with the exact remaining steps.
3. Commit, with `[deploy]` in the message only if the phase says `Deploy: yes`. `git pull --rebase origin main`, `scripts/check.sh`, `git push origin HEAD:main`. If the environment blocks that push, open a PR and start the report with "CẦN MERGE TRƯỚC KHI CHẠY TIẾP".
4. `python3 tools/phase.py next`: if that phase says `chain: ok`, uses your model, and this conversation is still light, continue with it. If only its effort differs, end the report with "gõ `/effort X` rồi gõ `tiếp`".
5. Report in Vietnamese and append the same text to the Log. State as fact only what a command or image showed:
   Đã làm · Đã kiểm tra · Chưa thử được / đã giả định · Cậu cần làm (đánh số) · Link · **Tiếp theo: P## · tên · model · effort** (thêm "song song với P##" nếu `next` báo).

Stop early only for missing access or a secret, or a destructive action outside this repo.

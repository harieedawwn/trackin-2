#!/usr/bin/env bash
# The one definition of "this repo works". Used by agents, the Stop hook and CI. Steps run side by side.
# Skips instantly when the code is identical to the last passing run (docs and .md changes don't count). --force reruns.
set -uo pipefail
cd "$(git rev-parse --show-toplevel)" || exit 2

# name|command   (install.py fills these in; keep the whole run under about 2 minutes, leave slower suites to CI)
STEPS=(
"core|tools/preview/core.sh test"
)

fingerprint() {  # content hash of code files, the same before and after a commit
  local d idx; d=$(mktemp -d); idx=$d/index; cp "$(git rev-parse --git-dir)/index" "$idx" 2>/dev/null
  GIT_INDEX_FILE=$idx git add -A 2>/dev/null || { echo "unknown-$RANDOM$RANDOM"; rm -rf "$d"; return; }   # never a false "passed"
  GIT_INDEX_FILE=$idx git ls-files -s | grep -vE $'\t(docs/|.*\\.md$)' | sha256sum | cut -d' ' -f1
  rm -rf "$d"
}
mark="$(git rev-parse --absolute-git-dir)/check.ok"
now=$(fingerprint)
case "${1:-}" in
  --fingerprint) echo "$now"; exit 0 ;;
  --force) ;;
  *) [ -f "$mark" ] && [ "$(cat "$mark")" = "$now" ] && { echo "check: already passed on this code"; exit 0; } ;;
esac
[ -f package-lock.json ] && [ ! -d node_modules ] && { npm ci --no-audit --no-fund --loglevel=error || exit 1; }

dir=$(mktemp -d); pids=(); names=()
for s in "${STEPS[@]}"; do
  n=${s%%|*}; names+=("$n")
  ( t=$SECONDS; timeout --kill-after=5 "${CHECK_TIMEOUT:-170}" bash -c "${s#*|}" >"$dir/$n.log" 2>&1 </dev/null; c=$?; echo $((SECONDS - t)) >"$dir/$n.s"; exit $c ) & pids+=($!)
done
fail=0
for i in "${!pids[@]}"; do
  n=${names[$i]}
  if wait "${pids[$i]}"; then echo "ok   $n ($(cat "$dir/$n.s")s)"
  else fail=1; echo "FAIL $n ($(cat "$dir/$n.s" 2>/dev/null)s) log: $dir/$n.log"; tail -n 25 "$dir/$n.log" | cut -c1-240; fi
done
[ $fail -eq 0 ] && fingerprint >"$mark"
exit $fail

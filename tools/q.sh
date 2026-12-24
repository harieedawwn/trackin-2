#!/usr/bin/env bash
# Quiet runner: q.sh <command...>  Full output goes to a log; you see errors, a short tail and the exit code.
# Q_TIMEOUT=seconds (default 170) stops stuck commands. Works in any agent, unlike a Claude Code hook.
set -uo pipefail
[ $# -gt 0 ] || { echo "usage: tools/q.sh <command...>"; exit 2; }
log=$(mktemp "${TMPDIR:-/tmp}/q-XXXXXX.log"); start=$SECONDS
timeout --kill-after=5 "${Q_TIMEOUT:-170}" "$@" >"$log" 2>&1 </dev/null; code=$?
if [ $code -eq 0 ]; then
  echo "ok ($((SECONDS - start))s) $*"; tail -n 2 "$log" | cut -c1-200
else
  [ $code -eq 124 ] && echo "TIMEOUT after ${Q_TIMEOUT:-170}s: $*" || echo "FAILED exit $code ($((SECONDS - start))s): $*"
  grep -nE '(^|[^a-z])(error|Error|ERROR|FAIL|fail:|✖|✗|not ok|AssertionError|Exception|e: )' "$log" | cut -c1-240 | head -n 25
  echo "--- tail"; tail -n 12 "$log" | cut -c1-240
fi
echo "log: $log"; exit $code

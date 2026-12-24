#!/usr/bin/env bash
# Claude may not finish while scripts/check.sh fails. Exit 2 sends it back with the errors; any other code lets it stop.
[ "${CLAUDE_CODE_REMOTE:-}" = "true" ] || [ "${CHECK_ON_STOP:-}" = "1" ] || exit 0
cd "$CLAUDE_PROJECT_DIR" 2>/dev/null || exit 0
[ -x scripts/check.sh ] || exit 0
g=$(git rev-parse --absolute-git-dir) || exit 0
[ -f "$g/check.base" ] && [ "$(cat "$g/check.base")" = "$(scripts/check.sh --fingerprint)" ] && exit 0
log=$(mktemp)
if scripts/check.sh >"$log" 2>&1; then rm -f "$g/check.tries"; exit 0; fi
echo x >>"$g/check.tries"
if [ "$(wc -l <"$g/check.tries")" -gt 2 ]; then          # two repair attempts, then let it report
  rm -f "$g/check.tries"
  echo '{"systemMessage": "scripts/check.sh vẫn lỗi sau 2 lần sửa: xem báo cáo trước khi chạy phase tiếp."}'; exit 0
fi
{ echo "scripts/check.sh failed:"; tail -n 60 "$log" | tail -c 6000
  echo "Fix it, or if a check is wrong or unreachable, don't work around it: mark the phase PARTIAL and say what blocks you."; } >&2
echo "checks failed"; exit 2

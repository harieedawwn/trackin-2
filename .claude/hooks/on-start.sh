#!/usr/bin/env bash
# Remember the code as this session found it, so a session that changes nothing is never sent to run checks.
cd "$CLAUDE_PROJECT_DIR" 2>/dev/null && [ -x scripts/check.sh ] && scripts/check.sh --fingerprint >"$(git rev-parse --absolute-git-dir)/check.base" 2>/dev/null
exit 0

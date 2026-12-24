#!/usr/bin/env bash
# Wait for current HEAD's GitHub Actions run and print only the tail of failed logs.
set -euo pipefail
# REST-only gh calls: the cloud GitHub proxy answers GraphQL (gh pr, gh issue) with 403.
SHA=$(git rev-parse HEAD)
RUN_ID=$(gh run list --commit "$SHA" --limit 1 --json databaseId --jq '.[0].databaseId')
[ -z "$RUN_ID" ] && { echo "No workflow run found for $SHA"; exit 1; }
if gh run watch "$RUN_ID" --compact --exit-status; then
  echo "CI PASSED (run $RUN_ID)"
  exit 0
fi
echo "=== CI FAILED (run $RUN_ID) — last 150 lines ==="
gh run view "$RUN_ID" --log-failed | cut -f2- | tail -n 150

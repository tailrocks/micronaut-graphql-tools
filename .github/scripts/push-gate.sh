#!/usr/bin/env bash
# Decides whether a push may skip the heavy work of gradle.yml for a change that cannot affect a build or a test. Called by the gate step of
# every heavy job and of compile-time-budget:
#
#   if [ "$EVENT" = push ] && [ "$(.github/scripts/push-gate.sh)" = --push ]; then flags=(--push); fi
#
# Prints `--push` on stdout (the caller then passes it to classify-changes.py) or prints nothing (run everything). The reason is one line on stderr.
# It exits 0 always, so a failure of this script or of the API never fails the step and never skips work: no output means "run".
#
# The push rule needs two facts, and `--push` is printed only when both hold:
#   1. the push is one commit on top of the previous tip: $BEFORE (github.event.before) equals `git rev-parse HEAD^1`. The diff HEAD^1..HEAD is then
#      the whole push. (A force push, several commits, a new branch whose before is all zeros or empty fail it.)
#   2. the parent was built: the parent's own push run of THIS workflow concluded `success`. Fact 1 alone proves only that the push is one commit,
#      not that its parent was verified: the concurrency group keeps one pending run per ref and a newer pending run replaces the older one, so a docs
#      only commit can replace the pending run of a source commit, and a docs only commit on top of a red one would turn the tip green. With fact 2 the
#      argument is an induction: a green parent run either built everything or was itself a valid skip on top of a green grandparent.
# No run, a run still queued or in progress, a failed or cancelled run, an API error and an unreadable answer all mean "run everything".
#
# Environment: EVENT (github.event_name), BEFORE (github.event.before), GITHUB_REPOSITORY (set by the runner), GH_TOKEN (needs `actions: read`).
# Needs git, gh and jq (all on the GitHub runners).
set -u

WORKFLOW_PATH=.github/workflows/gradle.yml

run_all() {
  echo "push-gate: $*: running everything" >&2
  exit 0
}

[ "${EVENT:-}" = push ] || run_all "the event is '${EVENT:-}', not a push"

before=${BEFORE:-}
[ -n "$before" ] || run_all "github.event.before is empty"
case $before in
  *[!0]*) ;;
  *) run_all "github.event.before is all zeros (a new branch)" ;;
esac

parent=$(git rev-parse HEAD^1 2>/dev/null) || parent=
[ -n "$parent" ] || run_all "HEAD has no first parent"
[ "$before" = "$parent" ] || run_all "the push is not one commit on top of ${before} (its first parent is ${parent})"

# $before equals a commit id that git printed, so it is safe in the URL.
[ -n "${GITHUB_REPOSITORY:-}" ] || run_all "GITHUB_REPOSITORY is empty"
# Only a run on this branch counts: a green run of the same commit on another line branch says nothing about this one.
[ -n "${GITHUB_REF_NAME:-}" ] || run_all "GITHUB_REF_NAME is empty"
limit=()
if command -v timeout >/dev/null 2>&1; then limit=(timeout 60); fi
errors=$(mktemp 2>/dev/null) || errors=/dev/null
if ! answer=$(${limit[@]+"${limit[@]}"} gh api "repos/$GITHUB_REPOSITORY/actions/runs?head_sha=$before&event=push&branch=$GITHUB_REF_NAME&per_page=20" 2>"$errors"); then
  reason=$(head -n 1 "$errors" 2>/dev/null | cut -c1-200)
  rm -f "$errors"
  run_all "the API call for the runs of ${before} failed (${reason:-no message})"
fi
[ "$errors" = /dev/null ] || rm -f "$errors"

# One `status conclusion` line per push run of this workflow (the conclusion is empty until the run completes).
[ -n "$answer" ] || run_all "the answer of the API for ${before} is empty"
if ! runs=$(printf '%s' "$answer" | jq -r --arg path "$WORKFLOW_PATH" '.workflow_runs | map(select(.path == $path)) | .[] | "\(.status) \(.conclusion // "")"' 2>/dev/null); then
  run_all "the answer of the API for ${before} is not the list of runs"
fi

if [ -z "$runs" ]; then
  run_all "the parent ${before} has no push run of ${WORKFLOW_PATH}"
fi
if grep -qx 'completed success' <<<"$runs"; then
  echo "push-gate: the parent ${before} has a successful push run of ${WORKFLOW_PATH}: a docs and CI only push may skip" >&2
  echo --push
  exit 0
fi
if grep -qv '^completed ' <<<"$runs"; then
  run_all "the push run of the parent ${before} is not finished"
fi
run_all "the push run of the parent ${before} did not succeed ($(tr '\n' ',' <<<"$runs" | sed 's/,$//'))"

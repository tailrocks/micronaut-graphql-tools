#!/usr/bin/env bash
# Tells the gate step of a heavy job of gradle.yml on a PUSH whether this exact job (same job id, same matrix leg) already did its work and passed on this
# exact git tree in an earlier run of this workflow, normally the merge queue run of the change that was squash-merged:
#
#   [ "$(.github/scripts/tested-tree.sh "$marker")" = tested ]
#
# $1 is the marker `tested-<tree sha>-<job id>-<12 hex of the sha256 of the matrix JSON>`. The gate computes it from `git rev-parse HEAD^{tree}` (the TREE, never the
# commit: a squash merge has another commit than the merge group commit and the same tree when the base did not move). A job that ran its work and
# passed uploads a tiny artifact of that name as its last step, so the artifact is the record. This script prints `tested` on stdout when a record is
# acceptable, and prints nothing (run the work) in every other case. The reason is one line on stderr. It exits 0 always, so a failure of this script or of the API
# never fails the step and never skips work.
#
# Records are consulted at all only when BOTH of these hold (otherwise nothing is looked up and the job runs):
#   - the push is one commit on top of the previous tip: $BEFORE (github.event.before) equals `git rev-parse HEAD^1`, so `git diff HEAD^1 HEAD` is the whole push;
#   - no path of that diff is an input of a cache key (`classify-changes.py --cache-inputs` prints `false`: the version catalog, a build or settings file, a sample `pom.xml` or
#     Gradle file, the mise files, the workflows and the setup action...). The caches are written from a push to 2.0.x or 1.0.x only, never from a pull request: a skipped push would never
#     save the entry of the new key, and later runs would fall back to stale entries and download from Maven Central again. A multi-commit push, a force push, a diff that
#     fails and a classifier that fails or prints anything but `false` all count as a doubt.
#
# A record is acceptable only when ALL of these hold (a doubt runs the job):
#   - the artifact is not expired (`expired` is exactly false);
#   - its run is a run of this repository from a branch of this repository: `workflow_run.head_repository_id == workflow_run.repository_id` (no fork run: a fork
#     controls the workflow it runs, and so the claim that a job passed);
#   - its run (`gh api repos/$GITHUB_REPOSITORY/actions/runs/<id>`) has `path` .github/workflows/gradle.yml (no other workflow can name an artifact like this one);
#   - that run's `event` is merge_group or push. A pull_request run never counts: it executes the workflow of its merge ref, which its writer controls (MAINTAINING.md, "Known
#     limitation"), and no job writes a record on a pull request run. A workflow_dispatch run, on any branch, never counts either: it can be started on a branch that nobody reviewed;
#   - that run's `conclusion` is exactly success. A run that was cancelled (for example by hand: a merge queue run that GitHub never started because a newer group superseded it has no job and no record), failed, timed out or
#     is still running never counts, even when the job of this record passed before it ended: the run is the verdict on its tree, and a cancelled group was never judged;
#   - its run is not the current run (GITHUB_RUN_ID): a rerun of a job must not skip itself on the record of its first attempt.
#
# Environment: BEFORE (github.event.before, from the gate step's env), GITHUB_REPOSITORY and GITHUB_RUN_ID (set by the runner), GH_TOKEN (needs `actions: read`). Run it from the
# checkout (it needs the two commits of `fetch-depth: 2`). Needs git, python3, gh and jq (all on the GitHub runners).
set -u

WORKFLOW_PATH=.github/workflows/gradle.yml
ACCEPTED_EVENTS=" merge_group push "
CLASSIFIER="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/classify-changes.py"
LOOKED_AT=10   # the newest records that are looked at: each one costs a call of the API

none() {
  echo "tested-tree: $*: running the job" >&2
  exit 0
}

marker=${1:-}
# The marker is part of a URL: only the characters the gate produces are accepted (a tree is 40 or 64 hex, a job id is [A-Za-z0-9_-]).
if ! [[ $marker =~ ^tested-[0-9a-f]{40,64}-[A-Za-z0-9_-]+-[0-9a-f]{12}$ ]]; then
  none "the marker '${marker}' is not of the form tested-<tree>-<job>-<matrix hash>"
fi
[ -n "${GITHUB_REPOSITORY:-}" ] || none "GITHUB_REPOSITORY is empty"

errors=$(mktemp 2>/dev/null) || errors=/dev/null
trap '[ "$errors" = /dev/null ] || rm -f "$errors"' EXIT

# Records are consulted only for a push of one commit that changes no input of a cache key. The reason of every refusal is one line.
before=${BEFORE:-}
[ -n "$before" ] || none "github.event.before is empty, so the push is not known to be one commit: no record is consulted"
parent=$(git rev-parse HEAD^1 2>/dev/null) || parent=
[ -n "$parent" ] || none "HEAD has no first parent: no record is consulted"
[ "$before" = "$parent" ] || none "the push is not one commit on top of ${before} (its first parent is ${parent}): no record is consulted"
if ! changed=$(git diff --name-only --no-renames HEAD^1 HEAD 2>/dev/null); then
  none "the changed paths of the push could not be listed: no record is consulted"
fi
# The classifier runs from its own directory, so that nothing in the checkout being tested (a mise.toml, a sitecustomize) is read by the interpreter.
cache_inputs=$(printf '%s\n' "$changed" | (cd "$(dirname "$CLASSIFIER")" && python3 "$CLASSIFIER" --cache-inputs) 2>"$errors") || cache_inputs=
cache_why=$(head -n 1 "$errors" 2>/dev/null | cut -c1-200)
case $cache_inputs in
  false) ;;
  true) none "the push changes an input of a cache key ${cache_why#cache inputs: changed }: the job runs so that the caches get their new keys" ;;
  *) none "the classifier of the cache inputs failed (${cache_why:-no message}): no record is consulted" ;;
esac

limit=()
if command -v timeout >/dev/null 2>&1; then limit=(timeout 60); fi

# call <path>: puts the answer of the API in $answer; on failure it puts the first line of the error in $reason and returns 1.
answer=
reason=
call() {
  answer=
  if ! answer=$(${limit[@]+"${limit[@]}"} gh api "$1" 2>"$errors"); then
    reason=$(head -n 1 "$errors" 2>/dev/null | cut -c1-200)
    return 1
  fi
}

if ! call "repos/$GITHUB_REPOSITORY/actions/artifacts?name=$marker&per_page=100"; then
  none "the API call for the artifacts named ${marker} failed (${reason:-no message})"
fi
list=$answer
[ -n "$list" ] || none "the answer of the API for the artifacts named ${marker} is empty"

# One run id per line: the records of this name that are not expired, come from a run of a branch of this repository, and are not of the current run.
if ! total=$(printf '%s' "$list" | jq -r 'if (.artifacts | type) == "array" then (.artifacts | length) else "" end' 2>/dev/null) || ! [[ $total =~ ^[0-9]+$ ]]; then
  none "the answer of the API for the artifacts named ${marker} is not a list of artifacts"
fi
[ "$total" -gt 0 ] || none "no run recorded ${marker}"
if ! ids=$(printf '%s' "$list" | jq -r --arg name "$marker" --arg current "${GITHUB_RUN_ID:-}" '
    [.artifacts[]
     | select(.name == $name and .expired == false
              and .workflow_run.head_repository_id != null
              and .workflow_run.head_repository_id == .workflow_run.repository_id
              and (.workflow_run.id | tostring) != $current)
     | .workflow_run.id] | .[]' 2>/dev/null); then
  none "the answer of the API for the artifacts named ${marker} is not a list of artifacts"
fi
[ -n "$ids" ] || none "${total} record(s) of ${marker}, none is unexpired, from this repository and from another run (expired, fork or the current run)"

seen=0
while IFS= read -r id; do
  [ -n "$id" ] || continue
  seen=$((seen + 1))
  [ "$seen" -le "$LOOKED_AT" ] || break
  [[ $id =~ ^[0-9]+$ ]] || continue
  if ! call "repos/$GITHUB_REPOSITORY/actions/runs/$id"; then
    echo "tested-tree: the API call for run ${id} failed (${reason:-no message})" >&2
    continue
  fi
  if ! found=$(printf '%s' "$answer" | jq -r --arg path "$WORKFLOW_PATH" 'select(.path == $path) | "\(.id) \(.event) \(.conclusion)"' 2>/dev/null) || [ -z "$found" ]; then
    echo "tested-tree: run ${id} is not a run of ${WORKFLOW_PATH}" >&2
    continue
  fi
  run_id=${found%% *}
  event=${found#* }
  conclusion=${event#* }
  event=${event%% *}
  if [[ $event =~ ^[a-z_]+$ ]] && [[ $ACCEPTED_EVENTS == *" $event "* ]]; then :; else
    echo "tested-tree: run ${id} has the event '${event}', not merge_group or push" >&2
    continue
  fi
  if [ "$conclusion" != success ]; then
    echo "tested-tree: run ${run_id} has the conclusion '${conclusion}', not success (a cancelled, failed or running run never counts)" >&2
    continue
  fi
  echo "tested-tree: run ${run_id} (event ${event}) already ran this job on this tree and passed: the work is skipped" >&2
  echo tested
  exit 0
done <<<"$ids"
none "no acceptable run of ${WORKFLOW_PATH} recorded ${marker}"

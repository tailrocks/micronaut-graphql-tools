#!/usr/bin/env bash
# Stub test of push-gate.sh: `git` and `gh` are stubs on PATH, so it needs no network, no repository and no Gradle (it does need jq). Run by the actionlint job.
set -uo pipefail
script="$(cd "$(dirname "$0")" && pwd)/push-gate.sh"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
failures=0

# `git rev-parse HEAD^1` prints $STUB_PARENT; with STUB_PARENT unset it fails like a root commit.
cat > "$work/bin/git" <<'STUB'
#!/usr/bin/env bash
if [ "$*" = "rev-parse HEAD^1" ]; then
  [ -n "${STUB_PARENT:-}" ] || exit 128
  echo "$STUB_PARENT"
  exit 0
fi
echo "unexpected git call: $*" >&2
exit 99
STUB
# `gh api ...` logs its arguments, then prints the file $STUB_GH_OUT and exits with $STUB_GH_RC (stderr text: $STUB_GH_ERR).
cat > "$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
echo "$*" >> "$STUB_GH_LOG"
[ -z "${STUB_GH_ERR:-}" ] || echo "$STUB_GH_ERR" >&2
[ -z "${STUB_GH_OUT:-}" ] || cat "$STUB_GH_OUT"
exit "${STUB_GH_RC:-0}"
STUB
chmod +x "$work/bin/git" "$work/bin/gh"
export PATH="$work/bin:$PATH"
export GITHUB_REPOSITORY=acme/lib
export GITHUB_REF_NAME=1.0.x
export STUB_GH_LOG="$work/gh.log"

PARENT=1111111111111111111111111111111111111111
GRADLE=.github/workflows/gradle.yml

# runs <path> <status> <conclusion|null> [...]: the JSON of the Actions API with one run per triple (a conclusion of `null` is JSON null).
runs() {
  local out='{"total_count":0,"workflow_runs":[' sep=''
  while [ $# -gt 0 ]; do
    local conclusion='null'
    [ "$3" = null ] || conclusion="\"$3\""
    out+="$sep{\"id\":1,\"path\":\"$1\",\"event\":\"push\",\"head_sha\":\"$PARENT\",\"status\":\"$2\",\"conclusion\":$conclusion}"
    sep=,
    shift 3
  done
  printf '%s]}' "$out"
}

# check <name> <want stdout> <want stderr substring> <want gh calls>: runs the script in the environment that setup exported; it must exit 0 always.
check() {
  local name=$1 want=$2 reason=$3 calls=$4 out err status n
  : > "$work/gh.log"
  out=$("$script" 2> "$work/err"); status=$?
  err=$(cat "$work/err")
  n=$(wc -l < "$work/gh.log" | tr -d ' ')
  if [ "$status" -ne 0 ] || [ "$out" != "$want" ] || ! grep -qF -- "$reason" <<<"$err" || [ "$n" -ne "$calls" ]; then
    echo "FAIL $name: exit $status, stdout '$out' (want '$want'), gh calls $n (want $calls), stderr: $err (want '$reason')"
    failures=$((failures + 1))
  else
    echo "ok   $name"
  fi
}

# setup <event> <before> <parent of HEAD> <gh answer json or ''> [gh exit code] [gh stderr]
setup() {
  export EVENT=$1 BEFORE=$2 STUB_PARENT=$3 STUB_GH_RC=${5:-0} STUB_GH_ERR=${6:-}
  if [ -n "$4" ]; then printf '%s' "$4" > "$work/answer"; export STUB_GH_OUT="$work/answer"; else export STUB_GH_OUT=; fi
}

setup push "$PARENT" "$PARENT" "$(runs $GRADLE completed success)"
check "a green parent run of this workflow allows the skip" "--push" "successful push run" 1
if ! grep -qF "repos/acme/lib/actions/runs?head_sha=$PARENT&event=push&branch=1.0.x&per_page=20" "$work/gh.log"; then
  echo "FAIL the API call names the parent, the push event and 20 runs: $(cat "$work/gh.log")"
  failures=$((failures + 1))
fi
setup push "$PARENT" "$PARENT" "$(runs $GRADLE completed failure $GRADLE completed success)"
check "one green run among a failed one allows the skip" "--push" "successful push run" 1
setup push "$PARENT" "$PARENT" "$(runs .github/workflows/canary.yml completed failure $GRADLE completed success)"
check "a green run of this workflow counts even next to a red run of another" "--push" "successful push run" 1

setup push 0000000000000000000000000000000000000000 "$PARENT" "$(runs $GRADLE completed success)"
check "before all zeros runs everything" "" "all zeros" 0
setup push "" "$PARENT" "$(runs $GRADLE completed success)"
check "an empty before runs everything" "" "is empty" 0
setup push 2222222222222222222222222222222222222222 "$PARENT" "$(runs $GRADLE completed success)"
check "before that is not the first parent runs everything" "" "not one commit on top of" 0
setup push "$PARENT" "" "$(runs $GRADLE completed success)"
check "a commit without a parent runs everything" "" "no first parent" 0
setup pull_request "$PARENT" "$PARENT" "$(runs $GRADLE completed success)"
check "another event runs everything" "" "not a push" 0
setup "" "$PARENT" "$PARENT" "$(runs $GRADLE completed success)"
check "no event runs everything" "" "not a push" 0

setup push "$PARENT" "$PARENT" "$(runs $GRADLE in_progress null)"
check "a parent run in progress runs everything" "" "not finished" 1
setup push "$PARENT" "$PARENT" "$(runs $GRADLE queued null)"
check "a queued parent run runs everything" "" "not finished" 1
setup push "$PARENT" "$PARENT" "$(runs $GRADLE completed failure)"
check "a failed parent run runs everything" "" "did not succeed (completed failure)" 1
setup push "$PARENT" "$PARENT" "$(runs $GRADLE completed cancelled)"
check "a cancelled parent run runs everything" "" "did not succeed (completed cancelled)" 1
setup push "$PARENT" "$PARENT" "$(runs $GRADLE completed failure $GRADLE in_progress null)"
check "a failed run and a running rerun run everything" "" "not finished" 1
setup push "$PARENT" "$PARENT" "$(runs)"
check "no parent run runs everything" "" "has no push run" 1
setup push "$PARENT" "$PARENT" "$(runs .github/workflows/canary.yml completed success)"
check "a run of another workflow only runs everything" "" "has no push run" 1
setup push "$PARENT" "$PARENT" "$(runs .github/workflows/release.yml completed success $GRADLE completed failure)"
check "a green run of another workflow does not hide a red run of this one" "" "did not succeed" 1

setup push "$PARENT" "$PARENT" "" 1 "gh: HTTP 403: Resource not accessible by integration"
check "a gh error runs everything and does not fail" "" "failed (gh: HTTP 403" 1
setup push "$PARENT" "$PARENT" "" 4 ""
check "a gh error without a message runs everything" "" "failed (no message)" 1
setup push "$PARENT" "$PARENT" "$(runs $GRADLE completed success)" 1 "gh: HTTP 502"
check "a gh error with a body still runs everything" "" "failed (gh: HTTP 502" 1
setup push "$PARENT" "$PARENT" "<html>bad gateway</html>"
check "an answer that is no JSON runs everything" "" "not the list of runs" 1
setup push "$PARENT" "$PARENT" '{"message":"Not Found"}'
check "JSON without workflow_runs runs everything" "" "not the list of runs" 1
setup push "$PARENT" "$PARENT" '{"workflow_runs":[{"status":"completed","conclusion":"success"}]}'
check "a run without a path runs everything" "" "has no push run" 1
setup push "$PARENT" "$PARENT" ""
check "an empty answer runs everything" "" "is empty" 1
unset GITHUB_REPOSITORY
setup push "$PARENT" "$PARENT" "$(runs $GRADLE completed success)"
check "no repository runs everything" "" "GITHUB_REPOSITORY is empty" 0
export GITHUB_REPOSITORY=acme/lib
unset GITHUB_REF_NAME
setup push "$PARENT" "$PARENT" "$(runs $GRADLE completed success)"
check "no branch name runs everything" "" "GITHUB_REF_NAME is empty" 0

if [ "$failures" -ne 0 ]; then
  echo "test-push-gate: $failures failure(s)" >&2
  exit 1
fi
echo "test-push-gate: all cases pass"

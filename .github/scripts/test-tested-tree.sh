#!/usr/bin/env bash
# Stub test of tested-tree.sh: `gh` is a stub on PATH, so it needs no network and no Gradle. It does need git, python3 and jq: the script reads the two commits of a scratch
# repository (the push) and asks classify-changes.py --cache-inputs about its diff. Run by the actionlint job.
set -uo pipefail
script="$(cd "$(dirname "$0")" && pwd)/tested-tree.sh"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin" "$work/runs" "$work/repo" "$work/cwd"
failures=0

# `gh api repos/<repo>/actions/artifacts?...` prints the file $STUB_ARTIFACTS and `gh api repos/<repo>/actions/runs/<id>` prints $work/runs/<id>.json; both log
# their arguments. $STUB_GH_RC makes every call fail (stderr text: $STUB_GH_ERR); $STUB_RUN_RC makes only the call for a run fail.
cat > "$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
echo "$*" >> "$STUB_GH_LOG"
case "$2" in
  */actions/artifacts\?*)
    [ -z "${STUB_GH_ERR:-}" ] || echo "$STUB_GH_ERR" >&2
    [ "${STUB_GH_RC:-0}" -eq 0 ] || exit "$STUB_GH_RC"
    [ -z "${STUB_ARTIFACTS:-}" ] || cat "$STUB_ARTIFACTS"
    ;;
  */actions/runs/*)
    if [ "${STUB_RUN_RC:-0}" -ne 0 ]; then echo "gh: HTTP 500" >&2; exit "$STUB_RUN_RC"; fi
    cat "$work/runs/${2##*/}.json" 2>/dev/null || { echo "gh: HTTP 404" >&2; exit 1; }
    ;;
  *) echo "unexpected gh call: $*" >&2; exit 99 ;;
esac
STUB
sed -i.bak "s|\$work/runs|$work/runs|" "$work/bin/gh" && rm -f "$work/bin/gh.bak"
chmod +x "$work/bin/gh"
# `git diff` fails when $STUB_GIT_DIFF_RC is set; every other call is the real git.
real_git=$(command -v git)
cat > "$work/bin/git" <<STUB
#!/usr/bin/env bash
if [ "\$1" = diff ] && [ "\${STUB_GIT_DIFF_RC:-0}" -ne 0 ]; then echo "fatal: bad revision" >&2; exit "\$STUB_GIT_DIFF_RC"; fi
exec "$real_git" "\$@"
STUB
chmod +x "$work/bin/git"
export PATH="$work/bin:$PATH"
export GITHUB_REPOSITORY=acme/lib
export GITHUB_RUN_ID=900
export STUB_GH_LOG="$work/gh.log"

# The scratch repository is the checkout of the push. push_of <path>...: a commit on top of HEAD that writes those paths, BEFORE is the commit it sits on.
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_SYSTEM=/dev/null
repo="$work/repo"
git -C "$repo" init -q
git -C "$repo" config commit.gpgsign false
echo 0 > "$repo/README.md"
git -C "$repo" add -A && git -C "$repo" commit -q -m base
push_of() {
  local f
  BEFORE=$(git -C "$repo" rev-parse HEAD)
  for f in "$@"; do mkdir -p "$repo/$(dirname "$f")"; echo "$RANDOM$RANDOM" >> "$repo/$f"; done
  git -C "$repo" add -A && git -C "$repo" commit -q --allow-empty -m "push of $*"
  export BEFORE
}
# check runs the script from a directory that holds nothing (the files that a push writes to the scratch repository, a mise.toml among them, would be read by the mise shims of
# python3 and jq on a developer machine) and points git at the scratch repository with GIT_DIR.
gitdir=$repo/.git
push_of README.md graphql-tools/src/main/java/A.java   # the default push: a document and a source file, no input of a cache key

TREE=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
MARKER=tested-$TREE-native-groovy-smoke-0123456789ab
GRADLE=.github/workflows/gradle.yml

# artifact <run id> <expired> <head repository id> <repository id> [name]: one element of the `artifacts` list. <expired> is a JSON value.
artifact() {
  printf '{"id":7,"name":"%s","expired":%s,"workflow_run":{"id":%s,"repository_id":%s,"head_repository_id":%s,"head_branch":"x","head_sha":"b"}}' "${5:-$MARKER}" "$2" "$1" "$4" "$3"
}
# list <artifact>...: the answer of the API.
list() {
  local out='{"total_count":0,"artifacts":[' sep=''
  for a in "$@"; do out+="$sep$a"; sep=,; done
  printf '%s]}' "$out"
}
# run <id> <path> <event> [conclusion]: the answer of the API for one run (conclusion success unless given; the word null is the JSON null of a run that has not ended).
run() {
  local conclusion=${4:-success}
  [ "$conclusion" = null ] || conclusion=\"$conclusion\"
  printf '{"id":%s,"path":"%s","event":"%s","status":"completed","conclusion":%s}' "$1" "$2" "$3" "$conclusion" > "$work/runs/$1.json"
}

# check <name> <want stdout> <want stderr substring> <want gh calls> [marker]: runs the script; it must exit 0 always.
check() {
  local name=$1 want=$2 reason=$3 calls=$4 out err status n
  : > "$work/gh.log"
  out=$(cd "$work/cwd" && GIT_DIR=$gitdir "${SCRIPT:-$script}" "${5-$MARKER}" 2> "$work/err"); status=$?
  err=$(cat "$work/err")
  n=$(wc -l < "$work/gh.log" | tr -d ' ')
  if [ "$status" -ne 0 ] || [ "$out" != "$want" ] || ! grep -qF -- "$reason" <<<"$err" || [ "$n" -ne "$calls" ]; then
    echo "FAIL $name: exit $status, stdout '$out' (want '$want'), gh calls $n (want $calls), stderr: $err (want '$reason')"
    failures=$((failures + 1))
  else
    echo "ok   $name"
  fi
}

# setup <answer json or ''> [gh exit code] [gh stderr]
setup() {
  export STUB_GH_RC=${2:-0} STUB_GH_ERR=${3:-} STUB_RUN_RC=0
  if [ -n "$1" ]; then printf '%s' "$1" > "$work/answer"; export STUB_ARTIFACTS="$work/answer"; else export STUB_ARTIFACTS=; fi
}
REPO=1000

run 500 "$GRADLE" merge_group
setup "$(list "$(artifact 500 false $REPO $REPO)")"
check "a record of this workflow, unexpired, from this repository is a match" tested "run 500 (event merge_group)" 2
if ! grep -qF "repos/acme/lib/actions/artifacts?name=$MARKER&per_page=100" "$work/gh.log" || ! grep -qF "repos/acme/lib/actions/runs/500" "$work/gh.log"; then
  echo "FAIL the API calls name the marker and the run: $(cat "$work/gh.log")"
  failures=$((failures + 1))
fi
run 501 "$GRADLE" push
setup "$(list "$(artifact 501 false $REPO $REPO)")"
check "the record of an earlier push run is a match too" tested "run 501 (event push)" 2

setup "$(list "$(artifact 500 true $REPO $REPO)")"
check "an expired artifact runs the job" "" "expired" 1
setup "$(list "$(artifact 500 null $REPO $REPO)")"
check "an artifact with no expired flag runs the job" "" "expired" 1
setup "$(list "$(artifact 500 false 2000 $REPO)")"
check "a fork run runs the job" "" "fork" 1
setup "$(list "$(artifact 500 false null $REPO)")"
check "a run with no head repository runs the job" "" "fork" 1
run 502 .github/workflows/canary.yml schedule
setup "$(list "$(artifact 502 false $REPO $REPO)")"
check "a run of another workflow runs the job" "" "not a run of .github/workflows/gradle.yml" 2
run 503 .github/workflows/other.yml push
setup "$(list "$(artifact 502 false $REPO $REPO)" "$(artifact 503 false $REPO $REPO)")"
check "two runs of other workflows run the job" "" "no acceptable run" 3
setup "$(list "$(artifact 900 false $REPO $REPO)")"
check "the current run runs the job" "" "current run" 1
setup "$(list "$(artifact 502 false $REPO $REPO)" "$(artifact 500 false $REPO $REPO)")"
check "a run of another workflow ahead of a good one does not hide it" tested "run 500" 3
setup "$(list "$(artifact 900 false $REPO $REPO)" "$(artifact 2 true $REPO $REPO)" "$(artifact 500 false $REPO $REPO)")"
check "the current run and an expired record do not hide a good one" tested "run 500" 2
setup "$(list "$(artifact 500 false $REPO $REPO other-name)")"
check "an artifact of another name runs the job" "" "none is unexpired" 1

# The event of the run of the record: only merge_group and push count (a pull_request run never does: its writer controls the workflow it runs).
run 510 "$GRADLE" workflow_dispatch
setup "$(list "$(artifact 510 false $REPO $REPO)")"
check "a record of a workflow_dispatch run runs the job" "" "event 'workflow_dispatch'" 2
run 511 "$GRADLE" schedule
setup "$(list "$(artifact 511 false $REPO $REPO)")"
check "a record of a schedule run runs the job" "" "event 'schedule'" 2
run 512 "$GRADLE" release
setup "$(list "$(artifact 512 false $REPO $REPO)")"
check "a record of a run of another event runs the job" "" "event 'release'" 2
printf '{"id":513,"path":"%s","status":"completed","conclusion":"success"}' "$GRADLE" > "$work/runs/513.json"
setup "$(list "$(artifact 513 false $REPO $REPO)")"
check "a record of a run with no event runs the job" "" "event 'null'" 2
run 515 "$GRADLE" pull_request
setup "$(list "$(artifact 515 false $REPO $REPO)")"
check "a record of a pull_request run runs the job" "" "event 'pull_request'" 2
run 514 "$GRADLE" merge_group
setup "$(list "$(artifact 514 false $REPO $REPO)")"
check "a record of a merge_group run is a match" tested "run 514 (event merge_group)" 2
setup "$(list "$(artifact 515 false $REPO $REPO)" "$(artifact 514 false $REPO $REPO)")"
check "a pull_request run ahead of a merge_group run does not hide it" tested "run 514 (event merge_group)" 3
setup "$(list "$(artifact 510 false $REPO $REPO)" "$(artifact 500 false $REPO $REPO)")"
check "a workflow_dispatch run ahead of a good one does not hide it" tested "run 500 (event merge_group)" 3
setup "$(list "$(artifact 510 false $REPO $REPO)" "$(artifact 511 false $REPO $REPO)")"
check "only runs of other events run the job" "" "no acceptable run" 3

# The conclusion of the run of the record: only success counts. A merge queue run that someone cancelled (a superseded pending run never starts and leaves no record, MAINTAINING.md "Batching the merge queue") is not a verdict on its tree,
# even when the job of the record passed before the run ended; a failed or timed out run and a run that has not ended do not count either.
for c in cancelled failure timed_out skipped null; do
  run 520 "$GRADLE" merge_group "$c"
  setup "$(list "$(artifact 520 false $REPO $REPO)")"
  check "a record of a merge_group run with the conclusion $c runs the job" "" "conclusion '$c'" 2
done
run 521 "$GRADLE" push cancelled
setup "$(list "$(artifact 521 false $REPO $REPO)")"
check "a record of a cancelled push run runs the job" "" "conclusion 'cancelled'" 2
printf '{"id":522,"path":"%s","event":"merge_group","status":"completed"}' "$GRADLE" > "$work/runs/522.json"
setup "$(list "$(artifact 522 false $REPO $REPO)")"
check "a record of a run with no conclusion runs the job" "" "conclusion 'null'" 2
run 523 "$GRADLE" merge_group cancelled
setup "$(list "$(artifact 523 false $REPO $REPO)" "$(artifact 500 false $REPO $REPO)")"
check "a cancelled merge_group run ahead of a successful one does not hide it" tested "run 500 (event merge_group)" 3
setup "$(list "$(artifact 523 false $REPO $REPO)")"
check "a cancelled merge_group run alone runs the job" "" "not success" 2

# What the push changes: records are consulted only for one commit that changes no input of a cache key. No API call is made otherwise.
run 500 "$GRADLE" merge_group
setup "$(list "$(artifact 500 false $REPO $REPO)")"
push_of README.md docs/design/a.md src/main/docs/guide/a.adoc graphql-tools/src/main/java/A.java graphql-tools/src/test/java/ATest.java test-suite-build/samples/s/src/main/java/A.java
check "a push of documents and sources is a match" tested "run 500" 2
push_of .github/scripts/test-tested-tree.sh .github/ISSUE_TEMPLATE/a.yaml graphql-tools-client/README.md
check "a push of CI documents is a match" tested "run 500" 2
for input in gradle/libs.versions.toml gradle/wrapper/gradle-wrapper.properties build.gradle.kts settings.gradle.kts gradle.properties graphql-tools/build.gradle.kts \
  buildSrc/src/main/kotlin/a.gradle.kts buildSrc/build.gradle.kts config/checkstyle.gradle.kts mise.toml mise.jdk25.toml .tool-versions \
  test-suite-build/samples/s/pom.xml test-suite-build/samples/s/build.gradle.kts test-suite-build/samples/s/settings.gradle.kts test-suite-build/samples/s/gradle.properties \
  test-suite-build/samples/s/libs.versions.toml test-suite-build/samples/s/legacy.gradle test-suite-build/samples/s/type-mappings.properties \
  graphql-tools-processor/src/test/groovy/io/micronaut/graphql/tools/corpus/KotlinBatchCompiler.groovy graphql-tools-processor/src/test/resources/kotlin-corpus-dependencies.txt \
  .github/gradle/resolve-all-dependencies.init.gradle.kts .github/actions/setup-build/action.yml .github/workflows/gradle.yml .github/scripts/classify-changes.py pom.xml; do
  push_of README.md graphql-tools/src/main/java/A.java "$input"
  check "a push that changes $input runs the job" "" "input of a cache key (${input}" 0
done
push_of README.md pom.xml
check "a cache input among documents names the first input in the reason" "" "input of a cache key (pom.xml)" 0
git -C "$repo" mv README.md README.old.md && git -C "$repo" commit -q -m rename && BEFORE=$(git -C "$repo" rev-parse HEAD~1) && export BEFORE
check "a push that renames a document is a match" tested "run 500" 2
git -C "$repo" mv gradle.properties docs/gradle.properties.txt 2>/dev/null || { mkdir -p "$repo/docs"; echo x > "$repo/gradle.properties"; git -C "$repo" add -A; git -C "$repo" commit -q -m addprops; git -C "$repo" mv gradle.properties docs/gradle.properties.txt; }
git -C "$repo" commit -q -m "move a property file into docs" && BEFORE=$(git -C "$repo" rev-parse HEAD~1) && export BEFORE
check "a property file moved into docs lists its old path and runs the job" "" "input of a cache key (gradle.properties)" 0
push_of
check "a push with no changed path runs the job" "" "no changed path was listed" 0

push_of README.md graphql-tools/src/main/java/A.java
good_before=$BEFORE
BEFORE=$(git -C "$repo" rev-parse HEAD~2)
check "a push of two commits runs the job" "" "not one commit on top of" 0
BEFORE=0000000000000000000000000000000000000000
check "a new branch (before all zeros) runs the job" "" "not one commit on top of" 0
BEFORE=
check "an empty before runs the job" "" "github.event.before is empty" 0
unset BEFORE
check "no before runs the job" "" "github.event.before is empty" 0
BEFORE=$good_before; export BEFORE
check "the one commit push is a match again" tested "run 500" 2
STUB_GIT_DIFF_RC=128 check "a diff that fails runs the job" "" "could not be listed" 0
gitdir=$work/none check "a directory that is no repository runs the job" "" "no first parent" 0
mkdir "$work/noclassifier" && cp "$script" "$work/noclassifier/tested-tree.sh"
SCRIPT=$work/noclassifier/tested-tree.sh check "a classifier that cannot run fails closed" "" "classifier of the cache inputs failed" 0
git -C "$repo" checkout -q --orphan lonely && git -C "$repo" commit -q -m "no parent" --allow-empty
BEFORE=$(git -C "$repo" rev-parse HEAD) check "a commit without a parent runs the job" "" "no first parent" 0
git -C "$repo" checkout -q master 2>/dev/null || git -C "$repo" checkout -q main
BEFORE=$good_before; export BEFORE

setup "" 1 "gh: HTTP 403: Resource not accessible by integration"
check "an API error runs the job and does not fail" "" "failed (gh: HTTP 403" 1
setup "" 4 ""
check "an API error without a message runs the job" "" "failed (no message)" 1
setup "$(list "$(artifact 500 false $REPO $REPO)")" 1 "gh: HTTP 502"
check "an API error with a body still runs the job" "" "failed (gh: HTTP 502" 1
setup "$(list "$(artifact 500 false $REPO $REPO)")"
STUB_RUN_RC=1 check "an API error on the run runs the job" "" "run 500 failed (gh: HTTP 500)" 2
setup "$(list "$(artifact 404 false $REPO $REPO)")"
check "a run that the API does not know runs the job" "" "run 404 failed (gh: HTTP 404)" 2
setup "$(list)"
check "an empty list runs the job" "" "no run recorded" 1
setup ""
check "an empty answer runs the job" "" "is empty" 1
setup "<html>bad gateway</html>"
check "an answer that is no JSON runs the job" "" "not a list of artifacts" 1
setup '{"message":"Not Found"}'
check "JSON without artifacts runs the job" "" "not a list of artifacts" 1
setup '{"artifacts":[{"name":"x"}]}'
check "an artifact without the fields runs the job" "" "none is unexpired" 1
setup '{"artifacts":"yes"}'
check "artifacts that are no list run the job" "" "not a list of artifacts" 1

check "no marker runs the job" "" "is not of the form" 0 ""
check "a marker with a path in it runs the job" "" "is not of the form" 0 "tested-$TREE-x/../y-0123456789ab"
check "a marker with a query in it runs the job" "" "is not of the form" 0 "tested-$TREE-x-0123456789ab&per_page=1"
check "a marker of a commit-like short sha runs the job" "" "is not of the form" 0 "tested-abc-x-0123456789ab"
unset GITHUB_REPOSITORY
setup "$(list "$(artifact 500 false $REPO $REPO)")"
check "no repository runs the job" "" "GITHUB_REPOSITORY is empty" 0
export GITHUB_REPOSITORY=acme/lib
unset GITHUB_RUN_ID
setup "$(list "$(artifact 500 false $REPO $REPO)")"
check "no run id of the current run is no reason to skip a good record" tested "run 500" 2

if [ "$failures" -ne 0 ]; then
  echo "test-tested-tree: $failures failure(s)" >&2
  exit 1
fi
echo "test-tested-tree: all cases pass"

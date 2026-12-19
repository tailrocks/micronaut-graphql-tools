#!/usr/bin/env bash
# Verdict of the `required checks` job on a title or body edit of a pull request (see MAINTAINING.md, "One gate"): the edit run skips
# every step of every gated job, so it may be green only when the newest real run of THIS pull request on this commit has every gated job
# green. A failed `dependency cache` job (the seed, an optimisation the other jobs run without) does not count. The consumer-name guard is the one job the edit run still runs fresh (its verdict comes from the `needs` of the edit run), so a
# real run that failed only because of that guard is recovered by correcting the text. Everything else fails: no matching run, a run
# that is still going when the wait ends, and any gated job that is absent, cancelled, timed out or red, or skipped when this run does not report it as skipped (a pull request run skips the
# heavy jobs and `dependency cache` by their job-level `if:`: those are the jobs this run reports as skipped).
#
# Environment (all required; GH_TOKEN is read by `gh`):
#   GITHUB_REPOSITORY, GITHUB_RUN_ID  the repository and the edit run itself
#   HEAD_SHA, PR_NUMBER, BASE_REF     head commit, number and base branch of this pull request
#   HEAD_REPO, HEAD_REF               full name and branch of the repository the pull request comes from
# Optional: MIRROR_ATTEMPTS (default 170) and MIRROR_SLEEP (seconds, default 30) bound the wait; MIRROR_NO_RUN_ATTEMPTS (default 10) bounds
# the wait for a run that does not exist at all.
set -euo pipefail

: "${GITHUB_REPOSITORY:?}" "${GITHUB_RUN_ID:?}" "${HEAD_SHA:?}" "${PR_NUMBER:?}" "${BASE_REF:?}" "${HEAD_REPO:?}" "${HEAD_REF:?}"
attempts="${MIRROR_ATTEMPTS:-170}"
nap="${MIRROR_SLEEP:-30}"
no_run_attempts="${MIRROR_NO_RUN_ATTEMPTS:-10}"
run_title='Java CI'
exempt_jobs=("consumer-name guard" "required checks")

fail() {
  echo "::error title=required checks::$1" >&2
  exit 1
}

case "$PR_NUMBER" in '' | *[!0-9]*) fail "PR_NUMBER is not a number." ;; esac
printf '%s' "$HEAD_SHA" | grep -Eq '^[0-9a-f]{40}$' || fail "HEAD_SHA is not a full commit sha."

fork=false
if [ "$(printf '%s' "$HEAD_REPO" | tr '[:upper:]' '[:lower:]')" != "$(printf '%s' "$GITHUB_REPOSITORY" | tr '[:upper:]' '[:lower:]')" ]; then
  fork=true
fi

if [ "$fork" = true ]; then
  # A fork pull request run has an empty `pull_requests` list, so a run is tied to this pull request by the repository and branch it
  # comes from, and that cannot tell the base apart. When another pull request (open or closed) from the same branch has the same head
  # commit and a different base, the run is ambiguous: fail rather than guess.
  owner="${HEAD_REPO%%/*}"
  others=$(gh api -X GET "repos/$GITHUB_REPOSITORY/pulls" -f state=all -f "head=$owner:$HEAD_REF" -f per_page=100)
  if ! printf '%s' "$others" | jq -e 'type == "array" and length < 100' > /dev/null; then
    fail "Cannot list the pull requests of $HEAD_REPO:$HEAD_REF completely."
  fi
  if printf '%s' "$others" | jq -e --arg sha "$HEAD_SHA" --argjson n "$PR_NUMBER" --arg base "$BASE_REF" \
    'any(.[]; .number != $n and .head.sha == $sha and .base.ref != $base)' > /dev/null; then
    fail "Another pull request from $HEAD_REPO:$HEAD_REF has this head commit and another base, so a run cannot be tied to this pull request."
  fi
fi

# The newest run of this workflow that belongs to this pull request. Never a weaker match: a run is taken when its `pull_requests` list
# names this pull request number with this base, or (fork pull requests only, whose list is empty) when it comes from this head
# repository and branch.
# shellcheck disable=SC2016 # jq variables, not shell ones
select_run='[.workflow_runs[]
  | select(((.path // "") | test("^\\.github/workflows/gradle\\.yml(@.*)?$")) and .display_title == $title and .head_sha == $sha and .event == "pull_request")
  | select((.pull_requests | any(.number == $n and .base.ref == $base))
      or ($fork and (.pull_requests | length) == 0
          and ((.head_repository.full_name // "") | ascii_downcase) == ($hrepo | ascii_downcase) and .head_branch == $href))]
  | sort_by(.run_number) | last // empty | {id, status, conclusion}'

none=0
for _ in $(seq 1 "$attempts"); do
  runs=$(gh api "repos/$GITHUB_REPOSITORY/actions/runs?head_sha=$HEAD_SHA&event=pull_request&per_page=100")
  if ! printf '%s' "$runs" | jq -e '(.workflow_runs | length) == .total_count' > /dev/null; then
    fail "The runs of this commit do not fit one page: cannot pick the real run."
  fi
  real=$(printf '%s' "$runs" | jq -c --arg title "$run_title" --arg sha "$HEAD_SHA" --argjson n "$PR_NUMBER" \
    --arg base "$BASE_REF" --argjson fork "$fork" --arg hrepo "$HEAD_REPO" --arg href "$HEAD_REF" "$select_run")
  if [ -z "$real" ]; then
    none=$((none + 1))
    echo "no real run of this pull request on this commit yet ($none of $no_run_attempts)"
    if [ "$none" -ge "$no_run_attempts" ]; then
      fail "No real run of this pull request on this commit: push a commit or re-run this job once the real run exists."
    fi
    sleep "$nap"
    continue
  fi
  none=0
  status=$(printf '%s' "$real" | jq -r '.status')
  id=$(printf '%s' "$real" | jq -r '.id')
  echo "newest real run of this pull request on this commit: $id ($status:$(printf '%s' "$real" | jq -r '.conclusion'))"
  if [ "$status" != "completed" ]; then
    sleep "$nap"
    continue
  fi

  conclusion=$(printf '%s' "$real" | jq -r '.conclusion')
  case "$conclusion" in
    success | failure) ;;
    *) fail "The real run of this commit ended $conclusion, not success or failure." ;;
  esac

  # The run conclusion is red when only the guard failed, and a failed guard is judged by the edit run itself. So judge every other job.
  exempt=$(printf '%s\n' "${exempt_jobs[@]}" | jq -R . | jq -sc .)
  real_jobs=$(gh api "repos/$GITHUB_REPOSITORY/actions/runs/$id/jobs?filter=latest&per_page=100")
  edit_jobs=$(gh api "repos/$GITHUB_REPOSITORY/actions/runs/$GITHUB_RUN_ID/jobs?filter=latest&per_page=100")
  for jobs in "$real_jobs" "$edit_jobs"; do
    if ! printf '%s' "$jobs" | jq -e '(.jobs | length) == .total_count' > /dev/null; then
      fail "The jobs of a run do not fit one page: cannot check them."
    fi
  done
  # A pull request run skips some jobs by their job-level `if:` (the heavy jobs and `dependency cache`; check-gate.py rule 13). Those are the jobs that THIS run (an edit run, which is also a
  # pull request run) reports as skipped, and only for those is `skipped` in the real run a success. Every other job must be `success` there (a skipped `docs` or `actionlint` fails), and the
  # seed job keeps its exemption for `failure` and `cancelled`.
  verdict=$(jq -n --argjson real "$real_jobs" --argjson edit "$edit_jobs" --argjson exempt "$exempt" '
    ($edit.jobs | map(.name) | map(select(. as $n | any($exempt[]; . == $n) | not))) as $expected
    | ($edit.jobs | map(select(.status == "completed" and .conclusion == "skipped") | .name)) as $skipped_here
    | ($real.jobs | map(select(.name as $n | any($exempt[]; . == $n) | not))) as $gated
    | {expected: ($expected | length),
       missing: ($expected - ($gated | map(.name))),
       not_success: ($gated | map(select(
           (.status == "completed" and (.conclusion == "success"
              or (.conclusion == "skipped" and (.name as $n | $skipped_here | index($n) != null))
              or (.name == "dependency cache" and (.conclusion == "failure" or .conclusion == "cancelled")))) | not) | "\(.name)=\(.status):\(.conclusion)"))}')
  echo "gated jobs of the real run: $verdict"
  if [ "$(printf '%s' "$verdict" | jq '.expected')" -eq 0 ]; then
    fail "No gated job found in this run: cannot mirror the real run."
  fi
  if ! printf '%s' "$verdict" | jq -e '(.missing | length) == 0 and (.not_success | length) == 0' > /dev/null; then
    fail "The real run of this commit has gated jobs that are missing or did not succeed (above)."
  fi
  echo "Every gated job of the real run succeeded; the consumer-name guard is judged by this run."
  exit 0
done
fail "No finished real run of this pull request on this commit yet: re-run this job after it ends."

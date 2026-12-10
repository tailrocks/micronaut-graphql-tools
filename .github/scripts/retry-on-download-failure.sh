#!/usr/bin/env bash
# Runs a command and runs it again, after a wait, when it failed on a dependency download or resolution error. Gradle and Maven
# report every such failure (HTTP 429 or 5xx, a timeout, a dropped connection) as "Could not GET/HEAD/download/transfer/resolve",
# so only that message counts: a bare "Connection reset" or "Read timed out" is also what a failing test prints.
# A bare "Could not find <artifact>" counts too: it is how a transient 404 from a CDN edge appears. A dependency that really does
# not exist is retried as well, at the cost of the waits, but a "No matching variant" or a compile error still ends the run at once.
# Gradle retries a 429 itself, but 3 times within a quarter of a second, which does not outlast a rate limit; this wrapper
# waits a minute or more. Any other failure (a test, a compile error, a variant mismatch)
# ends the run at once, and the exit code is always that of the last attempt, so a real failure is never masked.
# A run that also failed a test or a check (--continue lets one run fail on both) is never run again: the rerun would hide the
# test failure behind a green retry, so the test failure ends the run at once. The one exception: a failed test block whose
# nested cause is an HTTP 429 or 5xx (a dependency download, e.g. a rate-limited Maven Central request that a test surfaced) is
# retried once, with the warning "retrying once"; a second test failure, a compile error or a deterministic failure ends the run.
# Accepted limitation (fails safe, no retry): when two test tasks print their 429 output before either failure block, the one
# pending 429 is consumed by the first block, so the second block is not retried. Sequential output (each task's output
# before its own block) retries both.
# The retries are bounded: at most 4 attempts (waits of 1, 2 and 3 units), and none once RETRY_BUDGET_SECONDS (default 900) have passed since the start,
# so a long build that fails late is not run again. A Gradle run that failed on "Could not find <artifact>" is retried with
# --refresh-dependencies: Gradle remembers a missing artifact for 24 hours, so a transient 404 from Maven Central would otherwise
# fail every retry at once, and, written into master's Gradle cache, would fail every later run until the entry expires.
# The checkPom task reports a runner repository access failure as "declares a non-resolvable dependency" for an artifact that
# exists; that message is retried like a download failure, with --refresh-dependencies, and a failed checkPom task does not
# count as a failed test or check. Usage: retry-on-download-failure.sh <command> [args...]
set -o pipefail
attempts=4
budget=${RETRY_BUDGET_SECONDS:-900}
unit=${RETRY_WAIT_SECONDS:-60}
log=$(mktemp)
trap 'rm -f "$log"' EXIT
download_failure='Could not (GET|HEAD|download|transfer|resolve|find) |declares a non-resolvable dependency'
guarded_download_failure='Could not (GET|HEAD|download|transfer|find) |Could not resolve (host|name|proxy) '
profiler_deterministic_failure='No matching variant|Compilation (failed|error)|There were failing tests|[0-9]+ tests completed, [0-9]+ failed|Cannot find a version|Could not find any matches'

only_download_failures() {
  # Gradle reports each failure separately under --continue. Each description must give a download cause.
  # The profiler reports failed Tooling API scenarios before its enclosing Exec task fails.
  # $1 = 1 allows one retry when the failing tests have a download cause: a "There were failing tests" line in a failure block
  # whose nested cause is an HTTP 429 or 5xx. Test lines outside a block are attributed to the blocks, and every block must pass.
  awk -F "'" -v download_failure="$download_failure" -v guarded_download_failure="$guarded_download_failure" \
    -v profiler_deterministic_failure="$profiler_deterministic_failure" -v allow_test_retry="${1:-0}" '
    function block_fails() {
      # An ordinary download block is not held back by a test failure that another block owns: the END check still ends
      # the run when no block owns the test failure (outside_tests with no any_block_test).
      return (!download || deterministic_failure) && !wrapper_failure
    }
    function record_profiler_failure(kind) {
      profiler_failure_seen = 1
      if (profiler_stage != "none") profiler_invocation_failure_seen = 1
      if (kind == "download") {
        if (profiler_result == "none") profiler_result = "download"
        else if (profiler_result == "other") profiler_result = "mixed"
      } else {
        if (profiler_result == "none") profiler_result = "other"
        else if (profiler_result == "download") profiler_result = "mixed"
      }
    }
    function finish_profiler_failure() {
      if (!profiler_failure_active) return
      finish_profiler_branch()
      record_profiler_failure(profiler_branch_count > 0 && profiler_branch_downloads == profiler_branch_count &&
        !profiler_branch_unrelated && !profiler_invalid ? "download" : "other")
      profiler_failure_active = 0
      profiler_failure_state = "none"
      profiler_root_seen = 0
      profiler_last_cause = ""
      profiler_branch_count = 0
      profiler_branch_downloads = 0
      profiler_branch_unrelated = 0
      profiler_branch_active = 0
    }
    function finish_profiler_branch() {
      if (!profiler_branch_active) return
      profiler_branch_count++
      if (profiler_failure_state == "download" && profiler_branch_transport) profiler_branch_downloads++
      else profiler_branch_unrelated = 1
      profiler_branch_active = 0
      profiler_branch_transport = 0
      profiler_last_cause = ""
    }
    function finish_profiler_context() {
      if (profiler_context != "none") finish_profiler_failure()
      profiler_context = "none"
    }
    function invalidate_profiler() {
      profiler_invalid = 1
      if (profiler_failure_active) profiler_failure_state = "unrelated"
      record_profiler_failure("other")
    }
    function classify_profiler_cause(cause, status_position, status_code) {
      if (profiler_branch_unrelated) {
        profiler_failure_state = "unrelated"
        return
      }
      if (profiler_failure_state == "unrelated") return
      if (cause ~ profiler_deterministic_failure) {
        profiler_failure_state = "unrelated"
        return
      }
      if (profiler_failure_state == "expect-root") {
        if (cause ~ /^org\.gradle\.tooling\.BuildException: Could not execute build using connection to Gradle (installation|distribution) / ||
          cause ~ /^org\.gradle\.tooling\.GradleConnectionException: (Could not connect to server|Could not install Gradle distribution) /) {
          profiler_failure_state = "chain"
        } else {
          profiler_failure_state = "unrelated"
        }
        return
      }
      if (!profiler_branch_active) profiler_branch_active = 1
      if (cause ~ /^org\.gradle\.internal\.resource\.HttpErrorStatusCodeException: Received status code / ||
        cause ~ /^org\.gradle\.internal\.resource\.transport\.http\.HttpRequestException: Could not (GET|HEAD|download|transfer|resolve) .*Received status code [0-9][0-9][0-9]/) {
        status_position = index(cause, "Received status code ")
        status_code = substr(cause, status_position + length("Received status code "), 3)
        if (status_code == "404" || status_code == "408" || status_code == "429" ||
          status_code ~ /^5[0-9][0-9]$/) {
          if (status_code == "404") profiler_404_seen = 1
          profiler_failure_state = "download"
          profiler_branch_transport = 1
          profiler_last_cause = "transport"
        } else {
          profiler_failure_state = "unrelated"
        }
        return
      }
      if (cause ~ /^org\.gradle\.internal\.resource\.transport\.http\.HttpRequestException: Could not (GET|HEAD|download|transfer|resolve) / ||
        cause ~ /^java\.net\.(ConnectException|NoRouteToHostException|SocketException|SocketTimeoutException|UnknownHostException):/) {
        profiler_failure_state = "download"
        profiler_branch_transport = 1
        profiler_last_cause = "transport"
        return
      }
      if (cause ~ /^org\.gradle\.api\.tasks\.TaskExecutionException: Execution failed for task / ||
        cause ~ /^org\.gradle\.api\.ProjectConfigurationException: A problem occurred configuring (root )?project / ||
        cause ~ /^org\.gradle\.api\.internal\.artifacts\.ivyservice\.TypedResolveException: Could not resolve all (files|artifacts|dependencies) for configuration / ||
        cause ~ /^org\.gradle\.internal\.resolve\.ModuleVersionResolveException: Could not resolve / ||
        cause ~ /^org\.gradle\.internal\.resolve\.ArtifactResolveException: Could (not download|not determine artifacts) / ||
        cause ~ /^org\.gradle\.api\.resources\.ResourceException: Could not get resource / ||
        cause ~ /^org\.gradle\.internal\.resource\.transport\.http\.HttpRequestException: Got socket exception during request\./ ||
        cause ~ /^org\.gradle\.internal\.exceptions\.DefaultMultiCauseException:/) {
        if (profiler_failure_state != "download") profiler_failure_state = "chain"
        if (cause ~ /ModuleVersionResolveException/) profiler_last_cause = "module-version"
        else if (cause ~ /DefaultMultiCauseException/) profiler_last_cause = "multi-cause"
        else profiler_last_cause = "wrapper"
        return
      }
      profiler_failure_state = "unrelated"
    }
    function finish_outer_failure() {
      if (!in_failure || !profile_task_in_block) return
      profile_outer_block_count++
      if (profile_outer_block_count == 1 && wrapper_failure) {
        profile_outer_block_valid = 1
      } else {
        profile_outer_block_valid = 0
      }
    }
    BEGIN {
      single_quote = sprintf("%c", 39)
      profiler_result = "none"
      profiler_stage = "none"
      profiler_context = "none"
      profiler_failure_state = "none"
      profiler_failure_active = 0
      profiler_failure_seen = 0
      profiler_invalid = 0
      profiler_scenario_count = 0
      profiler_expected_scenarios = 0
      profiler_inspection_seen = 0
      profiler_invocation_failure_seen = 0
      profile_outer_block_count = 0
      profile_outer_block_valid = 0
    }
    /^\* Writing results to / {
      if (profiler_stage != "none" && profiler_stage != "complete") {
        invalidate_profiler()
      } else {
        if (profiler_invocation_failure_seen) invalidate_profiler()
        profiler_stage = "setup"
        profiler_context = "setup"
        profiler_inspection_seen = 0
        profiler_scenario_count = 0
        profiler_expected_scenarios = 0
        profiler_invocation_failure_seen = 0
      }
      next
    }
    /^\* Inspecting the build using Gradle version/ {
      if (profiler_stage != "setup" || profiler_inspection_seen) invalidate_profiler()
      profiler_inspection_seen = 1
      next
    }
    /^\* Running scenario/ {
      finish_profiler_context()
      if (profiler_stage != "setup" && profiler_stage != "scenarios") invalidate_profiler()
      if (!profiler_inspection_seen || $0 !~ /^\* Running scenario .+ using Gradle .* \(scenario [0-9]+\/[0-9]+\)$/) {
        invalidate_profiler()
      } else {
        scenario_position = $0
        sub(/^.*\(scenario /, "", scenario_position)
        sub(/\).*$/, "", scenario_position)
        split(scenario_position, scenario_parts, "/")
        scenario_index = scenario_parts[1] + 0
        scenario_total = scenario_parts[2] + 0
        if (scenario_total < 1 || scenario_index != profiler_scenario_count + 1 ||
          (profiler_expected_scenarios && scenario_total != profiler_expected_scenarios)) {
          invalidate_profiler()
        } else {
          profiler_expected_scenarios = scenario_total
          profiler_scenario_count = scenario_index
        }
      }
      if (profiler_stage == "setup" && profiler_invocation_failure_seen) invalidate_profiler()
      profiler_stage = "scenarios"
      profiler_context = "scenario"
      next
    }
    /^\* Results written / {
      finish_profiler_context()
      if (profiler_stage != "scenarios" || !profiler_inspection_seen ||
        profiler_scenario_count != profiler_expected_scenarios) invalidate_profiler()
      profiler_stage = "complete"
      next
    }
    profiler_stage == "complete" && (/^ERROR:/ || /^Caused by: / || /^[[:space:]]*Suppressed: / ||
      /^Exception in thread / || /^([[:alnum:]_$]+\.)*[[:alnum:]_$]*(Exception|Error|Failure)(: .*)?$/) {
      invalidate_profiler()
      next
    }
    profiler_stage == "complete" && /^[[:blank:]]*Cause [0-9]+: / {
      invalidate_profiler()
      next
    }
    /^ERROR:/ {
      if ((profiler_stage == "setup" && profiler_context == "setup") ||
        (profiler_stage == "scenarios" && profiler_context == "scenario")) {
        if ($0 == "ERROR: failed to run build. See log file for details." &&
          !profiler_failure_active && profiler_inspection_seen) {
          profiler_failure_active = 1
          profiler_failure_state = "expect-root"
          profiler_root_seen = 0
          profiler_branch_count = 0
          profiler_branch_downloads = 0
          profiler_branch_unrelated = 0
          profiler_branch_active = 0
          profiler_branch_transport = 0
        } else {
          invalidate_profiler()
        }
        next
      }
    }
    /^FAILURE: Build (failed with an exception|completed with [0-9]+ failures?)\./ {
      if (profiler_stage == "setup") {
        finish_profiler_context()
        if (!profiler_failure_seen) record_profiler_failure("other")
        profiler_stage = "setup-failed"
      } else if (profiler_stage == "scenarios") {
        finish_profiler_context()
        if (!profiler_failure_seen) record_profiler_failure("other")
        profiler_stage = "incomplete"
        profiler_invalid = 1
      }
      next
    }
    profiler_failure_active && /^Caused by: / {
      cause = $0
      sub(/^Caused by: /, "", cause)
      if (!profiler_root_seen) {
        profiler_failure_state = "unrelated"
        profiler_branch_unrelated = 1
        next
      }
      if (!profiler_branch_active) profiler_branch_active = 1
      classify_profiler_cause(cause)
      next
    }
    profiler_failure_active && /^[[:blank:]]*Cause [0-9]+: / {
      if (!profiler_root_seen) {
        profiler_failure_state = "unrelated"
        profiler_branch_unrelated = 1
        profiler_branch_active = 0
        next
      }
      if (profiler_failure_state == "unrelated") {
        profiler_branch_unrelated = 1
        profiler_branch_active = 0
        profiler_branch_transport = 0
        profiler_last_cause = ""
      } else if (profiler_last_cause == "multi-cause") {
        profiler_branch_active = 0
        profiler_branch_transport = 0
        profiler_last_cause = ""
      } else {
        finish_profiler_branch()
      }
      profiler_failure_state = "chain"
      profiler_branch_active = 1
      cause = $0
      sub(/^[[:blank:]]*Cause [0-9]+: /, "", cause)
      classify_profiler_cause(cause)
      next
    }
    profiler_failure_active && /^[[:space:]]*Suppressed: / {
      profiler_failure_state = "unrelated"
      next
    }
    profiler_failure_active && /^([[:alnum:]_$]+\.)*[[:alnum:]_$]*(Exception|Error|Failure)(: .*)?$/ {
      if (profiler_failure_state == "expect-root") {
        classify_profiler_cause($0)
        profiler_root_seen = profiler_failure_state == "chain"
      }
      else profiler_failure_state = "unrelated"
      next
    }
    profiler_failure_active && (/^[[:blank:]]*at / || /^[[:blank:]]*\.\.\. [0-9]+ more$/) {
      next
    }
    profiler_failure_active && profiler_last_cause == "module-version" && /^Required by:$/ {
      profiler_last_cause = "required-by"
      next
    }
    profiler_failure_active && profiler_last_cause == "required-by" && /^[[:blank:]]+[^[:space:]]/ {
      next
    }
    profiler_failure_active && $0 ~ /^[[:space:]]*$/ { next }
    profiler_failure_active {
      profiler_failure_state = "unrelated"
      next
    }
    profiler_context != "none" && /^([[:alnum:]_$]+\.)*[[:alnum:]_$]*(Exception|Error|Failure)(: .*)?$/ {
      record_profiler_failure("other")
      next
    }
    profiler_context != "none" && /^Caused by: / {
      record_profiler_failure("other")
      next
    }
    /^> Task / {
      split($0, banner, /[[:space:]]+/)
      pom_task = banner[3] ~ /:checkPom$/ && banner[4] == "FAILED" ? banner[3] : ""
    }
    pom_task && /^(POM|BOM) / {
      if (/declares a non-resolvable dependency/) unresolved_pom[pom_task] = 1
      else invalid_pom[pom_task] = 1
    }
    /^\* What went wrong:$/ {
      finish_outer_failure()
      if (in_failure && block_fails()) exit 1
      in_failure = 1
      download = 0
      block_tests = 0
      nested_429 = 0
      deterministic_failure = 0
      wrapper_failure = 0
      wrapper_process_cause = 0
      wrapper_other_cause = 0
      failed_task = ""
      guarded_task = 0
      direct_cause = 0
      task_name = ""
      profile_task_in_block = 0
      outer_preamble = 0
      next
    }
    in_failure && /^\* (Try|Exception is):$|^=+$/ {
      finish_outer_failure()
      if (block_fails()) exit 1
      in_failure = 0
    }
    # The exception output of a failed test can carry the download cause before the outer FAILURE block starts.
    !in_failure && /(^|[:>][[:blank:]]*)(Could not (GET|HEAD|download|transfer|find) |Could not resolve (host|name|proxy) ).*Received status code (429|5[0-9][0-9])/ {
      pending_429 = 1
      if (case_open) case_download = 1
    }
    # Each failed case outside a block owns the download lines that follow it, until the next case or the summary.
    !in_failure && /^.* > .* FAILED$/ {
      if (case_open && !case_download) unproven_case = 1
      case_open = 1
      case_download = 0
    }
    /There were failing tests|^.* > .* FAILED$|[0-9]+ tests completed, [0-9]+ failed/ {
      if (!allow_test_retry) exit 1
      if (in_failure && /There were failing tests/) {
        block_tests = 1
        any_block_test = 1
        # A pending 429 is consumed by the first test block after it, so it cannot leak into a later test block.
        # It survives unrelated blocks (a 503 block with no test line) until that test block; the single retry bounds the leak.
        if (nested_429 || (pending_429 && !unproven_case)) download = 1
        pending_429 = 0
      } else {
        outside_tests = 1
        if (/tests completed, [0-9]+ failed/) {
          # The summary closes the cases of its test task: one case without a download cause means the 429 does not explain the task.
          if (case_open && !case_download) unproven_case = 1
          if (unproven_case) pending_429 = 0
          unproven_case = 0
          case_open = 0
          case_download = 0
        }
      }
      next
    }
    /^Execution failed for task / {
      failed_task = $2
      task_name = failed_task
      sub(/^.*:/, "", task_name)
      guarded_task = task_name != "checkPom" && task_name ~ /[Tt]est|check/
      profile_task_in_block = failed_task == ":test-suite-build:compileTimeProfile"
      if (profile_task_in_block) profiler_outer_task_seen = 1
      wrapper_failure = 0
      wrapper_process_cause = 0
      wrapper_other_cause = profile_task_in_block ? outer_preamble : 0
      if (profile_task_in_block && outer_preamble > 0) deterministic_failure = 1
      outer_preamble = 0
      if (guarded_task && !in_failure) exit 1
      next
    }
    in_failure && guarded_task && /^> / {
      direct_cause = 1
      if ($0 !~ /^> Could not resolve all (files|artifacts|dependencies) for configuration /) exit 1
    }
    # checkPom emits diagnostics with its task output, then only a report path in its failure description.
    in_failure && /^> POM verification failed\./ && unresolved_pom[failed_task] && !invalid_pom[failed_task] { download = 1 }
    in_failure {
      cause = $0
      sub(/^[[:blank:]]*(>[[:blank:]]+)?/, "", cause)
      if (failed_task == "" && cause != "") outer_preamble++
      if (guarded_task && cause ~ /No matching variant/) deterministic_failure = 1
      if (cause ~ /^Compilation (failed|error)/) exit 1
      if (profile_task_in_block) {
        if (outer_preamble == 0 &&
          cause ~ ("^Process " single_quote "command " single_quote ".*/test-suite-build/profiler/run\\.sh" single_quote single_quote " finished with non-zero exit value 1$") &&
          profiler_result == "download" &&
          profiler_failure_seen && !profiler_invalid &&
          (profiler_stage == "setup-failed" || profiler_stage == "complete")) {
          wrapper_process_cause++
        } else if (cause != "") {
          wrapper_other_cause++
        }
        wrapper_failure = wrapper_process_cause == 1 && wrapper_other_cause == 0
        if (wrapper_process_cause > 1 || wrapper_other_cause > 0) deterministic_failure = 1
        next
      }
      if (guarded_task && !direct_cause && cause ~ "^(" guarded_download_failure ")" && cause ~ /Received status code (429|5[0-9][0-9])/) {
        nested_429 = 1
        if (allow_test_retry && block_tests) download = 1
      }
      if ((!guarded_task || direct_cause) &&
        ((guarded_task && cause ~ "^(" guarded_download_failure ")") ||
          (!guarded_task && (cause ~ "^(" download_failure ")" || cause ~ /^POM .*declares a non-resolvable dependency/)))) download = 1
    }
    END {
      finish_profiler_context()
      finish_outer_failure()
      if (in_failure && block_fails()) exit 1
      if (outside_tests && !any_block_test) exit 1
      if (any_block_test) print "test_failure_retry"
      if (profiler_failure_seen && (!profiler_outer_task_seen || !profile_outer_block_valid)) exit 1
      if (profiler_outer_task_seen && !profile_outer_block_valid) exit 1
      if (profiler_result == "download" && profiler_404_seen && profiler_outer_task_seen && profile_outer_block_valid) {
        print "profiler_retry_404"
      }
    }
  ' "$log"
}

start=$SECONDS
refresh=()
profiler_retry=()
profiler_retry_home=0
test_retry_used=0
for attempt in $(seq 1 "$attempts"); do
  "$@" "${refresh[@]}" "${profiler_retry[@]}" 2>&1 | tee -a "$log"
  status=$?
  if [ "$status" -eq 0 ]; then
    exit 0
  fi
  wait=$((unit * attempt))
  if [ "$attempt" -eq "$attempts" ] || [ $((SECONDS - start + wait)) -ge "$budget" ] || \
    ! grep -qE "$download_failure" "$log"; then
    exit "$status"
  fi
  # A run that failed tests may be retried once, and only when the log has an HTTP 429 or 5xx and no deterministic failure.
  allow_test_retry=0
  if [ "$test_retry_used" -eq 0 ] && grep -qE 'Received status code (429|5[0-9][0-9])' "$log" && \
    ! grep -qE 'No matching variant|Compilation (failed|error)|Cannot find a version|Could not find any matches' "$log"; then
    allow_test_retry=1
  fi
  if ! profiler_retry_evidence=$(only_download_failures "$allow_test_retry"); then
    exit "$status"
  fi
  if grep -qx test_failure_retry <<<"$profiler_retry_evidence"; then
    test_retry_used=1
    echo "::warning title=failing tests with a download failure::Attempt $attempt of $attempts: the failing tests have a download cause (HTTP 429 or 5xx); retrying once, the only test-failure retry."
  fi
  if [ "$(basename "$1")" = gradlew ] && grep -qE 'Could not find [^ ]+|declares a non-resolvable dependency' "$log"; then
    refresh=(--refresh-dependencies)
  fi
  profiler_retry=()
  if [ "$(basename "$1")" = gradlew ] && [ "$profiler_retry_evidence" = profiler_retry_404 ]; then
    profiler_retry_home=1
  fi
  if [ "$(basename "$1")" = gradlew ] && [ "$profiler_retry_home" -eq 1 ]; then
    # Once a nested 404 may have poisoned the profiler's cache, every later retry gets a fresh home,
    # including retries triggered by a later 429 or 5xx. A 429-only run keeps the ordinary home.
    profiler_retry=(-PcompileTimeProfileRetryAttempt=$((attempt + 1)))
  fi
  echo "::warning title=dependency download failed::Attempt $attempt of $attempts failed on a download; retrying in ${wait}s."
  : > "$log"
  sleep "$wait"
done

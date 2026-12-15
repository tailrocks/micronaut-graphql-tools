#!/usr/bin/env bash
# Runs a command and runs it again, after a wait, when it failed on a dependency download or resolution error. Gradle and Maven
# report every such failure (HTTP 429 or 5xx, a timeout, a dropped connection) as "Could not GET/HEAD/download/transfer/resolve",
# so only that message counts: a bare "Connection reset" or "Read timed out" is also what a failing test prints.
# A bare "Could not find <artifact>" counts too: it is how a transient 404 from a CDN edge appears. A dependency that really does
# not exist is retried as well, at the cost of the waits, but a "No matching variant" or a compile error still ends the run at once.
# Gradle retries a 429 itself, but 3 times within a quarter of a second, which does not outlast a rate limit; this wrapper
# waits a minute or more. Any other failure (a test, a compile error, a variant mismatch)
# ends the run at once, and the exit code is always that of the last attempt, so a real failure is never masked.
# A failed test is retried only when every failed test's first cause line is a download failure (a 429, a 5xx, "Could not GET/resolve");
# a test with any other cause, or a summary that does not match the FAILED lines, ends the run at once, because a rerun would hide it
# behind a green retry.
# The retries are bounded: at most 4 attempts (waits of 1, 2 and 3 units), and none once RETRY_BUDGET_SECONDS (default 900) have passed since the start,
# so a long build that fails late is not run again. A Gradle run that failed on "Could not find <artifact>" is retried with
# --refresh-dependencies: Gradle remembers a missing artifact for 24 hours, so a transient 404 from Maven Central would otherwise
# fail every retry at once, and, written into 2.0.x's Gradle cache, would fail every later run until the entry expires.
# A "could not resolve plugin artifact '<marker>'" under "Plugin [id: ...] was not found" is a transient Plugin Portal failure, so it is
# retried the same way, because Gradle caches a missing plugin marker like a missing artifact.
# The checkPom task reports a runner repository access failure as "declares a non-resolvable dependency" for an artifact that
# exists; that message is retried like a download failure, with --refresh-dependencies, and a failed checkPom task does not
# count as a failed test or check.
# A Gradle client that loses its daemon prints only "Could not receive a message from the daemon." under "What went wrong": no test
# result and no failure summary reach the log (#1655), so nothing above can classify the run. That message is retried when a
# download failure line (a 429 or 5xx status, "Could not GET/HEAD/download") was printed before it and a failed test or task
# before it was itself classified as a download failure (below), and not otherwise: a lost daemon with no such failure in
# front of it is not explained, so it ends the run. The tests that did fail before the daemon was lost are still classified, so a
# deterministic failure among them ends the run too.
# A failed Spock test prints "Condition failed with Exception:" or "Condition not satisfied:" first, which says nothing about the cause,
# so its whole block (every indented line up to the next line at column 0) is read, and the test counts as a download failure only when
# a download failure IS its cause: the header is "Condition failed with Exception:" (a thrown exception, not a false assertion), the
# first exception line of the block is a java.lang.AssertionError (CorpusRunner reports a nested build failure that way) or a Gradle
# TypedResolveException, and the block holds a resolution chain, "Execution failed for task ..." followed by
# "> Could not resolve all files/artifacts/dependencies for configuration ...", whose deeper "> " lines are all download steps (Could not
# download/get resource/GET/HEAD, Could not resolve host) and end in "Received status code 429/5xx" or "Could not resolve host". Any
# other exception line, a "Caused by:" of another class, a "> " line outside such a chain, a timeout, a MultipleFailureException, a
# nested "There were failing tests" or a deterministic marker (a Kotlin/KSP "e: " or javac "error: " line, "No matching variant",
# "Compilation failed") disqualifies it: a 429 line printed inside an assertion dump, next to an NPE or in a test's captured output is not
# the cause. A nested build's own "> Task :x FAILED" line is indented inside the test output, so it counts neither as a failed test nor
# as a failed task: only column 0 lines of the outer build do.
# A failed TestKit test starts with "org.gradle.testkit.runner.UnexpectedBuildFailure: Unexpected build execution failure ..." and an
# indented "Output:" that is the whole output of the nested build (#1658). It counts as a download failure only when that nested
# output gives a download as its one failure: a single "* What went wrong:" (a second one, or "Build completed with N failures", is
# another failure) whose description is "Execution failed for task ..." followed by "> Could not resolve all files/artifacts/
# dependencies for configuration ...", and only resolution steps below it (Could not resolve <module>, "Required by:" with its project
# lines, Could not parse POM, Could not download, Could not get resource, Could not GET/HEAD), every branch ending in "Received status
# code 429/5xx" or "Could not resolve host". The nested output holds no other failure (a failed nested test, "There were failing
# tests", an "e: " or "error: " compile line, "Compilation failed", "No matching variant", an exception line before the description), its
# stack trace names only Gradle exceptions, and nothing but the outer stack frames follows "BUILD FAILED". A 429 line printed by a
# nested task that passed does not count, and neither does a chain that ends in "Could not find <artifact>": the nested build is not
# the wrapper's own, a missing dependency in a sample is as likely real as a transient 404, and the --refresh-dependencies of a retry
# is not passed on to the runner of a nested build, so that failure ends the run.
# A lost daemon is retried only when a FAILED test or task of the same run was classified as a download failure by those rules: a
# download failure line in a passed test's output or in the build log does not count.
# A task whose failure description has "There were failing tests" and any other cause line is not retried, whatever the task is named.
# Usage: retry-on-download-failure.sh <command> [args...]
set -o pipefail
attempts=4
budget=${RETRY_BUDGET_SECONDS:-900}
unit=${RETRY_WAIT_SECONDS:-60}
log=$(mktemp)
trap 'rm -f "$log"' EXIT
download_failure='Could not (GET|HEAD|download|transfer|resolve|find) |declares a non-resolvable dependency|- Plugin Repositories [(]could not resolve plugin artifact '
guarded_download_failure='Could not (GET|HEAD|download|transfer|find) |Could not resolve (host|name|proxy) '
test_download_failure='Could not (GET|HEAD|download|transfer|resolve) |Received status code (429|5[0-9][0-9])|Could not resolve (host|name|proxy) '
daemon_download_failure='Received status code (429|5[0-9][0-9])|Could not (GET|HEAD|download) '
spock_deterministic_failure='(^|[[:space:]|>])e: |: error: |No matching variant|Compilation (failed|error)'
spock_block_other_failure='TEST TIMEOUT|MultipleFailureException|There were failing tests|Suppressed: |Condition (failed|not satisfied)'
spock_exception_line='^([a-z][a-zA-Z0-9_]*[.])+[A-Za-z0-9_$]*(Exception|Error|Failure)(: .*)?$'
spock_head_allowed='^(java[.]lang[.]AssertionError|org[.]gradle[.]api[.]internal[.]artifacts[.]ivyservice[.]TypedResolveException)$'
spock_chain_step='^> (Could not (download|get resource|GET|HEAD) |Received status code (429|5[0-9][0-9])( |$)|Could not resolve (host|name|proxy) )'
spock_chain_terminal='^> (Received status code (429|5[0-9][0-9])( |$)|Could not (GET|HEAD) .*Received status code (429|5[0-9][0-9])( |$)|Could not resolve (host|name|proxy) )'
testkit_chain_step='^> Could not (resolve [^[:space:]]+:[^[:space:]]+|resolve all (files|artifacts|dependencies) for configuration |parse POM |download |get resource |GET |HEAD )|^> (Received status code (429|5[0-9][0-9])( |$)|Could not resolve (host|name|proxy) )'
testkit_exception_class='^(org[.]gradle[.]|java[.]net[.]UnknownHostException$)'
profiler_deterministic_failure='No matching variant|Compilation (failed|error)|There were failing tests|[0-9]+ tests completed, [0-9]+ failed|Cannot find a version|Could not find any matches'

# Succeeds when the run ended with the lost-daemon failure and a download failure line came before it (the daemon died with the
# failure in flight, and its summary never reached the client).
daemon_lost_after_download() {
  awk -v download_failure="$daemon_download_failure" '
    $0 ~ download_failure { download_seen = 1 }
    /^Could not receive a message from the daemon[.]$/ && previous == "* What went wrong:" && download_seen { lost = 1 }
    { previous = $0 }
    END { exit !lost }
  ' "$log"
}

only_download_failures() {
  # Gradle reports each failure separately under --continue. Each description must give a download cause.
  # The profiler reports failed Tooling API scenarios before its enclosing Exec task fails.
  # $1 is 1 when the run ended with a lost daemon that followed a download failure: that message then counts as the download cause.
  awk -F "'" -v download_failure="$download_failure" -v guarded_download_failure="$guarded_download_failure" -v daemon_lost="$1" \
    -v profiler_deterministic_failure="$profiler_deterministic_failure" -v test_download_failure="$test_download_failure" \
    -v spock_deterministic_failure="$spock_deterministic_failure" -v block_other_failure="$spock_block_other_failure" \
    -v exception_line="$spock_exception_line" -v block_head_allowed="$spock_head_allowed" \
    -v block_chain_step="$spock_chain_step" -v block_chain_terminal="$spock_chain_terminal" \
    -v tk_chain_step="$testkit_chain_step" -v tk_exception_class="$testkit_exception_class" '
    # The block of a failed Spock test: the indented lines after its "Condition ..." header, up to the next line at column 0.
    # It is a download failure only when it is a thrown exception whose chain is a Gradle resolution failure ending in a download
    # step (see the header of this file); anything else in it, or no such chain, makes the test an ordinary failure.
    function close_block_chain() {
      if (block_chain_last ~ block_chain_terminal) block_chain_ok++
      else block_bad = 1
      block_chain_open = 0
    }
    function scan_block_line(raw,   line, text, indent, rest) {
      line = raw
      sub(/[[:space:]]+$/, "", line)
      if (line ~ spock_deterministic_failure || line ~ block_other_failure) block_bad = 1
      text = line
      sub(/^[[:space:]|]+/, "", text)
      if (text == "" || text ~ /^at / || text ~ /^[.][.][.] [0-9]+ more$/ || text ~ /^<.*>$/) return
      indent = length(line) - length(text)
      if (block_chain_open) {
        if (text ~ /^> / && indent > block_chain_indent) {
          block_chain_last = text
          if (text !~ block_chain_step) block_bad = 1
          return
        }
        close_block_chain()
      }
      if (!block_head_seen) {
        if (text ~ exception_line) {
          block_head_seen = 1
          block_head_class = text
          sub(/:.*$/, "", block_head_class)
          if (block_head_class !~ block_head_allowed) block_bad = 1
        }
        return
      }
      if (text ~ exception_line) {
        block_bad = 1
      } else if (text ~ /^Caused by: /) {
        rest = text
        sub(/^Caused by: /, "", rest)
        sub(/:.*$/, "", rest)
        if (rest != block_head_class) block_bad = 1
      } else if (text ~ /^Execution failed for task /) {
        block_exec_seen = 1
      } else if (text ~ /^> /) {
        if (block_exec_seen && text ~ /^> Could not resolve all (files|artifacts|dependencies) for configuration /) {
          block_chain_open = 1
          block_chain_indent = indent
          block_chain_last = text
        } else {
          block_bad = 1
        }
      }
    }
    # The block of a failed TestKit build: "org.gradle.testkit.runner.UnexpectedBuildFailure: ..." and the indented lines up to the
    # next line at column 0. It holds the whole output of the nested build (the header of this file gives the rule). The phases
    # follow that output: 0 the message line, 1 "Output:" and the task lines, 2 the failure description under "* What went wrong:",
    # 3 "* Try:", 4 "* Exception is:" (the nested stack trace), 5 "BUILD FAILED" and what follows (the outer stack trace).
    function tk_leaf(step) {
      if (step !~ block_chain_terminal) tk_bad = 1
      tk_leaves++
    }
    function tk_close_description() {
      if (tk_prev != "") tk_leaf(tk_prev)
      tk_prev = ""
    }
    function tk_enter(phase) {
      if (tk_phase == 2) tk_close_description()
      tk_phase = phase
    }
    function scan_tk_line(raw,   line, text, indent, class) {
      line = raw
      sub(/[[:space:]]+$/, "", line)
      if (line ~ spock_deterministic_failure || line ~ block_other_failure || line ~ /[0-9]+ tests? completed, [0-9]+ failed/) tk_bad = 1
      text = line
      sub(/^[[:space:]|]+/, "", text)
      if (text == "") return
      if (text ~ /^at / || text ~ /^[.][.][.] [0-9]+ more$/) {
        if (tk_phase < 4) tk_bad = 1
        return
      }
      indent = length(line) - length(text)
      if (text == "Output:" && tk_phase == 0) { tk_phase = 1; return }
      if (text == "FAILURE: Build failed with an exception." && tk_phase == 1 && !tk_failure_seen) { tk_failure_seen = 1; return }
      if (text == "* What went wrong:" && tk_phase == 1 && tk_failure_seen) { tk_wrong_seen = 1; tk_enter(2); return }
      if (text == "* Try:" && tk_phase == 2) { tk_enter(3); return }
      if (text == "* Exception is:" && (tk_phase == 2 || tk_phase == 3)) { tk_enter(4); return }
      if (text ~ /^BUILD FAILED/ && tk_phase >= 2 && tk_phase < 5) { tk_enter(5); return }
      if (text ~ /^FAILURE: / || text ~ /^[*] /) { tk_bad = 1; return }
      if (tk_phase == 1) {
        if (text ~ exception_line || text ~ /^Caused by: / || (text ~ / > .* FAILED$/ && text !~ /^> Task /)) tk_bad = 1
      } else if (tk_phase == 2) {
        if (!tk_head_seen) {
          if (text ~ /^Execution failed for task /) tk_head_seen = 1
          else tk_bad = 1
        } else if (text ~ /^> /) {
          if (!tk_config_seen) {
            if (text ~ /^> Could not resolve all (files|artifacts|dependencies) for configuration /) tk_config_seen = 1
            else tk_bad = 1
          } else if (text !~ tk_chain_step) {
            tk_bad = 1
          }
          if (tk_prev != "" && indent <= tk_prev_indent) tk_leaf(tk_prev)
          tk_prev = text
          tk_prev_indent = indent
          tk_required = 0
        } else if (text == "Required by:") {
          tk_required = 1
        } else if (!(tk_required && text ~ /^(root )?project /)) {
          tk_bad = 1
        }
      } else if (tk_phase == 3) {
        if (text ~ exception_line || text ~ /^Caused by: /) tk_bad = 1
      } else if (tk_phase == 4) {
        if (text ~ exception_line) {
          class = text
          sub(/:.*$/, "", class)
          if (class !~ tk_exception_class) tk_bad = 1
          tk_required = 0
        } else if (text ~ /^Caused by: /) {
          class = text
          sub(/^Caused by: /, "", class)
          sub(/:.*$/, "", class)
          if (class !~ tk_exception_class) tk_bad = 1
          tk_required = 0
        } else if (text == "Required by:") {
          tk_required = 1
        } else if (!(tk_required && text ~ /^(root )?project /)) {
          tk_bad = 1
        }
      } else if (text !~ /^[0-9]+ actionable tasks?: /) {
        tk_bad = 1
      }
    }
    function start_tk_block() {
      block_tk = 1
      tk_phase = 0
      tk_bad = 0
      tk_failure_seen = 0
      tk_wrong_seen = 0
      tk_head_seen = 0
      tk_config_seen = 0
      tk_required = 0
      tk_prev = ""
      tk_prev_indent = 0
      tk_leaves = 0
    }
    function tk_download_failure() {
      if (tk_phase == 2) tk_close_description()
      return tk_phase == 5 && tk_wrong_seen && tk_config_seen && tk_leaves > 0 && !tk_bad
    }
    function close_test_block() {
      if (!test_block) return
      if (block_tk) {
        if (tk_download_failure()) test_download++
        else test_other++
      } else {
        if (block_chain_open) close_block_chain()
        if (block_exception && block_head_seen && block_chain_ok > 0 && !block_bad) test_download++
        else test_other++
      }
      test_block = 0
      block_tk = 0
    }
    # Closes the failure description that is open: a failed task whose description gave a download cause is evidence for a lost daemon.
    function finish_failure() {
      if (in_failure && failed_task != "" && download && !deterministic_failure) task_download = 1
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
        cause ~ /^org\.gradle\.internal\.exceptions\.LocationAwareException: Execution failed for task / ||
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
    test_block && /^[^[:space:]]/ { close_test_block() }
    test_block { if (block_tk) scan_tk_line($0); else scan_block_line($0); next }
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
    profiler_failure_active && /^\* Stopping daemons$/ { next }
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
      finish_failure()
      if (in_failure && ((!download || deterministic_failure) && !wrapper_failure)) exit 1
      in_failure = 1
      download = 0
      deterministic_failure = 0
      wrapper_failure = 0
      wrapper_process_cause = 0
      wrapper_other_cause = 0
      failed_task = ""
      guarded_task = 0
      direct_cause = 0
      failing_tests_cause = 0
      other_direct_cause = 0
      task_name = ""
      profile_task_in_block = 0
      outer_preamble = 0
      next
    }
    in_failure && /^\* (Try|Exception is):$|^=+$/ {
      finish_outer_failure()
      finish_failure()
      if ((!download || deterministic_failure) && !wrapper_failure) exit 1
      in_failure = 0
    }
    # A failed test counts as a download failure only when the first line after its FAILED line gives a download cause.
    # Any other failed test, a summary that does not match the count, or a test failure without its FAILED lines ends the run.
    function test_ok_so_far() {
      return test_failed > 0 && test_other == 0 && test_pending == 0 && test_download == test_failed &&
        (!test_summary_seen || test_summary_failed == test_failed)
    }
    / tests? completed, [0-9]+ failed/ {
      line = $0
      sub(/^.* tests? completed, /, "", line)
      test_summary_seen = 1
      test_summary_failed = line + 0
      next
    }
    /^[^[:space:]>].* > .* FAILED$/ {
      if (test_pending) test_other++
      test_failed++
      test_pending = 1
      next
    }
    test_pending && /[^[:space:]]/ {
      if ($0 ~ /^[[:space:]]*Condition (failed|not satisfied)/) {
        test_block = 1
        block_exception = ($0 ~ /Condition failed with Exception:/)
        block_bad = 0
        block_head_seen = 0
        block_head_class = ""
        block_exec_seen = 0
        block_chain_open = 0
        block_chain_ok = 0
        block_chain_last = ""
        test_pending = 0
        next
      }
      if ($0 ~ /^[[:space:]]*org[.]gradle[.]testkit[.]runner[.]UnexpectedBuildFailure: /) {
        test_block = 1
        start_tk_block()
        test_pending = 0
        next
      }
      if ($0 ~ test_download_failure) test_download++
      else test_other++
      test_pending = 0
      next
    }
    !in_failure && /There were failing tests/ { test_summary_seen_text = 1; next }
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
    in_failure && /^> There were failing tests/ {
      test_summary_seen_text = 1
      failing_tests_cause = 1
      if (other_direct_cause) deterministic_failure = 1
      if (test_ok_so_far()) download = 1
      next
    }
    # Whatever the task is named, a description that gives "There were failing tests" and another cause is not only the tests.
    in_failure && /^> / && $0 !~ /^> Could not resolve all (files|artifacts|dependencies) for configuration / {
      other_direct_cause = 1
      if (failing_tests_cause) deterministic_failure = 1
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
      if (daemon_lost && !guarded_task && cause ~ /^Could not receive a message from the daemon[.]$/ &&
        (test_ok_so_far() || task_download)) download = 1
      if ((!guarded_task || direct_cause) &&
        ((guarded_task && cause ~ "^(" guarded_download_failure ")") ||
          (!guarded_task && (cause ~ "^(" download_failure ")" || cause ~ /^POM .*declares a non-resolvable dependency/)))) download = 1
    }
    END {
      close_test_block()
      if (test_pending) test_other++
      if ((test_failed > 0 || test_summary_seen_text || test_summary_seen) && !test_ok_so_far()) exit 1
      finish_profiler_context()
      finish_outer_failure()
      finish_failure()
      if (in_failure && ((!download || deterministic_failure) && !wrapper_failure)) exit 1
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
for attempt in $(seq 1 "$attempts"); do
  "$@" "${refresh[@]}" "${profiler_retry[@]}" 2>&1 | tee -a "$log"
  status=$?
  if [ "$status" -eq 0 ]; then
    exit 0
  fi
  wait=$((unit * attempt))
  if [ "$attempt" -eq "$attempts" ] || [ $((SECONDS - start + wait)) -ge "$budget" ] || \
    { ! grep -qE "$download_failure" "$log" && ! daemon_lost_after_download; }; then
    exit "$status"
  fi
  lost=0
  if daemon_lost_after_download; then lost=1; fi
  if ! profiler_retry_evidence=$(only_download_failures "$lost"); then
    exit "$status"
  fi
  if [ "$(basename "$1")" = gradlew ] && grep -qE "Could not find [^ ]+|declares a non-resolvable dependency|could not resolve plugin artifact '" "$log"; then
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

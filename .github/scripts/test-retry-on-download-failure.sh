#!/usr/bin/env bash
# Stub test of retry-on-download-failure.sh: no network, no Gradle. Run by the actionlint job.
set -uo pipefail
script="$(cd "$(dirname "$0")" && pwd)/retry-on-download-failure.sh"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export RETRY_WAIT_SECONDS=0
failures=0

# stub <name> <first-attempt output> <first-attempt exit code>: fails once with the output, then succeeds.
stub() {
  cat > "$work/$1" <<STUB
#!/usr/bin/env bash
count=\$(cat "$work/$1.count" 2>/dev/null || echo 0)
echo \$((count + 1)) > "$work/$1.count"
if [ "\$count" -eq 0 ]; then printf '%s\n' "$2"; exit $3; fi
echo recovered
STUB
  chmod +x "$work/$1"
}

# expect <name> <expected exit code> <expected runs> <expected output substring>
expect() {
  local out status runs
  out=$("$script" "$work/$1" 2>&1 | tee "$work/$1.out")
  status=${PIPESTATUS[0]}
  runs=$(cat "$work/$1.count")
  if [ "$status" -ne "$2" ] || [ "$runs" -ne "$3" ] || ! grep -qF "$4" <<<"$out"; then
    echo "FAIL $1: exit $status (want $2), runs $runs (want $3), output: $out"
    failures=$((failures + 1))
  else
    echo "ok   $1"
  fi
}

stub download "Could not GET 'https://repo.maven.apache.org/x'. Received status code 429" 3
expect download 0 2 recovered
stub plain "boom" 5
expect plain 5 1 boom
stub transport "java.io.IOException: Connection reset" 4
expect transport 4 1 "Connection reset"
stub mixed "Could not GET 'x'.
There were failing tests" 1
expect mixed 1 1 "failing tests"
stub failedtask "Execution failed for task ':test-suite-java:test'.
> Could not resolve com.example:x:1" 1
expect failedtask 1 1 "Execution failed"
for task in test compileTestJava check; do
  stub "resolution-$task" "* What went wrong:
Execution failed for task ':example:$task'.
> Could not resolve all files for configuration ':example:testRuntimeClasspath'.
   > Could not GET 'https://repo.maven.apache.org/x'. Received status code 429

* Try:" 1
  expect "resolution-$task" 0 2 recovered
done
stub variant "* What went wrong:
Execution failed for task ':example:test'.
> Could not resolve all files for configuration ':example:testRuntimeClasspath'.
   > No matching variant of com.example:library:1.0 was found.

* Try:" 1
expect variant 1 1 "No matching variant"
stub variantanddownload "* What went wrong:
Execution failed for task ':example:test'.
> Could not resolve all files for configuration ':example:testRuntimeClasspath'.
   > Could not GET 'https://repo.maven.apache.org/x'. Received status code 429
   > No matching variant of com.example:library:1.0 was found.

* Try:" 1
expect variantanddownload 1 1 "No matching variant"
stub nestedtest "* What went wrong:
Execution failed for task ':example:test'.
> Test execution failed.
   > Could not GET 'https://repo.maven.apache.org/x'. Received status code 429

* Try:" 1
expect nestedtest 1 1 "Test execution failed"
stub resolution404 "* What went wrong:
Execution failed for task ':example:test'.
> Could not resolve all files for configuration ':example:testRuntimeClasspath'.
   > Could not GET 'https://repo.maven.apache.org/x'. Received status code 404

* Try:" 1
expect resolution404 0 2 recovered
# stubn <name> <failing attempts> <output> <exit code>: fails that many times with the output, then succeeds.
stubn() {
  cat > "$work/$1" <<STUB
#!/usr/bin/env bash
count=\$(cat "$work/$1.count" 2>/dev/null || echo 0)
echo \$((count + 1)) > "$work/$1.count"
if [ "\$count" -lt $2 ]; then printf '%s\n' "$3"; exit $4; fi
echo recovered
STUB
  chmod +x "$work/$1"
}
stubn repeated429 3 "Could not GET 'https://repo.maven.apache.org/x'. Received status code 429" 1
expect repeated429 0 4 recovered
stubn exhausted429 4 "Could not GET 'https://repo.maven.apache.org/x'. Received status code 429" 1
expect exhausted429 1 4 "429"
stub bare404 "* What went wrong:
Could not resolve all files for configuration ':app:compileClasspath'.
> Could not find groovy-4.0.0.jar (org.apache.groovy:groovy:4.0.0).
  Searched in the following locations:
    - https://repo.maven.apache.org/maven2/groovy-4.0.0.jar

* Try:" 1
expect bare404 0 2 recovered
stub find404test "* What went wrong:
Execution failed for task ':example:test'.
> Could not resolve all files for configuration ':example:testRuntimeClasspath'.
   > Could not find groovy-4.0.0.jar (org.apache.groovy:groovy:4.0.0).

* Try:" 1
expect find404test 0 2 recovered
stub findandcompile "* What went wrong:
Execution failed for task ':example:compileJava'.
> Compilation failed; see the compiler error output for details.
> Could not find groovy-4.0.0.jar (org.apache.groovy:groovy:4.0.0).

* Try:" 1
expect findandcompile 1 1 "Compilation failed"
stub findandvariant "* What went wrong:
Execution failed for task ':example:test'.
> Could not resolve all files for configuration ':example:testRuntimeClasspath'.
   > Could not find groovy-4.0.0.jar (org.apache.groovy:groovy:4.0.0).
   > No matching variant of com.example:library:1.0 was found.

* Try:" 1
expect findandvariant 1 1 "No matching variant"
stub realfailure "FAILED: ExampleSpec > does something
1 tests completed, 1 failed
Connection reset" 1
expect realfailure 1 1 "tests completed"
# A failed test whose nested cause is an HTTP 429 is retried once; the failing test line sits outside the failure block.
issue_log="ClientLayoutsSampleTest > everyLayout() FAILED
1 tests completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-codegen:test'.
> There were failing tests. See the report at: file:///x
   > Could not GET 'https://repo.maven.apache.org/x'. Received status code 429

* Try:"
stub issue429 "$issue_log" 1
expect issue429 0 2 recovered
# The same failure with a compile error in the log is never retried.
stub issue429compile "$issue_log
Compilation failed; see the compiler error output for details." 1
expect issue429compile 1 1 "Compilation failed"
# A retry for failing tests is allowed once: the second run with failing tests ends the build.
stubn issue429cap 2 "$issue_log" 1
expect issue429cap 1 2 "failing tests"
# A failing test outside any failure block with a download failure in an unrelated (non-test) block is never retried.
stub unattributed "ClientLayoutsSampleTest > everyLayout() FAILED
* What went wrong:
Execution failed for task ':example:compileClasspath'.
> Could not resolve all files for configuration ':example:compileClasspath'.
   > Could not GET 'https://repo.maven.apache.org/x'. Received status code 429

* Try:" 1
expect unattributed 1 1 "Could not GET"
# Replay: the test's own exception prints the 429 before the outer FAILURE block starts.
replay_pending="ClientLayoutsSampleTest > everyLayout() FAILED
    org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'. Received status code 429 from server
1 tests completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':x:test'.
> There were failing tests. See the report at: file:///x

* Try:"
stub replayPending "$replay_pending" 1
expect replayPending 0 2 recovered
# Replay: a --continue run whose test block has a nested 429 and whose compile block has a 503 download cause retries.
replay_other_block="Test > case FAILED
1 tests completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':x:test'.
> There were failing tests. See the report at: file:///x
   > Could not GET 'https://repo.maven.apache.org/x'. Received status code 429

* Try:

* What went wrong:
Execution failed for task ':x:compileJava'.
> Could not resolve all files for configuration ':x:compileClasspath'.
   > Could not GET 'https://repo.maven.apache.org/y'. Received status code 503

* Try:"
stub replayOtherBlock "$replay_other_block" 1
expect replayOtherBlock 0 2 recovered
stubn replayOtherBlockCap 2 "$replay_other_block" 1
expect replayOtherBlockCap 1 2 "failing tests"
# Negative: a genuine test failure with no download cause stays, even with a 503 download block elsewhere.
stub genuineTest "Test > case FAILED
1 tests completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':x:test'.
> There were failing tests. See the report at: file:///x

* Try:

* What went wrong:
Execution failed for task ':x:compileJava'.
> Could not resolve all files for configuration ':x:compileClasspath'.
   > Could not GET 'https://repo.maven.apache.org/y'. Received status code 503

* Try:" 1
expect genuineTest 1 1 "failing tests"
# Negative: a compile error in the log is never retried, even with a test failure and a 429.
stub replayCompile "$replay_pending
Compilation failed; see the compiler error output for details." 1
expect replayCompile 1 1 "Compilation failed"
# Negative: a deterministic failure (no matching variant) in the log is never retried.
stub replayVariant "$replay_other_block
No matching variant of com.example:library:1.0 was found." 1
expect replayVariant 1 1 "No matching variant"
# stub2 <name> <first output> <first exit code> <second output> <second exit code>: a different outcome per attempt.
stub2() {
  cat > "$work/$1" <<STUB
#!/usr/bin/env bash
count=\$(cat "$work/$1.count" 2>/dev/null || echo 0)
echo \$((count + 1)) > "$work/$1.count"
if [ "\$count" -eq 0 ]; then printf '%s\n' "$2"; exit $3; fi
printf '%s\n' "$4"; exit $5
STUB
  chmod +x "$work/$1"
}
# (a) A pending 429 (the test's own output), an unrelated 503 download block, then the test block: retried once.
pending_other="ClientLayoutsSampleTest > everyLayout() FAILED
    org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'. Received status code 429 from server

* What went wrong:
Execution failed for task ':x:compileJava'.
> Could not resolve all files for configuration ':x:compileClasspath'.
   > Could not GET 'https://repo.maven.apache.org/y'. Received status code 503

* Try:

* What went wrong:
Execution failed for task ':x:test'.
> There were failing tests. See the report at: file:///x

* Try:"
stub pendingOther "$pending_other" 1
expect pendingOther 0 2 recovered
# (b) The same shape, and the final test failure repeats on the second run: the retry cap ends the run after 2 runs.
stubn pendingOtherCap 2 "$pending_other" 1
expect pendingOtherCap 1 2 "failing tests"
# (c1) A genuine test failure with no download cause anywhere in the log: never retried.
stub genuineNoDownload "Test > case FAILED
1 tests completed, 1 failed

* What went wrong:
Execution failed for task ':x:test'.
> There were failing tests. See the report at: file:///x

* Try:" 1
expect genuineNoDownload 1 1 "failing tests"
# (c2) Bounded leak: a pending 429 with no "* Try:" line is consumed by the first test block (one retry). If the second run
# fails with a genuine test failure and no download cause, the run ends after 2 runs.
stub2 leakBounded "ClientLayoutsSampleTest > everyLayout() FAILED
    org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'. Received status code 429 from server

* What went wrong:
Execution failed for task ':x:test'.
> There were failing tests. See the report at: file:///x" 1 "Test > case FAILED
1 tests completed, 1 failed

* What went wrong:
Execution failed for task ':x:test'.
> There were failing tests. See the report at: file:///x

* Try:" 1
expect leakBounded 1 2 "failing tests"
# (d) Negative: one case with a 429 and one assertion failure in the same test task. The 429 explains only its own case,
# so the task is not retried (1 attempt).
stub caseAndAssertion "Test > caseA FAILED
    org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'. Received status code 429 from server
Test > caseB FAILED
    java.lang.AssertionError: expected 1 but was 2
1 tests completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':x:test'.
> There were failing tests. See the report at: file:///x

* Try:" 1
expect caseAndAssertion 1 1 "failing tests"
profiler_header="* Writing results to /tmp/profiler-output
* Inspecting the build using Gradle version 9.9.2"
profiler_footer="FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-build:compileTimeProfile'.
> Process 'command '/tmp/workspace/test-suite-build/profiler/run.sh'' finished with non-zero exit value 1

* Try:"
export PROFILE_WORK="$work"
mkdir -p "$work/profile-mixed-bin"
cat > "$work/profile-mixed-bin/gradlew" <<'MIXED'
#!/usr/bin/env bash
count=$(cat "$PROFILE_WORK/profile-mixed-status.count" 2>/dev/null || echo 0)
echo $((count + 1)) > "$PROFILE_WORK/profile-mixed-status.count"
retry=$(printf '%s\n' "${*}" | sed -n 's/.*-PcompileTimeProfileRetryAttempt=\([0-9]*\).*/\1/p')
printf '%s\n' "${retry:-none}" >> "$PROFILE_WORK/profile-mixed-retries"
case "$count" in
  0) retry=; status=404 ;;
  1) retry=; status=503 ;;
  *) echo recovered; exit 0 ;;
esac
if [ "$status" = 404 ]; then status_text='Not Found'; else status_text='Service Unavailable'; fi
cat <<FAILURE
> Task :test-suite-build:compileTimeProfile FAILED
* Writing results to /tmp/profiler-output
* Inspecting the build using Gradle version 9.9.2
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':resolveDependency' (registered in build file 'build.gradle').
Caused by: org.gradle.api.internal.artifacts.ivyservice.TypedResolveException: Could not resolve all files for configuration ':probe'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
Caused by: org.gradle.internal.resource.HttpErrorStatusCodeException: Received status code $status from server: $status_text
* Results written to /tmp/profiler-output/results
FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-build:compileTimeProfile'.
> Process 'command '/tmp/workspace/test-suite-build/profiler/run.sh'' finished with non-zero exit value 1

* Try:
FAILURE
exit 1
MIXED
chmod +x "$work/profile-mixed-bin/gradlew"
: > "$work/profile-mixed-retries"
profile_mixed_out=$("$script" "$work/profile-mixed-bin/gradlew" 2>&1 | tee "$work/profile-mixed.out")
profile_mixed_status=${PIPESTATUS[0]}
if [ "$profile_mixed_status" -ne 0 ] || [ "$(cat "$work/profile-mixed-status.count")" -ne 3 ] || \
  [ "$(sed -n '2p' "$work/profile-mixed-retries")" != 2 ] || \
  [ "$(sed -n '3p' "$work/profile-mixed-retries")" != 3 ] || \
  ! grep -qF recovered <<<"$profile_mixed_out"; then
  echo "FAIL compileTimeProfileFreshHomeAfterTransientFailure: exit $profile_mixed_status, attempts $(cat "$work/profile-mixed-status.count"), retry properties $(cat "$work/profile-mixed-retries"), output: $profile_mixed_out"
  failures=$((failures + 1))
else
  echo "ok   compileTimeProfileFreshHomeAfterTransientFailure"
fi
stub compileTimeProfile "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':resolveDependency' (registered in build file 'build.gradle').
Caused by: org.gradle.api.internal.artifacts.ivyservice.TypedResolveException: Could not resolve all files for configuration ':probe'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
Caused by: org.gradle.internal.resource.HttpErrorStatusCodeException: Received status code 429 from server: Too Many Requests
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfile 0 2 recovered
stub compileTimeProfileResourceWrapper "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':resolveDependency' (registered in build file 'build.gradle').
Caused by: org.gradle.api.resources.ResourceException: Could not get resource 'https://repo.maven.apache.org/x'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
Caused by: org.gradle.internal.resource.HttpErrorStatusCodeException: Received status code 503 from server: Service Unavailable
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileResourceWrapper 0 2 recovered
stub compileTimeProfileMixed "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/2)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':resolveDependency' (registered in build file 'build.gradle').
Caused by: org.gradle.api.internal.artifacts.ivyservice.TypedResolveException: Could not resolve all files for configuration ':probe'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
Caused by: org.gradle.internal.resource.HttpErrorStatusCodeException: Received status code 429 from server: Too Many Requests
* Running scenario java-gradle-clean-off using Gradle 9.9.2 (scenario 2/2)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':compileJava' (registered in build file 'build.gradle').
Caused by: org.gradle.api.internal.tasks.compile.CompilationFailedException: Compilation failed; see the compiler output below.
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileMixed 1 1 "Compilation failed"
stub compileTimeProfileUnmarkedMixed "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/2)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':resolveDependency' (registered in build file 'build.gradle').
Caused by: org.gradle.api.internal.artifacts.ivyservice.TypedResolveException: Could not resolve all files for configuration ':probe'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
Caused by: org.gradle.internal.resource.HttpErrorStatusCodeException: Received status code 429 from server: Too Many Requests
* Running scenario java-gradle-clean-off using Gradle 9.9.2 (scenario 2/2)
java.lang.RuntimeException: Multiple Gradle daemons were used.
        at org.gradle.profiler.gradle.GradleScenarioInvoker.checkPid(GradleScenarioInvoker.java:218)
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileUnmarkedMixed 1 1 "Multiple Gradle daemons"
stub compileTimeProfileConflict "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':resolveDependency' (registered in build file 'build.gradle').
Caused by: org.gradle.api.internal.artifacts.ivyservice.TypedResolveException: Could not resolve all files for configuration ':probe'.
Caused by: org.gradle.internal.resolve.ModuleVersionResolveException: Cannot find a version of 'org.example:dependency' that satisfies the version constraints.
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileConflict 1 1 "Cannot find a version"
stub compileTimeProfileReportFailure "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':resolveDependency' (registered in build file 'build.gradle').
Caused by: org.gradle.api.internal.artifacts.ivyservice.TypedResolveException: Could not resolve all files for configuration ':probe'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
Caused by: org.gradle.internal.resource.HttpErrorStatusCodeException: Received status code 429 from server: Too Many Requests
java.nio.file.FileSystemException: /tmp/profiler-output/benchmark.csv: No space left on device
        at org.gradle.profiler.report.AbstractGenerator.write(AbstractGenerator.java:23)
$profiler_footer" 1
expect compileTimeProfileReportFailure 1 1 "No space left on device"
stub compileTimeProfileSetup "> Task :test-suite-build:compileTimeProfile FAILED
* Writing results to /tmp/profiler-output
* Inspecting the build using Gradle version 9.9.2
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle distribution 'https://services.gradle.org/distributions/gradle-9.9.2-bin.zip'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':help'.
Caused by: org.gradle.api.ProjectConfigurationException: A problem occurred configuring root project 'example'.
Caused by: org.gradle.api.internal.artifacts.ivyservice.TypedResolveException: Could not resolve all artifacts for configuration ':classpath'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/plugin-marker.jar'.
Caused by: org.gradle.internal.resource.HttpErrorStatusCodeException: Received status code 503 from server: Service Unavailable
FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-build:compileTimeProfile'.
> Process 'command '/tmp/workspace/test-suite-build/profiler/run.sh'' finished with non-zero exit value 1

* Try:" 1
expect compileTimeProfileSetup 0 2 recovered
stub compileTimeProfileSetupUninspected "> Task :test-suite-build:compileTimeProfile FAILED
* Writing results to /tmp/profiler-output
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle distribution 'https://services.gradle.org/distributions/gradle-9.9.2-bin.zip'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/plugin-marker.jar'.
FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-build:compileTimeProfile'.
> Process 'command '/tmp/workspace/test-suite-build/profiler/run.sh'' finished with non-zero exit value 1

* Try:" 1
expect compileTimeProfileSetupUninspected 1 1 "Writing results to"
stub compileTimeProfileMultiScenario "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/2)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':resolveDependency' (registered in build file 'build.gradle').
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
* Running scenario java-gradle-clean-off using Gradle 9.9.2 (scenario 2/2)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':resolveDependency' (registered in build file 'build.gradle').
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/y'.
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileMultiScenario 0 2 recovered
stub compileTimeProfileMultiInvocation "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
* Results written to /tmp/profiler-output/first/results
* Writing results to /tmp/profiler-output/second
* Inspecting the build using Gradle version 9.9.2
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
* Results written to /tmp/profiler-output/second/results
$profiler_footer" 1
expect compileTimeProfileMultiInvocation 0 2 recovered
stub compileTimeProfileWrappedTransport "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.resolve.ModuleVersionResolveException: Could not resolve org.example:dependency:1.
Required by:
    project :probe
Caused by: org.gradle.internal.resolve.ArtifactResolveException: Could not download org.example:dependency:1.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
Caused by: java.net.SocketException: Connection reset
        at org.gradle.internal.resource.transport.http.HttpClientHelper.performRequest(HttpClientHelper.java:100)
        ... 42 more
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileWrappedTransport 0 2 recovered
stub compileTimeProfileWrongException "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: java.lang.IllegalStateException: Could not GET 'https://repo.maven.apache.org/x'.
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileWrongException 1 1 "IllegalStateException"
stub compileTimeProfileUnauthorized "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'. Received status code 401 from server: upstream reported Received status code 429.
Caused by: org.gradle.internal.resource.HttpErrorStatusCodeException: Received status code 401 from server: Unauthorized
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileUnauthorized 1 1 "status code 401"
stub compileTimeProfileWrongPath "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
* Results written to /tmp/profiler-output/results
FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':example:compileTimeProfile'.
> Process 'command '/tmp/workspace/test-suite-build/profiler/run.sh'' finished with non-zero exit value 1

* Try:" 1
expect compileTimeProfileWrongPath 1 1 "Execution failed"
stub compileTimeProfileExtraCause "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
* Results written to /tmp/profiler-output/results
FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-build:compileTimeProfile'.
> Process 'command '/tmp/workspace/test-suite-build/profiler/run.sh'' finished with non-zero exit value 1
> Could not resolve all files for configuration ':profile'.
> No matching variant of org.example:artifact:1 was found.

* Try:" 1
expect compileTimeProfileExtraCause 1 1 "No matching variant"
stub compileTimeProfileKilled "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
* Results written to /tmp/profiler-output/results
FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-build:compileTimeProfile'.
> Process 'command '/tmp/workspace/test-suite-build/profiler/run.sh'' finished with non-zero exit value 137

* Try:" 1
expect compileTimeProfileKilled 1 1 "exit value 137"
stub compileTimeProfileIncomplete "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/2)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileIncomplete 1 1 "scenario 1/2"
stub compileTimeProfilePostResultError "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
* Results written to /tmp/profiler-output/results
Exception in thread \\\"main\\\" java.lang.InternalError
$profiler_footer" 1
expect compileTimeProfilePostResultError 1 1 "InternalError"
stub compileTimeProfileNestedOnly "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
* Results written to /tmp/profiler-output/results" 1
expect compileTimeProfileNestedOnly 1 1 "Could not GET"
stub compileTimeProfileExtraOuterHeader "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
* Results written to /tmp/profiler-output/results
FAILURE: Build failed with an exception.

* What went wrong:
A deterministic build error also happened.
Execution failed for task ':test-suite-build:compileTimeProfile'.
> Process 'command '/tmp/workspace/test-suite-build/profiler/run.sh'' finished with non-zero exit value 1

* Try:" 1
expect compileTimeProfileExtraOuterHeader 1 1 "deterministic build error"
stub compileTimeProfileMultiCause "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.exceptions.DefaultMultiCauseException: Could not resolve several dependencies.
    Cause 1: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
    Cause 2: org.gradle.internal.resolve.ModuleVersionResolveException: Could not resolve org.example:missing:1.
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileMultiCause 1 1 "missing:1"
stub compileTimeProfileMultiCauseSuppressed "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.internal.exceptions.DefaultMultiCauseException: Could not resolve several dependencies.
    Suppressed: java.nio.file.FileSystemException: Cannot close instrumentation
    Cause 1: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
    Cause 2: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/y'.
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileMultiCauseSuppressed 1 1 "Cannot close instrumentation"
stub compileTimeProfileRootlessCauses "> Task :test-suite-build:compileTimeProfile FAILED
$profiler_header
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
    Cause 1: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
* Results written to /tmp/profiler-output/results
$profiler_footer" 1
expect compileTimeProfileRootlessCauses 1 1 "Cause 1"
stub compileTimeProfileOtherPath "* What went wrong:
Execution failed for task ':example:compileTimeProfile'.
> Could not resolve all files for configuration ':example:profileClasspath'.
   > Could not GET 'https://repo.maven.apache.org/x'. Received status code 429

* Try:" 1
expect compileTimeProfileOtherPath 0 2 recovered
resolution_failure="1: Task failed with an exception.
-----------
* What went wrong:
Execution failed for task ':test-suite-example:compileJava' (registered by plugin class 'org.gradle.api.plugins.JavaBasePlugin').
> Could not resolve all files for configuration ':test-suite-example:compileClasspath'.
   > Could not GET 'https://repo.maven.apache.org/x'. Received status code 429

* Try:
> Run with --stacktrace option to get the stack trace.
=============================================================================="
stub resolutiontasks "> Task :test-suite-example:compileJava FAILED
> Task :test-suite-example:inspectRuntimeClasspath FAILED

FAILURE: Build completed with 2 failures.

$resolution_failure

2: Task failed with an exception.
-----------
* What went wrong:
Execution failed for task ':test-suite-example:inspectRuntimeClasspath'.
> Could not resolve all files for configuration ':test-suite-example:runtimeClasspath'.

* Try:
> Run with --stacktrace option to get the stack trace." 6
expect resolutiontasks 0 2 recovered
stub resolutionandcompile "> Task :test-suite-example:compileJava FAILED
> Task :test-suite-other:compileJava FAILED

FAILURE: Build completed with 2 failures.

$resolution_failure

2: Task failed with an exception.
-----------
* What went wrong:
Execution failed for task ':test-suite-other:compileJava'.
> Compilation failed; see the compiler output below.
  Example.java:5: error: cannot find symbol
    missing(\"Could not resolve operation\");

* Try:
> Run with --info option to get more log output." 7
expect resolutionandcompile 7 1 "Compilation failed"
stub resolutionandcheck "FAILURE: Build completed with 2 failures.

$resolution_failure

2: Task failed with an exception.
-----------
* What went wrong:
Execution failed for task ':example:checkRuntimeClasspath'.
> Dependency constraints were violated.

* Try:
> Run with --stacktrace option to get the stack trace." 8
expect resolutionandcheck 8 1 "Dependency constraints were violated"
stub resolutionandpomcheck "> Task :example:checkPom FAILED
POM example:x:1 declares a non-resolvable dependency: com.example:y:1
POM example:x:1 declares a SNAPSHOT dependency on com.example:z:1-SNAPSHOT

FAILURE: Build completed with 2 failures.

$resolution_failure

2: Task failed with an exception.
-----------
* What went wrong:
Execution failed for task ':example:checkPom'.
> POM verification failed. See report in report-checkPom.txt

* Try:
> Run with --stacktrace option to get the stack trace." 9
expect resolutionandpomcheck 9 1 "declares a SNAPSHOT dependency"
stub japicmp "Could not determine the dependencies of task ':micronaut-graphql-tools:japiCmp'.
> Could not resolve all dependencies for configuration ':micronaut-graphql-tools:runtimeClasspath'.
   > Could not find any matches for com.graphql-java:graphql-java:[1.0,1000) as no versions of com.graphql-java:graphql-java are available." 1
expect japicmp 0 2 recovered
mkdir "$work/bin"
cat > "$work/bin/gradlew" <<STUB
#!/usr/bin/env bash
echo \$(( \$(cat "$work/gradlew.count" 2>/dev/null || echo 0) + 1 )) > "$work/gradlew.count"
if [ "\$(cat "$work/gradlew.count")" -eq 1 ]; then
  echo "Could not resolve all artifacts for configuration 'x'."
  echo "> Could not find micronaut-security-bom-4.18.2.toml (io.micronaut.security:micronaut-security-bom:4.18.2)."
  exit 1
fi
echo "retried with: \$*"
STUB
chmod +x "$work/bin/gradlew"
out=$("$script" "$work/bin/gradlew" build 2>&1)
if [ "$(cat "$work/gradlew.count")" -ne 2 ] || ! grep -qF "retried with: build --refresh-dependencies" <<<"$out"; then
  echo "FAIL missing: $out"
  failures=$((failures + 1))
else
  echo "ok   missing"
fi
cat > "$work/bin/gradlew" <<STUB
#!/usr/bin/env bash
echo \$(( \$(cat "$work/checkpom.count" 2>/dev/null || echo 0) + 1 )) > "$work/checkpom.count"
if [ "\$(cat "$work/checkpom.count")" -eq 1 ]; then
  echo "> Task :example:checkPom FAILED"
  echo "POM example:x:1 declares a non-resolvable dependency: com.example:y:1"
  echo "FAILURE: Build failed with an exception."
  echo "* What went wrong:"
  echo "Execution failed for task ':example:checkPom'."
  echo "> POM verification failed. See report in report-checkPom.txt"
  echo "* Try:"
  exit 1
fi
echo "retried with: \$*"
STUB
out=$("$script" "$work/bin/gradlew" build 2>&1)
if [ "$(cat "$work/checkpom.count")" -ne 2 ] || ! grep -qF "retried with: build --refresh-dependencies" <<<"$out"; then
  echo "FAIL checkpom: $out"
  failures=$((failures + 1))
else
  echo "ok   checkpom"
fi
stub checkpomtest "Execution failed for task ':x:test'.
> POM x.pom declares a non-resolvable dependency a:b:1" 1
expect checkpomtest 1 1 "Execution failed"
cat > "$work/always" <<STUB
#!/usr/bin/env bash
echo \$(( \$(cat "$work/always.count" 2>/dev/null || echo 0) + 1 )) > "$work/always.count"
echo "Could not resolve x"; exit 9
STUB
chmod +x "$work/always"
expect always 9 4 "Could not resolve"

# A nested 404 must give each accepted profiler retry a fresh home. The home is
# isolated from the outer Gradle cache so it also covers Profiler's initial :help probe.
project_root="$(cd "$(dirname "$script")/../.." && pwd)"
profiler_run="$project_root/test-suite-build/profiler/run.sh"
profile_task_config="$project_root/test-suite-build/build.gradle.kts"
if ! grep -qF 'providers.gradleProperty("compileTimeProfileRetryAttempt")' "$profile_task_config" || \
  ! grep -qF 'environment("COMPILE_TIME_PROFILE_RETRY_ATTEMPT",' "$profile_task_config"; then
  echo "FAIL compileTimeProfileFreshHome: retry property is not relayed by the Exec task"
  failures=$((failures + 1))
fi
mkdir -p "$work/profiler/projects/java-gradle" "$work/bin"
cat > "$work/mock-profiler" <<MOCK
#!/usr/bin/env bash
set -uo pipefail
count=\$(cat "$work/mock-profiler.count" 2>/dev/null || echo 0)
echo \$((count + 1)) > "$work/mock-profiler.count"
status_code=\$(cat "$work/mock-profiler.status")
profiler_home=
while [ "\$#" -gt 0 ]; do
  if [ "\$1" = --gradle-user-home ]; then
    profiler_home="\$2"
    shift 2
  else
    shift
  fi
done
echo "\$profiler_home" >> "$work/profiler-homes"
if [ "\$((count % 2))" -eq 0 ]; then
  sed "s/STATUS_CODE/\$status_code/" <<'PROFILE_OUTPUT'
* Writing results to /tmp/profiler-output
* Inspecting the build using Gradle version 9.9.2
* Running scenario java-gradle-clean-on using Gradle 9.9.2 (scenario 1/1)
ERROR: failed to run build. See log file for details.
org.gradle.tooling.BuildException: Could not execute build using connection to Gradle installation '/tmp/gradle-9.9.2'.
Caused by: org.gradle.api.tasks.TaskExecutionException: Execution failed for task ':resolveDependency' (registered in build file 'build.gradle').
Caused by: org.gradle.api.internal.artifacts.ivyservice.TypedResolveException: Could not resolve all files for configuration ':probe'.
Caused by: org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'.
Caused by: org.gradle.internal.resource.HttpErrorStatusCodeException: Received status code STATUS_CODE from server: Not Found
* Results written to /tmp/profiler-output/results
PROFILE_OUTPUT
  exit 1
fi
echo "mock profiler recovered"
MOCK
chmod +x "$work/mock-profiler"
echo 404 > "$work/mock-profiler.status"
cat > "$work/bin/gradlew" <<OUTER
#!/usr/bin/env bash
set -u
count=\$(cat "$work/profile-wrapper.count" 2>/dev/null || echo 0)
echo \$((count + 1)) > "$work/profile-wrapper.count"
retry_attempt=
retry_property_count=0
status_code=\$(cat "$work/mock-profiler.status")
for arg in "\$@"; do
  case "\$arg" in
    -PcompileTimeProfileRetryAttempt=*)
      retry_attempt="\${arg#*=}"
      retry_property_count=\$((retry_property_count + 1))
      ;;
  esac
done
if [ "\$((count % 2))" -eq 0 ]; then
  if [ "\$retry_property_count" -ne 0 ]; then
    echo "unexpected retry attempt on initial run"
    exit 91
  fi
  echo "> Task :test-suite-build:compileTimeProfile FAILED"
elif [ "\$status_code" = 404 ]; then
  if [ "\$retry_property_count" -ne 1 ] || [ "\$retry_attempt" != 2 ]; then
    echo "missing profiler retry property: \$retry_attempt"
    exit 92
  fi
elif [ "\$retry_property_count" -ne 0 ]; then
  echo "unexpected profiler retry property: \$retry_attempt"
  exit 93
fi
if COMPILE_TIME_PROFILE_RETRY_ATTEMPT="\$retry_attempt" "$profiler_run" "$work/mock-profiler" "$work/profiler/projects" "$work/profiler/output" 1 1 9.9.2; then
  echo "compile-time profiler recovered"
  exit 0
else
  status=\$?
fi
if [ "\$((count % 2))" -eq 0 ]; then
  cat <<'OUTER_FAILURE'
FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-build:compileTimeProfile'.
OUTER_FAILURE
  printf "> Process 'command '%s'' finished with non-zero exit value 1\n" "$profiler_run"
  echo
  echo "* Try:"
fi
exit "\$status"
OUTER
chmod +x "$work/bin/gradlew"
profile_retry_out=$("$script" "$work/bin/gradlew" 2>&1 | tee "$work/profile-retry.out")
profile_retry_status=${PIPESTATUS[0]}
profile_retry_second_out=$("$script" "$work/bin/gradlew" 2>&1 | tee "$work/profile-retry-second.out")
profile_retry_second_status=${PIPESTATUS[0]}
actual_profiler_homes=$(cat "$work/profiler-homes" 2>/dev/null || true)
normal_profiler_home="$work/profiler/gradle-user-home"
retry_profiler_home_one=$(sed -n '2p' "$work/profiler-homes" 2>/dev/null || true)
retry_profiler_home_two=$(sed -n '4p' "$work/profiler-homes" 2>/dev/null || true)
case "$retry_profiler_home_one" in "$work/profiler/gradle-user-home-retry-2."??????) ;; *) retry_profiler_home_one=invalid ;; esac
case "$retry_profiler_home_two" in "$work/profiler/gradle-user-home-retry-2."??????) ;; *) retry_profiler_home_two=invalid ;; esac
if [ "$profile_retry_status" -ne 0 ] || [ "$profile_retry_second_status" -ne 0 ] || \
  [ "$(cat "$work/profile-wrapper.count" 2>/dev/null || echo 0)" -ne 4 ] || \
  [ "$(wc -l < "$work/profiler-homes" 2>/dev/null || echo 0)" -ne 4 ] || \
  [ "$(sed -n '1p' "$work/profiler-homes")" != "$normal_profiler_home" ] || \
  [ "$(sed -n '3p' "$work/profiler-homes")" != "$normal_profiler_home" ] || \
  [ -z "$retry_profiler_home_one" ] || [ -z "$retry_profiler_home_two" ] || \
  [ "$retry_profiler_home_one" = "$retry_profiler_home_two" ] || \
  [ ! -d "$retry_profiler_home_one" ] || [ ! -d "$retry_profiler_home_two" ] || \
  ! grep -qF "compile-time profiler recovered" <<<"$profile_retry_out" || \
  ! grep -qF "compile-time profiler recovered" <<<"$profile_retry_second_out"; then
  echo "FAIL compileTimeProfileFreshHome: exits $profile_retry_status/$profile_retry_second_status, profiler homes: $actual_profiler_homes, output: $profile_retry_out $profile_retry_second_out"
  failures=$((failures + 1))
else
  echo "ok   compileTimeProfileFreshHome"
fi
echo 429 > "$work/mock-profiler.status"
rm -f "$work/mock-profiler.count" "$work/profile-wrapper.count" "$work/profiler-homes"
profile_retry_429_out=$("$script" "$work/bin/gradlew" 2>&1 | tee "$work/profile-retry-429.out")
profile_retry_429_status=${PIPESTATUS[0]}
if [ "$profile_retry_429_status" -ne 0 ] || \
  [ "$(cat "$work/profile-wrapper.count" 2>/dev/null || echo 0)" -ne 2 ] || \
  [ "$(wc -l < "$work/profiler-homes" 2>/dev/null || echo 0)" -ne 2 ] || \
  [ "$(sed -n '1p' "$work/profiler-homes")" != "$normal_profiler_home" ] || \
  [ "$(sed -n '2p' "$work/profiler-homes")" != "$normal_profiler_home" ] || \
  ! grep -qF "compile-time profiler recovered" <<<"$profile_retry_429_out"; then
  echo "FAIL compileTimeProfileUnchangedHomeOn429: exit $profile_retry_429_status, profiler homes: $(cat "$work/profiler-homes" 2>/dev/null || true), output: $profile_retry_429_out"
  failures=$((failures + 1))
else
  echo "ok   compileTimeProfileUnchangedHomeOn429"
fi
exit "$failures"

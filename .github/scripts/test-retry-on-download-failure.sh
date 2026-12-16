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
# A failed test whose cause is a download failure is retried; a real test failure beside a 429 is not.
stub testdownload "> Task :example:test FAILED
ExampleSpec > fetches() FAILED
    org.gradle.internal.resource.transport.http.HttpRequestException: Could not GET 'https://repo.maven.apache.org/x'. Received status code 429 from server: Too Many Requests
        at org.gradle.internal.resource.transport.http.ApacheCommonsHttpClient.processResponse(ApacheCommonsHttpClient.java:298)
1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':example:test'.
> There were failing tests. See the report at: file:///example/build/reports/tests/test/index.html

* Try:
> Run with --stacktrace option to get the stack trace." 1
expect testdownload 0 2 recovered
stub testassertion "ExampleSpec > adds() FAILED
    org.opentest4j.AssertionFailedError: expected: <1> but was: <2>
ExampleSpec > fetches() FAILED
    java.lang.RuntimeException: Received status code 429 from server
2 tests completed, 2 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':example:test'.
> There were failing tests. See the report at: file:///example/build/reports/tests/test/index.html

* Try:
> Run with --stacktrace option to get the stack trace." 1
expect testassertion 1 1 "2 tests completed"
# The profiler shape from the triage log (testdata/profiler-429.txt): a 429 under a LocationAwareException chain, then the run.sh exit.
mkdir -p "$work/profiler"
fixture="$(cd "$(dirname "$0")" && pwd)/testdata/profiler-429.txt"
cat > "$work/profiler/gradlew" <<STUB
#!/usr/bin/env bash
count=\$(cat "$work/profiler/gradlew.count" 2>/dev/null || echo 0)
echo \$((count + 1)) > "$work/profiler/gradlew.count"
if [ "\$count" -eq 0 ]; then cat "$fixture"; exit 1; fi
echo recovered
STUB
chmod +x "$work/profiler/gradlew"
expect profiler/gradlew 0 2 recovered
# A settings plugin missing from the Plugin Portal: its marker line is a transient download failure, so the retry adds --refresh-dependencies.
mkdir "$work/settings-bin"
cat > "$work/settings-plugin.log" <<'LOG'
FAILURE: Build failed with an exception.

* Where:
Settings file '/home/runner/work/x/x/settings.gradle.kts' line: 8

* What went wrong:
Plugin [id: 'io.micronaut.build.shared.settings', version: '8.2.9'] was not found in any of the following sources:

- Gradle Core Plugins (plugin is not in 'org.gradle' namespace)
- Included Builds (No included builds contain this plugin)
- Plugin Repositories (could not resolve plugin artifact 'io.micronaut.build.shared.settings:io.micronaut.build.shared.settings.gradle.plugin:8.2.9')
  Searched in the following repositories:
    Gradle Central Plugin Repository
    MavenRepo
LOG
cat > "$work/settings-bin/gradlew" <<STUB
#!/usr/bin/env bash
echo \$(( \$(cat "$work/settings.count" 2>/dev/null || echo 0) + 1 )) > "$work/settings.count"
if [ "\$(cat "$work/settings.count")" -eq 1 ]; then
  cat "$work/settings-plugin.log"
  exit 1
fi
echo "retried with: \$*"
STUB
chmod +x "$work/settings-bin/gradlew"
out=$("$script" "$work/settings-bin/gradlew" build 2>&1)
if [ "$(cat "$work/settings.count")" -ne 2 ] || ! grep -qF "retried with: build --refresh-dependencies" <<<"$out"; then
  echo "FAIL settings-plugin: $out"
  failures=$((failures + 1))
else
  echo "ok   settings-plugin"
fi
stub settings-plugin-compile "$(cat "$work/settings-plugin.log")
> Compilation failed; see the compiler output for details." 1
expect settings-plugin-compile 1 1 "Compilation failed"
# A failed Spock test starts with "Condition failed with Exception:" or "Condition not satisfied:", so it is classified by the
# exception text further down its block (#1655). The log below is the real Kotlin corpus log of that run, trimmed: expected failures
# of nested corpus builds print "> Task :<case>:kspKotlin FAILED" and "e:" lines, indented, inside the test output, and the one
# failed test of the outer build is a Maven Central 429 whose summary was lost with the daemon.
esc=$(printf '\033[0K')
nested_cases="  > Task :document-validation-error-inline:kspKotlin FAILED
  w: [ksp] File dummy is generated from a non-aggregating visitor and without any originating elements
  e: [ksp] /home/runner/work/x/build/corpus-kotlin-client/document-validation-error-inline/src/main/kotlin/example/BookClient.kt:1: [client-document-invalid] bad
    document inline:3:5
    fix: correct the document at the position that the message gives

  > Task :inline-query-with-variables:kspKotlin
  > Task :kotlin-suspend-member:kspKotlin FAILED
  e: [ksp] /home/runner/work/x/build/corpus-kotlin-client/kotlin-suspend-member/src/main/kotlin/example/BookClient.kt:10: [client-document-invalid] bad
    fix: correct the document at the position that the message gives

  > Task :result-abstract-no-default:kspKotlin FAILED
  e: [ksp] /home/runner/work/x/build/corpus-kotlin-client/result-abstract-no-default/src/main/kotlin/example/BookClient.kt:7: [client-result-abstract] bad
${esc}io.micronaut.graphql.tools.corpus.KotlinClientCorpusSpec > #corpusCase.name [kotlin] result/types-fit [kotlin] PASSED
${esc}io.micronaut.graphql.tools.corpus.KotlinClientCorpusSpec the batch ran and stays within the budget PASSED"
spock_429="${esc}io.micronaut.graphql.tools.corpus.KotlinCorpusSpec > #corpusCase.name [kotlin] abstract/ambiguous-interface-members [kotlin] FAILED

  Condition failed with Exception:

  runner.run(corpusCase, Language.KOTLIN)
  |      |   |           |
  |      |   |           class io.micronaut.graphql.tools.corpus.Language
  |      |   abstract/ambiguous-interface-members
  |      java.lang.AssertionError: abstract/ambiguous-interface-members [kotlin]: the sources do not compile with the checks off (checks=false):
  |        Execution failed for task ':abstract-ambiguous-interface-members:kspKotlin' (registered by plugin 'org.jetbrains.kotlin.jvm').
  |      > Could not resolve all files for configuration ':abstract-ambiguous-interface-members:compileClasspath'.
  |         > Could not download kotlinx-coroutines-core-jvm-1.8.1.jar (org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.8.1)
  |            > Could not get resource 'https://repo.maven.apache.org/maven2/kotlinx-coroutines-core-jvm-1.8.1.jar'.
  |               > Could not HEAD 'https://repo.maven.apache.org/maven2/kotlinx-coroutines-core-jvm-1.8.1.jar'.
  |                  > Received status code 429 from server: Too Many Requests
  |      	at io.micronaut.graphql.tools.corpus.CorpusRunner.run(CorpusRunner.groovy:145)
  <io.micronaut.graphql.tools.corpus.CorpusRunner@754d3742 corpus=inaccessible runtimeBinder=inaccessible>
      at io.micronaut.graphql.tools.corpus.KotlinCorpusSpec.#corpusCase.name [kotlin](KotlinCorpusSpec.groovy:73)
  Caused by: java.lang.AssertionError: abstract/ambiguous-interface-members [kotlin]: the sources do not compile with the checks off
    Execution failed for task ':abstract-ambiguous-interface-members:kspKotlin' (registered by plugin 'org.jetbrains.kotlin.jvm').
  > Could not resolve all files for configuration ':abstract-ambiguous-interface-members:compileClasspath'.
              > Received status code 429 from server: Too Many Requests
      at io.micronaut.graphql.tools.corpus.CorpusRunner.run(CorpusRunner.groovy:145)
      ... 1 more
"
# A lost Gradle daemon (#1655) leaves no failure summary: it is retried only after a download failure line, in that order.
daemon_lost="FAILURE: Build failed with an exception.

* What went wrong:
Could not receive a message from the daemon.

* Try:
> Run with --stacktrace option to get the stack trace."
stub daemonlost "$nested_cases
$spock_429

$daemon_lost" 1
expect daemonlost 0 2 recovered
stub daemonlost5xx "FooTest > bar() FAILED
    java.lang.RuntimeException: Could not GET 'https://repo.maven.apache.org/x'. Received status code 503 from server: Service Unavailable

$daemon_lost" 1
expect daemonlost5xx 0 2 recovered
stub daemonlostalone "$daemon_lost" 1
expect daemonlostalone 1 1 "Could not receive a message"
stub daemonlostbefore "$daemon_lost
Could not GET 'https://repo.maven.apache.org/x'. Received status code 429" 1
expect daemonlostbefore 1 1 "Could not receive a message"
stub corpus429daemon "$nested_cases
$spock_429

$daemon_lost" 1
expect corpus429daemon 0 2 recovered
# The same failure with its summary intact (no lost daemon) is retried through the test summary.
stub corpus429summary "$nested_cases
$spock_429
> Task :micronaut-graphql-tools-processor:corpusKotlin FAILED

1 tests completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':micronaut-graphql-tools-processor:corpusKotlin'.
> There were failing tests. See the report at: file:///x/index.html

* Try:" 1
expect corpus429summary 0 2 recovered
# Nested expected failures alone are not failures of the outer build.
stub nestedtaskonly "$nested_cases
FAILURE: Build failed with an exception.

* What went wrong:
Could not GET 'https://repo.maven.apache.org/x'. Received status code 429

* Try:" 1
expect nestedtaskonly 0 2 recovered
stub spockassertion "$nested_cases
${esc}io.micronaut.KotlinCorpusSpec > #corpusCase.name [kotlin] a/b [kotlin] FAILED

  Condition not satisfied:

  result.diagnostics == expected
  |      |           |  |
  |      |           |  [client-result-abstract]
  |      |           false
  |      [client-document-invalid]
  Caused by: java.lang.AssertionError: a/b [kotlin]: the diagnostics differ
      at io.micronaut.graphql.tools.corpus.CorpusRunner.run(CorpusRunner.groovy:145)
${esc}io.micronaut.KotlinCorpusSpec > #corpusCase.name [kotlin] c/d [kotlin] PASSED

$daemon_lost" 1
expect spockassertion 1 1 "the diagnostics differ"
stub spockassertionsummary "${esc}io.micronaut.KotlinCorpusSpec > #corpusCase.name [kotlin] a/b [kotlin] FAILED

  Condition not satisfied:

  result.diagnostics == expected

1 tests completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':example:test'.
> There were failing tests. See the report at: file:///x/index.html

* Try:" 1
expect spockassertionsummary 1 1 "diagnostics == expected"
stub spock429andcompile "$nested_cases
${esc}io.micronaut.KotlinCorpusSpec > #corpusCase.name [kotlin] a/b [kotlin] FAILED

  Condition failed with Exception:

  runner.run(corpusCase, Language.KOTLIN)
  |      java.lang.AssertionError: a/b [kotlin]: the sources do not compile with the checks off (checks=false):
  |        e: [ksp] /home/runner/work/x/build/corpus-kotlin-client/a-b/src/main/kotlin/example/BookClient.kt:3: [client-document-invalid] bad
  |      > Could not HEAD 'https://repo.maven.apache.org/maven2/other.jar'.
  |         > Received status code 429 from server: Too Many Requests
${esc}io.micronaut.KotlinCorpusSpec > #corpusCase.name [kotlin] c/d [kotlin] PASSED

$daemon_lost" 1
expect spock429andcompile 1 1 "the sources do not compile"
stub spock429andcompilesummary "${esc}io.micronaut.KotlinCorpusSpec > #corpusCase.name [kotlin] a/b [kotlin] FAILED

  Condition failed with Exception:
  |        e: [ksp] /x/BookClient.kt:3: [client-document-invalid] bad
  |         > Received status code 429 from server: Too Many Requests

1 tests completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':example:test'.
> There were failing tests. See the report at: file:///x/index.html

* Try:" 1
expect spock429andcompilesummary 1 1 "e: [ksp]"
# One download failure among the failed tests does not excuse another one with a deterministic cause.
stub spockmixed "${esc}io.micronaut.KotlinCorpusSpec > #corpusCase.name [kotlin] a/b [kotlin] FAILED

  Condition failed with Exception:
  |      > Received status code 429 from server: Too Many Requests
${esc}io.micronaut.KotlinCorpusSpec > #corpusCase.name [kotlin] c/d [kotlin] FAILED

  Condition not satisfied:
  result == expected

$daemon_lost" 1
expect spockmixed 1 1 "Condition not satisfied"
# Review of #1655: a download failure line inside a failed test's block, or earlier in the run, is not a cause unless the test or task
# failed because of it. Each fixture below is the log of a first attempt that must end the run (expect ... 1 1) or be retried.
# a1: an assertion dump of a TestKit build output that shows a 429.
rv_a1=$(cat <<'EOF_FIXTURE'
> Task :graphql-tools-gradle-plugin:functionalTest

PluginFunctionalSpec > the processor reports the schema error FAILED
    Condition not satisfied:

    result.output.contains('[processor-schema-not-configured]')
    |      |      |
    |      false  Could not GET 'https://repo.maven.apache.org/x'. Received status code 429 from server
    |             BUILD FAILED: the schema option is missing
    org.gradle.testkit.runner.internal.DefaultBuildResult@1a2b
        at PluginFunctionalSpec.the processor reports(PluginFunctionalSpec.groovy:50)

1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':graphql-tools-gradle-plugin:functionalTest'.
> There were failing tests. See the report at: file:///x/index.html

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-a1 "$rv_a1" 1
expect rv-a1 1 1 "processor-schema-not-configured"
# b1: a false assertion with a 503 line below its dump.
rv_b1=$(cat <<'EOF_FIXTURE'
FooSpec > bar FAILED
    Condition not satisfied:

    body == 'x'
    |    |
    |    false
    Received status code 503 in log
    expected x actual y

1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':graphql-tools-gradle-plugin:functionalTest'.
> There were failing tests. See the report at: file:///x/index.html

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-b1 "$rv_b1" 1
expect rv-b1 1 1 "expected x actual y"
# b2: an NPE next to a 429 line.
rv_b2=$(cat <<'EOF_FIXTURE'
FooSpec > bar FAILED
    Condition failed with Exception:

    a.b()
     |
     java.lang.NullPointerException: Cannot invoke "x" because "y" is null
        at Foo.bar(Foo.groovy:3)
    Caused by: Could not GET 'https://x'. Received status code 429

1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':graphql-tools-gradle-plugin:functionalTest'.
> There were failing tests. See the report at: file:///x/index.html

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-b2 "$rv_b2" 1
expect rv-b2 1 1 "NullPointerException"
# b3: a test timeout next to a 429 line.
rv_b3=$(cat <<'EOF_FIXTURE'
FooSpec > bar FAILED
    Condition not satisfied:

    x
    TEST TIMEOUT after 60s
    Could not GET 'https://x'. Received status code 429

1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':graphql-tools-gradle-plugin:functionalTest'.
> There were failing tests. See the report at: file:///x/index.html

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-b3 "$rv_b3" 1
expect rv-b3 1 1 "TEST TIMEOUT"
# b4: a MultipleFailureException that lists a 429.
rv_b4=$(cat <<'EOF_FIXTURE'
FooSpec > bar FAILED
    Condition not satisfied:

    org.junit.runners.model.MultipleFailureException: There were 2 errors:
       java.lang.AssertionError(boom)
       Could not GET 'https://x'. Received status code 429

1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':graphql-tools-gradle-plugin:functionalTest'.
> There were failing tests. See the report at: file:///x/index.html

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-b4 "$rv_b4" 1
expect rv-b4 1 1 "MultipleFailureException"
# c1: a download failed test next to a failed task with another cause.
rv_c1=$(cat <<'EOF_FIXTURE'
FooTest > bar() FAILED
    java.lang.RuntimeException: Could not GET 'https://x'. Received status code 429
1 test completed, 1 failed

FAILURE: Build completed with 2 failures.

* What went wrong:
Execution failed for task ':a:test'.
> There were failing tests. See the report at: file:///x

* What went wrong:
Execution failed for task ':b:verifySomething'.
> Golden file mismatch in foo.txt

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-c1 "$rv_c1" 1
expect rv-c1 1 1 "Golden file mismatch"
# c2: a Spock block with a nested failed task and a 429 line.
rv_c2=$(cat <<'EOF_FIXTURE'
PluginFunctionalSpec > kotlin sample FAILED
    Condition not satisfied:

    result.task(':compileKotlin').outcome == SUCCESS
    > Task :compileKotlin FAILED
    Could not GET 'https://x'. Received status code 429
1 test completed, 1 failed
EOF_FIXTURE
)
stub rv-c2 "$rv_c2" 1
expect rv-c2 1 1 "Task :compileKotlin FAILED"
# d1: a failed test with an assertion cause and a later 429 line.
rv_d1=$(cat <<'EOF_FIXTURE'
FooTest > bar() FAILED
    org.opentest4j.AssertionFailedError: expected: <1> but was: <2>
        at X
    Received status code 429 later
Could not GET 'https://y'
1 test completed, 1 failed
FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':x:test'.
> There were failing tests. See the report at: file:///x
EOF_FIXTURE
)
stub rv-d1 "$rv_d1" 1
expect rv-d1 1 1 "expected: <1> but was: <2>"
# e1: a lost daemon after a 429 in the output of a passed test.
rv_e1=$(cat <<'EOF_FIXTURE'
> Task :graphql-tools-gradle-plugin:functionalTest

PluginFunctionalSpec > scenario one PASSED
    Standard output
    > Task :compileJava
    Could not GET 'https://repo.maven.apache.org/x'. Received status code 429 (retried, then OK)

PluginFunctionalSpec > scenario two STARTED

FAILURE: Build failed with an exception.

* What went wrong:
Could not receive a message from the daemon.

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-e1 "$rv_e1" 1
expect rv-e1 1 1 "Could not receive a message"
# e2: a lost daemon with no download failure at all.
rv_e2=$(cat <<'EOF_FIXTURE'
> Task :x:test

FAILURE: Build failed with an exception.

* What went wrong:
Could not receive a message from the daemon.

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-e2 "$rv_e2" 1
expect rv-e2 1 1 "Could not receive a message"
# e3: a lost daemon after a 429 line and a test failing on an assertion.
rv_e3=$(cat <<'EOF_FIXTURE'
Received status code 429 from retried earlier
FooTest > bar() FAILED
    org.opentest4j.AssertionFailedError: expected: <1> but was: <2>

FAILURE: Build failed with an exception.

* What went wrong:
Could not receive a message from the daemon.

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-e3 "$rv_e3" 1
expect rv-e3 1 1 "Could not receive a message"
# e4: a lost daemon after a 429 line and a false Spock condition.
rv_e4=$(cat <<'EOF_FIXTURE'
Received status code 429 from retried earlier
FooSpec > bar FAILED
    Condition not satisfied:

    a == b

FAILURE: Build failed with an exception.

* What went wrong:
Could not receive a message from the daemon.

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-e4 "$rv_e4" 1
expect rv-e4 1 1 "Could not receive a message"
# e5: a lost daemon after a 429 line and a compile failure.
rv_e5=$(cat <<'EOF_FIXTURE'
Could not GET 'https://x'. Received status code 429
> Task :x:compileJava FAILED

FAILURE: Build completed with 2 failures.

* What went wrong:
Execution failed for task ':x:compileJava'.
> Compilation failed; see the compiler output below.

* What went wrong:
Could not receive a message from the daemon.

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-e5 "$rv_e5" 1
expect rv-e5 1 1 "Compilation failed"
# t1: a test timeout summary after a Spock block with a 429 line.
rv_t1=$(cat <<'EOF_FIXTURE'
FooSpec > bar FAILED
    Condition not satisfied:

    x
    Could not GET 'https://x'. Received status code 429
1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
TEST TIMEOUT: :x:test: 'FooSpec bar' exceeded the per-test limit of 60s.

* Try:
> Run with --stacktrace
EOF_FIXTURE
)
stub rv-t1 "$rv_t1" 1
expect rv-t1 1 1 "TEST TIMEOUT"
# u1: "There were failing tests" and a golden mismatch cause in a task not named test.
rv_u1=$(cat <<'EOF_FIXTURE'
FooSpec > bar FAILED
    Condition not satisfied:
    Could not GET 'https://x'. Received status code 429
1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':x:corpusRun'.
> There were failing tests. See the report at: file:///x
> Golden file mismatch in foo.txt
EOF_FIXTURE
)
stub rv-u1 "$rv_u1" 1
expect rv-u1 1 1 "Golden file mismatch"
# d2: a failed test whose own cause is a 503 is still retried.
rv_d2=$(cat <<'EOF_FIXTURE'
Could not GET 'https://x'. Received status code 503
FooTest > bar() FAILED
    java.net.SocketTimeoutException: Received status code 503 for https://x
1 test completed, 1 failed
FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':x:test'.
> There were failing tests. See the report at: file:///x
EOF_FIXTURE
)
stub rv-d2 "$rv_d2" 1
expect rv-d2 0 2 recovered
# A failed test whose cause is a download failure and a task that is not named test with another cause line: not retried.
stub rv-u1-download "FooSpec > bar FAILED
    java.lang.RuntimeException: Could not GET 'https://repo.maven.apache.org/x'. Received status code 429
1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':x:corpusRun'.
> There were failing tests. See the report at: file:///x/index.html
> Golden file mismatch in foo.txt

* Try:" 1
expect rv-u1-download 1 1 "Golden file mismatch"
stub rv-u1-golden-first "FooSpec > bar FAILED
    java.lang.RuntimeException: Could not GET 'https://repo.maven.apache.org/x'. Received status code 429
1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':x:corpusRun'.
> Golden file mismatch in foo.txt
> There were failing tests. See the report at: file:///x/index.html

* Try:" 1
expect rv-u1-golden-first 1 1 "Golden file mismatch"
# The same task with only the failing tests, all downloads, is retried.
stub rv-corpusrun-download "FooSpec > bar FAILED
    java.lang.RuntimeException: Could not GET 'https://repo.maven.apache.org/x'. Received status code 429
1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':x:corpusRun'.
> There were failing tests. See the report at: file:///x/index.html

* Try:" 1
expect rv-corpusrun-download 0 2 recovered
# The real corpus shape plus a second exception or a timeout in the block is not retried.
stub rv-spock429npe "$nested_cases
$spock_429
  java.lang.NullPointerException: Cannot invoke \"x\" because \"y\" is null
      at Foo.bar(Foo.groovy:3)
" 1
expect rv-spock429npe 1 1 "NullPointerException"
stub rv-spock429timeout "$nested_cases
$spock_429
  TEST TIMEOUT after 60s
" 1
expect rv-spock429timeout 1 1 "TEST TIMEOUT"
# The same chain under a false assertion ("Condition not satisfied") is an assertion, not a download failure.
stub rv-spock429assertion "${spock_429/Condition failed with Exception:/Condition not satisfied:}" 1
expect rv-spock429assertion 1 1 "Condition not satisfied"
# A chain that ends in something other than a download step is not retried.
stub rv-spockchainvariant "${esc}io.micronaut.KotlinCorpusSpec > #corpusCase.name [kotlin] a/b [kotlin] FAILED

  Condition failed with Exception:

  runner.run(corpusCase, Language.KOTLIN)
  |      java.lang.AssertionError: a/b [kotlin]: the sources do not compile:
  |        Execution failed for task ':a-b:kspKotlin'.
  |      > Could not resolve all files for configuration ':a-b:compileClasspath'.
  |         > Could not download x.jar (org.example:x:1)
  |            > Could not get resource 'https://repo.maven.apache.org/x.jar'.
  |               > Could not HEAD 'https://repo.maven.apache.org/x.jar'.
  |                  > Received status code 429 from server: Too Many Requests
  |      > No matching variant of org.example:y:1 was found

$daemon_lost" 1
expect rv-spockchainvariant 1 1 "No matching variant"
# A TestKit build that failed on a download (#1658). The two logs are real, from the #1653 build-tools job: a failed test whose
# first line is "org.gradle.testkit.runner.UnexpectedBuildFailure" and whose "Output:" is the nested build's own output, with the
# resolution chain ending in a 429 from Maven Central ("Could not HEAD ... Received status code 429"). Only the stack frames are trimmed.
# The negatives are cut from the same two logs, so each differs from the retried shape by the one thing it names.
testdata="$(cd "$(dirname "$0")" && pwd)/testdata"
layouts="$testdata/testkit-429-client-layouts.txt"
functional="$testdata/testkit-429-functional-spec.txt"

# stubfile <name> <file>: fails once with the content of the file, then succeeds.
stubfile() {
  cat > "$work/$1" <<STUB
#!/usr/bin/env bash
count=\$(cat "$work/$1.count" 2>/dev/null || echo 0)
echo \$((count + 1)) > "$work/$1.count"
if [ "\$count" -eq 0 ]; then cat "$2"; exit 1; fi
echo recovered
STUB
  chmod +x "$work/$1"
}
# derive <source> <target> <awk program>: the source log with the program applied.
derive() { awk "$3" "$1" > "$2"; }
# replace_chain <source> <target> <text>: the description lines from "Could not parse POM" down to the 429 line become the text.
replace_chain() {
  printf '%s\n' "$3" > "$work/replacement.txt"
  awk -v replacement="$work/replacement.txt" '
    /^ +> Could not parse POM/ && !done { while ((getline replaced < replacement) > 0) print replaced; skipping = 1; done = 1 }
    skipping { if (/Received status code 429/) skipping = 0; next }
    { print }' "$1" > "$2"
}

stubfile tk-layouts "$layouts"
expect tk-layouts 0 2 recovered
stubfile tk-functional "$functional"
expect tk-functional 0 2 recovered
# Both logs in one run: two failed tests, both downloads.
{ sed '/^1 test completed, 1 failed$/,$d' "$layouts"; sed '/^1 test completed, 1 failed$/,$d' "$functional"; echo "2 tests completed, 2 failed"; } > "$work/tk-both.txt"
stubfile tk-both "$work/tk-both.txt"
expect tk-both 0 2 recovered
# An unresolvable host ends the chain as well.
replace_chain "$functional" "$work/tk-host.txt" "                > Could not resolve host 'repo.maven.apache.org'"
stubfile tk-host "$work/tk-host.txt"
expect tk-host 0 2 recovered

# (a) The chain ends in "Could not find" with no download step: a missing dependency of the sample. The wrapper retries a bare
# "Could not find" of its own build (a transient CDN 404), but not one printed by a nested build, so this ends the run.
replace_chain "$functional" "$work/tk-notfound.txt" "          > Could not find io.example:missing:1.0.
             Searched in the following locations:
               - https://repo.maven.apache.org/maven2/io/example/missing/1.0/missing-1.0.pom
             Required by:
                 root project 'sample'"
stubfile tk-notfound "$work/tk-notfound.txt"
expect tk-notfound 1 1 "Could not find io.example:missing:1.0"
# (b) The 429 chain, and a compile error of the nested build, or a second failure of it.
derive "$functional" "$work/tk-compile.txt" '/^ +FAILURE: Build failed with an exception[.]$/ { print "    e: [ksp] /tmp/sample/src/main/kotlin/Book.kt:3: [client-document-invalid] bad document"; print "" } { print }'
stubfile tk-compile "$work/tk-compile.txt"
expect tk-compile 1 1 "client-document-invalid"
derive "$functional" "$work/tk-javac.txt" '/^ +FAILURE: Build failed with an exception[.]$/ { print "    /tmp/sample/src/main/java/Book.java:3: error: cannot find symbol"; print "" } { print }'
stubfile tk-javac "$work/tk-javac.txt"
expect tk-javac 1 1 "cannot find symbol"
derive "$functional" "$work/tk-second.txt" '/^ +\* Try:$/ { print "    * What went wrong:"; print "    Execution failed for task :compileKotlin."; print "    > Compilation error. See log for more details"; print "" } { print }'
stubfile tk-second "$work/tk-second.txt"
expect tk-second 1 1 "Compilation error"
derive "$functional" "$work/tk-twofailures.txt" '{ sub(/Build failed with an exception[.]$/, "Build completed with 2 failures.") } { print }'
stubfile tk-twofailures "$work/tk-twofailures.txt"
expect tk-twofailures 1 1 "completed with 2 failures"
derive "$functional" "$work/tk-sibling.txt" '/Received status code 429 from server: Too Many Requests$/ && !done { print; print "    > There were failing tests. See the report at: file:///x/index.html"; done = 1; next } { print }'
stubfile tk-sibling "$work/tk-sibling.txt"
expect tk-sibling 1 1 "There were failing tests"
# A chain that ends in another status, or in no download step.
derive "$functional" "$work/tk-403.txt" '{ sub(/Received status code 429 from server: Too Many Requests/, "Received status code 403 from server: Forbidden") } { print }'
stubfile tk-403 "$work/tk-403.txt"
expect tk-403 1 1 "status code 403"
# A step that is no resolution step in the middle of the chain, or a non-Gradle exception in the nested stack trace.
derive "$functional" "$work/tk-step.txt" '/^ +> Could not download micronaut-platform/ && !done { print "                > Failed to unpack the cached POM"; done = 1 } { print }'
stubfile tk-step "$work/tk-step.txt"
expect tk-step 1 1 "Failed to unpack"
derive "$functional" "$work/tk-npe.txt" '/^ +Caused by: org.gradle.api.resources.ResourceException/ { print "    Caused by: java.lang.NullPointerException: Cannot invoke x" } { print }'
stubfile tk-npe "$work/tk-npe.txt"
expect tk-npe 1 1 "NullPointerException"
# (c) A failed assertion of the nested build, and a 429 that a passing step printed.
cat > "$work/tk-assertion.txt" <<'LOG'
ClientLayoutsSampleTest > everyLayoutOfTheGuideGeneratesAndCompiles() FAILED
    org.gradle.testkit.runner.UnexpectedBuildFailure: Unexpected build execution failure in /tmp/sample with arguments [--stacktrace, test]

    Output:
    > Task :fetchMetadata
    Could not GET 'https://repo.maven.apache.org/maven2/x/x.pom'. Received status code 429 from server: Too Many Requests
    > Task :test FAILED

    SampleTest > generatesTheClient() FAILED
        org.opentest4j.AssertionFailedError: expected: <1> but was: <2>
            at app//org.junit.jupiter.api.AssertionUtils.fail(AssertionUtils.java:55)

    1 test completed, 1 failed

    FAILURE: Build failed with an exception.

    * What went wrong:
    Execution failed for task ':test'.
    > There were failing tests. See the report at: file:///tmp/sample/build/reports/tests/test/index.html

    * Try:
    > Run with --info or --debug option to get more log output.

    BUILD FAILED in 4s
        at app//org.gradle.testkit.runner.internal.DefaultGradleRunner.run(DefaultGradleRunner.java:374)

1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-build:buildToolsTest'.
> There were failing tests. See the report at: file:///x
LOG
stubfile tk-assertion "$work/tk-assertion.txt"
expect tk-assertion 1 1 "AssertionFailedError"
# The same, with the failure of the nested build described by a plain cause instead of the test summary.
derive "$work/tk-assertion.txt" "$work/tk-assertion-cause.txt" '/^ +> There were failing tests/ { print "    > Assertion failed: the generated client differs"; next } { print }'
stubfile tk-assertion-cause "$work/tk-assertion-cause.txt"
expect tk-assertion-cause 1 1 "AssertionFailedError"
# (d) No chain at all: a 429 printed by a passing step, no "What went wrong", or no output at all.
cat > "$work/tk-nochain.txt" <<'LOG'
ClientLayoutsSampleTest > everyLayoutOfTheGuideGeneratesAndCompiles() FAILED
    org.gradle.testkit.runner.UnexpectedBuildFailure: Unexpected build execution failure in /tmp/sample with arguments [--stacktrace, build]

    Output:
    > Task :fetchMetadata
    Could not GET 'https://repo.maven.apache.org/maven2/x/x.pom'. Received status code 429 from server: Too Many Requests
    > Task :build

    BUILD FAILED in 4s
        at app//org.gradle.testkit.runner.internal.DefaultGradleRunner.run(DefaultGradleRunner.java:374)

1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-build:buildToolsTest'.
> There were failing tests. See the report at: file:///x
LOG
stubfile tk-nochain "$work/tk-nochain.txt"
expect tk-nochain 1 1 "BUILD FAILED in 4s"
cat > "$work/tk-nooutput.txt" <<'LOG'
ClientLayoutsSampleTest > everyLayoutOfTheGuideGeneratesAndCompiles() FAILED
    org.gradle.testkit.runner.UnexpectedBuildFailure: Unexpected build execution failure in /tmp/sample with arguments [build]
        Caused by: org.gradle.internal.resource.transport.http.HttpErrorStatusCodeException: Could not GET 'https://x/y'. Received status code 429 from server: Too Many Requests
            at app//org.gradle.testkit.runner.internal.DefaultGradleRunner.run(DefaultGradleRunner.java:374)

1 test completed, 1 failed

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':test-suite-build:buildToolsTest'.
> There were failing tests. See the report at: file:///x
LOG
stubfile tk-nooutput "$work/tk-nooutput.txt"
expect tk-nooutput 1 1 "Received status code 429"
# Another exception in the block, or another failed test next to the download one.
derive "$layouts" "$work/tk-othercause.txt" '/^ +BUILD FAILED/ { print; print "    Caused by: java.lang.IllegalStateException: boom"; next } { print }'
stubfile tk-othercause "$work/tk-othercause.txt"
expect tk-othercause 1 1 "IllegalStateException"
{ sed '/^1 test completed, 1 failed$/,$d' "$layouts"; printf '%s\n' "OtherTest > checks() FAILED" "    java.lang.AssertionError: nope" "" "2 tests completed, 2 failed"; } > "$work/tk-otherfailed.txt"
stubfile tk-otherfailed "$work/tk-otherfailed.txt"
expect tk-otherfailed 1 1 "nope"
exit "$failures"

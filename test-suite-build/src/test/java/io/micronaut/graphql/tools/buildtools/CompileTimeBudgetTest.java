/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.tools.buildtools;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The budget check and the scenario definitions of the compile-time profile (#418). */
class CompileTimeBudgetTest {

    private static final List<String> SAMPLES = List.of("java-gradle", "kotlin-ksp", "kotlin-kapt", "groovy-gradle", "multi-module-gradle");
    private static final List<String> CLIENT_SAMPLES = List.of("java-client-gradle", "kotlin-ksp-client", "groovy-client-gradle");
    private static final Path PROFILER = Path.of(System.getProperty("sample.dir")).resolveSibling("profiler");

    @Test
    void scenariosCoverEverySampleEditAndMode() throws IOException {
        String text = java.nio.file.Files.readString(PROFILER.resolve("compile-time.scenarios"));
        for (String sample : SAMPLES) {
            assertEquals(List.of("clean", "body", "schema"), CompileTimeBudget.edits(sample), sample);
        }
        for (String sample : CLIENT_SAMPLES) {
            assertEquals(List.of("clean", "body", "document"), CompileTimeBudget.edits(sample), sample);
        }
        for (String sample : java.util.stream.Stream.concat(SAMPLES.stream(), CLIENT_SAMPLES.stream()).toList()) {
            for (String edit : CompileTimeBudget.edits(sample)) {
                for (String mode : List.of("on", "off")) {
                    String name = sample + "-" + edit + "-" + mode;
                    Matcher scenario = Pattern.compile("(?m)^" + Pattern.quote(name) + " \\{\n((?:  .*\n)+)\\}").matcher(text);
                    assertTrue(scenario.find(), "no scenario " + name);
                    String body = scenario.group(1);
                    assertTrue(body.contains("\"-PprofilerScenario=" + name + "\""), name + " does not carry its own name");
                    assertTrue(body.contains("${" + mode + "}"), name + " does not set the checks " + mode);
                    assertEquals(edit.equals("clean"), body.contains("cleanup-tasks = [\"clean\"]"), name);
                    assertEquals(edit.equals("body"), body.contains("editBody"), name);
                    assertEquals(edit.equals("schema"), body.contains("editSchema"), name);
                    assertEquals(edit.equals("document"), body.contains("editDocument"), name);
                }
            }
        }
    }

    @Test
    void budgetNamesACleanAndAnIncrementalLimitForEachSample() throws IOException {
        var budget = CompileTimeBudget.parse(java.nio.file.Files.readString(PROFILER.resolve("compile-time-budget.properties")));
        for (String sample : java.util.stream.Stream.concat(SAMPLES.stream(), CLIENT_SAMPLES.stream()).toList()) {
            for (String kind : List.of("clean", "incremental")) {
                assertTrue(Long.parseLong(budget.getProperty(sample + "." + kind, "").trim()) > 0, "no " + kind + " budget for " + sample);
            }
        }
    }

    @Test
    void medianOfTheMeasuredBuilds() {
        Map<String, Long> medians = CompileTimeBudget.medians(List.of(
                "scenario,a-clean-on,a-clean-off",
                "version,Gradle 9,Gradle 9",
                "warm-up build #1,9000.0,9000.0",
                "measured build #1,100.4,50.0",
                "measured build #2,300.0,70.0",
                "measured build #3,200.0,60.0",
                "measured build #4,400.0,80.0"));
        assertEquals(250L, medians.get("a-clean-on"));
        assertEquals(65L, medians.get("a-clean-off"));
    }

    @Test
    void failsWhenAMeasuredTimeExceedsItsBudget(@org.junit.jupiter.api.io.TempDir Path output) throws IOException {
        Path sample = java.nio.file.Files.createDirectories(output.resolve("a"));
        java.nio.file.Files.write(sample.resolve("benchmark.csv"), List.of(
                "scenario,a-clean-on,a-clean-off,a-body-on,a-body-off,a-schema-on,a-schema-off",
                "measured build #1,900,800,400,300,1500,300",
                "measured build #2,1000,850,500,300,1700,300",
                "measured build #3,1100,900,600,300,1600,300"));
        java.nio.file.Files.write(sample.resolve("compile-tasks.txt"), List.of(
                "a-clean-on :books compileJava 700", "a-clean-off :books compileJava 300"));
        var budget = CompileTimeBudget.parse("a.clean=1000\na.incremental=1000\n");
        CompileTimeBudget.Outcome outcome = CompileTimeBudget.check(output, budget, 3);
        assertEquals(List.of("a-schema-on: 1600 ms exceeds the incremental budget of 1000 ms"), outcome.violations());
        assertTrue(outcome.report().contains("| a | clean | 1000 | 850 | 150 | 1000 |"), outcome.report());
        assertTrue(outcome.report().contains("| a | clean | :books | compileJava | 700 | 300 | 400 |"), outcome.report());
    }

    @Test
    void aPullRequestSubsetJudgesOnlyTheSelectedSamplesAndEditsAndStillFailsOnAMiss(@org.junit.jupiter.api.io.TempDir Path output)
            throws IOException {
        Path a = java.nio.file.Files.createDirectories(output.resolve("a"));
        java.nio.file.Files.write(a.resolve("benchmark.csv"), List.of(
                "scenario,a-clean-on,a-clean-off,a-schema-on,a-schema-off",
                "measured build #1,900,800,1500,300",
                "measured build #2,1000,850,1700,300",
                "measured build #3,1100,900,1600,300"));
        var budget = CompileTimeBudget.parse("a.clean=1000\na.incremental=1000\nb.clean=1000\nb.incremental=1000\n");
        // sample b was not measured and its body edit was not selected: neither is judged
        assertEquals(List.of("a-schema-on: 1600 ms exceeds the incremental budget of 1000 ms"),
                CompileTimeBudget.check(output, budget, 3, java.util.Set.of("a"), java.util.Set.of("clean", "edit")).violations());
        // a selected sample that was not measured still fails
        assertEquals(List.of("b-clean-on: not measured", "b-clean-off: not measured", "b-schema-on: not measured"),
                CompileTimeBudget.check(output, budget, 3, java.util.Set.of("b"), java.util.Set.of("clean", "edit")).violations());
    }

    @Test
    void failsWhenTheChecksOffCleanBaselineWasNotMeasured(@org.junit.jupiter.api.io.TempDir Path output) throws IOException {
        Path sample = java.nio.file.Files.createDirectories(output.resolve("a"));
        java.nio.file.Files.write(sample.resolve("benchmark.csv"), List.of(
                "scenario,a-clean-on,a-body-on,a-body-off,a-schema-on,a-schema-off",
                "measured build #1,400,300,300,300,300"));
        var budget = CompileTimeBudget.parse("a.clean=1000\na.incremental=1000\n");
        CompileTimeBudget.Outcome outcome = CompileTimeBudget.check(output, budget, 3);
        assertEquals(List.of("a-clean-off: not measured"), outcome.violations());
        assertTrue(outcome.report().contains("| a | clean | 400 | - | - | 1000 |"), outcome.report());
    }

    @Test
    void failsWhenACleanBuildWithTheChecksIsMoreThan125TimesTheBuildWithout(@org.junit.jupiter.api.io.TempDir Path output)
            throws IOException {
        Path sample = java.nio.file.Files.createDirectories(output.resolve("a"));
        java.nio.file.Files.write(sample.resolve("benchmark.csv"), List.of(
                "scenario,a-clean-on,a-clean-off,a-body-on,a-body-off,a-schema-on,a-schema-off",
                "measured build #1,2000,1000,400,300,400,300"));
        var budget = CompileTimeBudget.parse("a.clean=5000\na.incremental=5000\n");
        assertEquals(List.of("a-clean-on: 2000 ms is more than 1.25 times the 1000 ms of the checks-off build and more than 500 ms above it"),
                CompileTimeBudget.check(output, budget, 5).violations());
    }

    @Test
    void theTrimmedProfileToleratesTheNoiseFloorOfShortBuildsAndTheNightlyDoesNot(@org.junit.jupiter.api.io.TempDir Path output)
            throws IOException {
        Path within = java.nio.file.Files.createDirectories(output.resolve("within"));
        java.nio.file.Files.write(within.resolve("benchmark.csv"), List.of(
                "scenario,within-clean-on,within-clean-off,within-body-on,within-body-off,within-schema-on,within-schema-off",
                "measured build #1,2900,2000,400,300,400,300"));
        Path over = java.nio.file.Files.createDirectories(output.resolve("over"));
        java.nio.file.Files.write(over.resolve("benchmark.csv"), List.of(
                "scenario,over-clean-on,over-clean-off,over-body-on,over-body-off,over-schema-on,over-schema-off",
                "measured build #1,2901,2000,400,300,400,300"));
        var budget = CompileTimeBudget.parse("within.clean=5000\nwithin.incremental=5000\nover.clean=5000\nover.incremental=5000\n");
        assertEquals(List.of("over-clean-on: 2901 ms is more than 1.25 times the 2000 ms of the checks-off build and more than 900 ms above it"),
                CompileTimeBudget.check(output, budget, 3).violations());
        assertEquals(List.of(
                        "over-clean-on: 2901 ms is more than 1.25 times the 2000 ms of the checks-off build and more than 500 ms above it",
                        "within-clean-on: 2900 ms is more than 1.25 times the 2000 ms of the checks-off build and more than 500 ms above it"),
                CompileTimeBudget.check(output, budget, 5).violations());
    }

    @Test
    void toleratesTheNoiseOfCleanBuildsMeasuredOnTheRunner(@org.junit.jupiter.api.io.TempDir Path output) throws IOException {
        // the failed runs: 922 against 737 ms (+185), 1279 against 952 ms (+327), and the largest difference of all runs (+393)
        StringBuilder limits = new StringBuilder();
        for (String[] pair : new String[][] {{"x922", "922", "737"}, {"x1279", "1279", "952"}, {"x1663", "1663", "1270"}}) {
            String name = pair[0];
            Path sample = java.nio.file.Files.createDirectories(output.resolve(name));
            java.nio.file.Files.write(sample.resolve("benchmark.csv"), List.of(
                    "scenario," + name + "-clean-on," + name + "-clean-off," + name + "-body-on," + name + "-body-off," + name
                            + "-schema-on," + name + "-schema-off",
                    "measured build #1," + pair[1] + "," + pair[2] + ",400,300,400,300"));
            limits.append(name).append(".clean=5000\n").append(name).append(".incremental=5000\n");
        }
        var budget = CompileTimeBudget.parse(limits.toString());
        assertEquals(List.of(), CompileTimeBudget.check(output, budget, 3).violations());
    }

    @Test
    void failsARealRegression(@org.junit.jupiter.api.io.TempDir Path output) throws IOException {
        Path sample = java.nio.file.Files.createDirectories(output.resolve("a"));
        java.nio.file.Files.write(sample.resolve("benchmark.csv"), List.of(
                "scenario,a-clean-on,a-clean-off,a-body-on,a-body-off,a-schema-on,a-schema-off",
                "measured build #1,3000,1000,400,300,400,300"));
        var budget = CompileTimeBudget.parse("a.clean=5000\na.incremental=5000\n");
        assertEquals(1, CompileTimeBudget.check(output, budget, 3).violations().size());
    }

    @Test
    void theSlackIsTheLimitOfTheDifference(@org.junit.jupiter.api.io.TempDir Path output) throws IOException {
        Path within = java.nio.file.Files.createDirectories(output.resolve("within"));
        java.nio.file.Files.write(within.resolve("benchmark.csv"), List.of(
                "scenario,within-clean-on,within-clean-off,within-body-on,within-body-off,within-schema-on,within-schema-off",
                "measured build #1,1300,800,400,300,400,300"));
        Path over = java.nio.file.Files.createDirectories(output.resolve("over"));
        java.nio.file.Files.write(over.resolve("benchmark.csv"), List.of(
                "scenario,over-clean-on,over-clean-off,over-body-on,over-body-off,over-schema-on,over-schema-off",
                "measured build #1,1301,800,400,300,400,300"));
        var budget = CompileTimeBudget.parse("within.clean=5000\nwithin.incremental=5000\nover.clean=5000\nover.incremental=5000\n");
        assertEquals(List.of("over-clean-on: 1301 ms is more than 1.25 times the 800 ms of the checks-off build and more than 500 ms above it"),
                CompileTimeBudget.check(output, budget, 5).violations());
    }

    @Test
    void theClientSamplesEditTheirDocumentAndTheOthersTheirSchema() {
        assertEquals(List.of("clean", "body", "document"), CompileTimeBudget.edits("java-client-gradle"));
        assertEquals(List.of("clean", "body", "schema"), CompileTimeBudget.edits("java-gradle"));
    }

    @Test
    void failsWhenABudgetedScenarioWasNotMeasured(@org.junit.jupiter.api.io.TempDir Path output) throws IOException {
        var budget = CompileTimeBudget.parse("a.clean=1000\na.incremental=1000\n");
        assertEquals(4, CompileTimeBudget.check(output, budget, 3).violations().size());
    }
}

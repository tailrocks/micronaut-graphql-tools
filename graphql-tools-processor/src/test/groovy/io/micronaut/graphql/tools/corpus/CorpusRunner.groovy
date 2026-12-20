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
package io.micronaut.graphql.tools.corpus

import groovy.json.JsonOutput
import groovy.transform.CompileStatic

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.util.concurrent.ConcurrentHashMap
import java.util.IdentityHashMap
import java.util.UUID
import java.util.stream.Stream

/**
 * Runs the cases of a {@link Corpus}: compiles one language of a case in process, twice (the checks off, which is what is
 * started, and the checks on, which is what a build does), starts the first through the {@link RuntimeBinder}, and asserts, per
 * case and language:
 *
 * <ol>
 *   <li>the compilation with {@code checks=false} succeeds, whatever the case: the escape hatch compiles a failing case clean;</li>
 *   <li>the startup verdict equals {@code expected/runtime.txt} (code, coordinate and schema location);</li>
 *   <li>an optional {@code execution.graphql} result equals {@code expected/execution.json};</li>
 *   <li>each optional {@code message-contains} fragment occurs in the startup failure message, and each optional
 *   {@code message-once} fragment occurs exactly once;</li>
 *   <li>the binding manifest of a bound startup equals {@code expected/manifest.txt}, where there is one;</li>
 *   <li>where the {@link CompileTimeBinder} is available (Java and Groovy): the compilation with the checks on reports exactly the
 *   findings of {@code expected/compile.txt}, as errors that fail it and warnings that do not;</li>
 *   <li>soundness: every compile error is a startup finding with the same code and coordinate; only the documented exceptions to
 *   the soundness rule ({@code corpus-soundness-exceptions.txt}) excuse one;</li>
 *   <li>completeness: a startup finding of a per-class code that the compile side misses is listed in
 *   {@code corpus-divergences.txt}. Both rules are {@link Parity}; they are also asserted on the recorded expectations,
 *   so they hold for a language that has no compile-time backend yet (Kotlin).</li>
 * </ol>
 *
 * <p>Orphan and stale files, an unsorted or malformed expectation and the divergence ceiling are reported by
 * {@link Corpus#getProblems()}. With {@code update} the runner rewrites the expected files instead of comparing, and the
 * diff of the pull request is the review ({@code ./gradlew :micronaut-graphql-tools-processor:corpusUpdate}).</p>
 */
@CompileStatic
final class CorpusRunner {

    final Corpus corpus
    final Binder runtimeBinder
    final CompileTimeBinder compileTimeBinder
    final boolean update
    /** wall time per case and language, in milliseconds */
    final Map<String, Long> timings = new ConcurrentHashMap<>()
    private final Map<Language, CaseCompiler> compilers

    private enum GoldenEditKind {
        WRITE,
        DELETE,
        PRUNE_EMPTY_PARENT
    }

    private static final class GoldenEdit {
        final GoldenEditKind kind
        final Path path
        final String text
        final String file

        GoldenEdit(GoldenEditKind kind, Path path, String text, String file) {
            this.kind = kind
            this.path = path
            this.text = text
            this.file = file
        }
    }

    CorpusRunner(Corpus corpus, List<CaseCompiler> compilers, Binder runtimeBinder = new RuntimeBinder(),
                 CompileTimeBinder compileTimeBinder = NoCompileTimeBinder.INSTANCE, boolean update = false) {
        this.corpus = corpus
        this.runtimeBinder = runtimeBinder
        this.compileTimeBinder = compileTimeBinder
        this.update = update
        this.compilers = compilers.collectEntries { [(it.language): it] } as Map<Language, CaseCompiler>
    }

    /** @return the languages this runner compiles in process */
    Set<Language> languages() {
        return compilers.keySet()
    }

    /** @return each case with each language this runner compiles: the units to run */
    List<List<Object>> units() {
        String only = CorpusFixtures.only()
        return corpus.units().findAll {
            compilers.containsKey((Language) it[1]) && (only == null || ((CorpusCase) it[0]).name ==~ only)
        }
    }

    /**
     * @param shard  the index of a shard, from 0
     * @param shards how many shards the units are dealt to, one after the other
     * @return the units of {@link #units()} that fall to the shard: every shard runs in a JVM of its own, so that the cases of a
     * corpus run in parallel (see {@code CorpusShards}). A selection of cases ({@code -Pcorpus.only}) is
     * every shard's, which a shard with no case would otherwise fail on (Spock rejects an empty data provider).
     */
    List<List<Object>> units(int shard, int shards) {
        return units(shard, shards, CorpusSlice.ALL)
    }

    /**
     * @param slice the part of the corpus that this CI job leg runs ({@link CorpusSlice}): the units are cut to it first, by case and
     *              language, and the units of the slice are dealt to the shards
     * @return the units of the slice that fall to the shard
     */
    List<List<Object>> units(int shard, int shards, CorpusSlice slice) {
        List<List<Object>> all = units()
        if (CorpusFixtures.only() != null) {
            return all
        }
        List<List<Object>> mine = slice.select(all) { List<Object> unit -> "${((CorpusCase) unit[0]).name} [${((Language) unit[1]).dir}]".toString() }
        return mine.indices.findAll { int index -> index % shards == shard }.collect { mine.get(it) }
    }

    /**
     * Runs one case in one language.
     *
     * @throws AssertionError listing every violated assertion
     */
    void run(CorpusCase corpusCase, Language language) {
        if (corpusCase.executionQueryProblem != null) {
            throw new AssertionError("${label(corpusCase, language)}: ${corpusCase.executionQueryProblem}".toString())
        }
        if (update) {
            validateUpdateInputs(corpusCase, language)
        }
        long start = System.nanoTime()
        Path work = Files.createTempDirectory('corpus-' + corpusCase.name.replace('/', '-') + '-' + language.dir + '-')
        try {
            CaseCompiler compiler = compilers.get(language)
            CompiledCase compiled = compiler.compile(corpusCase, work.resolve('unchecked'))
            if (!compiled.success && corpusCase.uncheckedImpossible() == null) {
                // the first of the two compilations: the escape hatch (checks=false) must compile every case, failing or not
                throw new AssertionError("${label(corpusCase, language)}: the sources do not compile with the checks off (checks=false):\n  ${compiled.errors.join('\n  ')}".toString())
            }
            BindRequest request = new BindRequest(corpusCase, language, compiler, compiled, work)
            if (corpusCase.uncheckedImpossible() != null) {
                List<String> failures = uncheckedImpossibleFailures(corpusCase, compiled)
                if (failures.empty && !update) {
                    failures.addAll(compareCompile(corpusCase, language, compileTimeBinder.bind(request)))
                }
                if (!failures.empty) {
                    throw new AssertionError("${label(corpusCase, language)}:\n  ${failures.join('\n  ')}".toString())
                }
                return
            }
            Verdict runtime = runtimeBinder.bind(request)
            Verdict compile = compileTimeBinder.bind(request)
            if (update) {
                List<String> missingMessage = missingMessageFragments(corpusCase, runtime)
                if (!missingMessage.empty) {
                    String actual = runtime.startupMessage == null ? '(no startup message)' : runtime.startupMessage
                    throw new AssertionError(("${label(corpusCase, language)}: ${runtimeBinder.name} startup message does not contain required text:\n" +
                            "  - missing: ${missingMessage.join(' | ')}\n  - actual: ${actual}").toString())
                }
                boolean hasExecutionQuery = corpusCase.executionQueryPresent
                if (hasExecutionQuery && !runtime.bound) {
                    throw new AssertionError("cannot update expected/${CorpusCase.EXECUTION_RESULT} because the startup does not bind".toString())
                }
                if (hasExecutionQuery && runtime.executionResult == null) {
                    throw new AssertionError("cannot update expected/${CorpusCase.EXECUTION_RESULT} because no execution result was returned".toString())
                }
                String executionJson = null
                if (hasExecutionQuery) {
                    try {
                        ExecutionExpectation.SerializedResult result = ExecutionExpectation.serialize(runtime.executionResult)
                        executionJson = result.json + '\n'
                    } catch (IllegalArgumentException e) {
                        throw new AssertionError("cannot update expected/${CorpusCase.EXECUTION_RESULT} because the generated result is not valid JSON: ${e.message}".toString(), e)
                    }
                }
                CorpusCase fresh = CorpusCase.load(corpus.root, corpusCase.dir)
                List<GoldenEdit> edits = planEmptyParentPrunes(
                        planUpdate(fresh, corpusCase, language, runtime, compile, hasExecutionQuery, executionJson))
                preflight(corpus.root, fresh, language, edits)
                apply(fresh, edits)
                return
            }
            List<String> failures = compare(corpusCase, language, runtime, compile)
            if (!failures.empty) {
                throw new AssertionError("${label(corpusCase, language)}:\n  ${failures.join('\n  ')}".toString())
            }
        } finally {
            timings.put(label(corpusCase, language), (System.nanoTime() - start).intdiv(1_000_000))
            work.toFile().deleteDir()
        }
    }

    List<String> compare(CorpusCase corpusCase, Language language, Verdict runtime, Verdict compile) {
        List<String> failures = []
        Verdict expectedRuntime = corpusCase.expectedVerdict(language, 'runtime.txt')
        if (expectedRuntime.lines() != runtime.lines()) {
            failures.add("${runtimeBinder.name} verdict differs from expected/runtime.txt:\n${diff(expectedRuntime.lines(), runtime.lines())}".toString())
        }
        if (corpusCase.messageContains != null || corpusCase.messageOnce != null || corpusCase.messageAbsent != null) {
            List<String> missingMessage = missingMessageFragments(corpusCase, runtime)
            if (!missingMessage.empty) {
                String actual = runtime.startupMessage == null ? '(no startup message)' : runtime.startupMessage
                failures.add(("${runtimeBinder.name} startup message does not contain required text:\n" +
                        "    - missing: ${missingMessage.join(' | ')}\n    - actual: ${actual}").toString())
            }
        }
        if (corpusCase.startupPhase != null && runtime.startupPhase != corpusCase.startupPhase) {
            failures.add("${CorpusCase.STARTUP_PHASE} is ${corpusCase.startupPhase} in case.properties, but the startup failure is at ${runtime.startupPhase ?: 'no binding failure'}".toString())
        }
        String expectedManifest = corpusCase.expected(language, 'manifest.txt')
        if (expectedManifest != null) {
            if (!runtime.bound) {
                failures.add('expected/manifest.txt is recorded but the startup does not bind')
            } else if (runtime.manifest == null) {
                failures.add('expected/manifest.txt is recorded but the case does not record a manifest (manifest.enabled is off)')
            } else if (expectedManifest != runtime.manifest) {
                failures.add("the binding manifest differs from expected/manifest.txt:\n${diff(expectedManifest.readLines(), runtime.manifest.readLines())}".toString())
            }
        }
        ExecutionExpectation execution = corpusCase.execution(language)
        if (corpusCase.executionQueryPresent) {
            if (execution == null) {
                failures.add("${CorpusCase.EXPECTED}/${CorpusCase.EXECUTION_RESULT} is missing or invalid".toString())
            } else if (!runtime.bound) {
                failures.add("expected/${CorpusCase.EXECUTION_RESULT} is recorded but the startup does not bind".toString())
            } else {
                ExecutionExpectation.SerializedResult actualResult = null
                String actualJson
                if (runtime.executionResult == null) {
                    actualJson = '(no execution result)'
                } else {
                    try {
                        actualResult = ExecutionExpectation.serialize(runtime.executionResult)
                        actualJson = actualResult.json
                    } catch (IllegalArgumentException e) {
                        actualJson = "(not valid JSON: ${e.message})".toString()
                    }
                }
                if (actualResult == null || !execution.matches(actualResult)) {
                    String expectedJson = JsonOutput.toJson(execution.expectedResult)
                    failures.add(("GraphQL execution result differs from expected/${CorpusCase.EXECUTION_RESULT}:\n" +
                            "    - expected: ${expectedJson}\n    + actual:   ${actualJson}").toString())
                }
            }
        }
        failures.addAll(compareCompile(corpusCase, language, compile))
        if (compile.available) {
            failures.addAll(Parity.check(corpusCase.name, language, runtime, compile, corpus.divergences,
                    Parity.relaxedCodes(corpusCase.config), corpus.exceptions, corpusCase.checksOff(), corpusCase))
        }
        return failures
    }

    /** @return the differences between the checked compilation and the recorded {@code compile.txt}, none if the backend is unavailable */
    private List<String> compareCompile(CorpusCase corpusCase, Language language, Verdict compile) {
        List<String> failures = []
        String compileFile = compilers.get(language).compileVerdictFile(corpusCase)
        Verdict expectedCompile = corpusCase.expectedVerdict(language, compileFile)
        if (compile.available) {
            if (expectedCompile == null) {
                failures.add("the compile-time backend is available but expected/${compileFile} is not recorded".toString())
            } else if (expectedCompile.lines() != compile.lines()) {
                failures.add("${compileTimeBinder.name} verdict differs from expected/${compileFile}:\n${diff(expectedCompile.lines(), compile.lines())}".toString())
            }
        }
        return failures
    }

    /**
     * A case with {@code compile.unchecked-impossible} has no build to start: the escape hatch (checks=false) fails as well, with the
     * error that the reason names, and a startup verdict does not exist.
     */
    private static List<String> uncheckedImpossibleFailures(CorpusCase corpusCase, CompiledCase compiled) {
        String code = corpusCase.uncheckedImpossibleCode()
        if (compiled.success) {
            return ["compile.${CorpusCase.UNCHECKED_IMPOSSIBLE}=${corpusCase.uncheckedImpossible()}, but the sources compile with the checks off (checks=false): drop the setting and record a startup verdict".toString()]
        }
        if (!compiled.errors.any { it.contains('[' + code + ']') }) {
            return ["compile.${CorpusCase.UNCHECKED_IMPOSSIBLE}=${corpusCase.uncheckedImpossible()}: the compilation with the checks off fails, but not with ${code}:\n  ${compiled.errors.join('\n  ')}".toString()]
        }
        return []
    }

    private static List<String> missingMessageFragments(CorpusCase corpusCase, Verdict runtime) {
        String message = runtime.startupMessage
        List<String> missing = (corpusCase.messageContains ?: []).findAll { String fragment ->
            message == null || !message.contains(fragment)
        }
        missing.addAll((corpusCase.messageOnce ?: []).findAll { String fragment ->
            message == null || message.count(fragment) != 1
        }.collect { String fragment -> "${fragment} (exactly once)".toString() })
        missing.addAll((corpusCase.messageAbsent ?: []).findAll { String fragment ->
            message == null || message.contains(fragment)
        }.collect { String fragment -> "${fragment} (absent)".toString() })
        return missing
    }

    private static void validateUpdateInputs(CorpusCase corpusCase, Language language) {
        if (corpusCase.messageContains != null && corpusCase.messageContains.empty) {
            throw new AssertionError("${label(corpusCase, language)}: ${CorpusCase.PROPERTIES}: ${CorpusCase.MESSAGE_CONTAINS} must contain at least one nonempty line".toString())
        }
        if (corpusCase.messageOnce != null && corpusCase.messageOnce.empty) {
            throw new AssertionError("${label(corpusCase, language)}: ${CorpusCase.PROPERTIES}: ${CorpusCase.MESSAGE_ONCE} must contain at least one nonempty line".toString())
        }
        if (corpusCase.messageAbsent != null && corpusCase.messageAbsent.empty) {
            throw new AssertionError("${label(corpusCase, language)}: ${CorpusCase.PROPERTIES}: ${CorpusCase.MESSAGE_ABSENT} must contain at least one nonempty line".toString())
        }
        boolean hasExecutionQuery = corpusCase.executionQueryPresent
        boolean hasExecutionResult = corpusCase.hasBaseExpected(CorpusCase.EXECUTION_RESULT) ||
                corpusCase.languages().any { Language candidate -> corpusCase.hasOwnExpected(candidate, CorpusCase.EXECUTION_RESULT) }
        if (hasExecutionResult && !hasExecutionQuery) {
            throw new AssertionError("cannot update expected/${CorpusCase.EXECUTION_RESULT} because ${CorpusCase.EXECUTION_QUERY} is missing".toString())
        }
        if (hasExecutionQuery && corpusCase.executionQuery.trim().empty) {
            throw new AssertionError("cannot update expected/${CorpusCase.EXECUTION_RESULT} because ${CorpusCase.EXECUTION_QUERY} is empty".toString())
        }
    }

    private static boolean validExecutionResult(CorpusCase corpusCase, String json) {
        try {
            ExecutionExpectation.parse(corpusCase.executionQuery, json)
            return true
        } catch (IllegalArgumentException ignored) {
            return false
        }
    }

    /** The timings, one line per case and language, slowest first. */
    String report() {
        return timings.entrySet().sort { -it.value }.collect { String.format('%6d ms  %s', it.value, it.key) }.join('\n') + '\n'
    }

    private static boolean recorded(CorpusCase c, Language language, String file) {
        return c.hasOwnExpected(language, file) || c.hasBaseExpected(file)
    }

    /**
     * Plans every golden change from one fresh snapshot, preflights its destinations, and applies that same ordered plan.
     */
    private List<GoldenEdit> planUpdate(CorpusCase c, CorpusCase initial, Language language, Verdict runtime, Verdict compile,
                                        boolean hasExecutionQuery, String executionJson) {
        List<GoldenEdit> edits = []
        planWrite(c, initial, language, 'runtime.txt', runtime.lines().join('\n') + '\n', edits)
        if (hasExecutionQuery) {
            planWrite(c, initial, language, CorpusCase.EXECUTION_RESULT, executionJson, edits)
        }
        if (recorded(c, language, 'manifest.txt')) {
            if (runtime.bound && runtime.manifest != null) {
                planWrite(c, initial, language, 'manifest.txt', runtime.manifest, edits)
            } else if (!runtime.bound) {
                planRemoveFailedManifest(c, language, edits)
            }
        }
        if (compile.available && compilers.get(language).compileVerdictFile(initial) == 'compile.txt') {
            planWrite(c, initial, language, 'compile.txt', compile.lines().join('\n') + '\n', edits)
        }
        return edits
    }

    /**
     * Plans a file using the ownership present at the start of the update: existing overrides stay when they differ from
     * base, the first language inheriting base refreshes it, and any language repairs a missing or invalid execution base.
     */
    private static void planWrite(CorpusCase c, CorpusCase initial, Language language, String file, String text,
                                  List<GoldenEdit> edits) {
        Path base = c.expectedPath(null, file)
        Path own = c.expectedPath(language, file)
        boolean hasBase = c.hasBaseExpected(file)
        String oldBase = hasBase ? c.baseExpectedText(file) : null
        Language sharedWriter = initial.languages().find { Language candidate -> !initial.hasOwnExpected(candidate, file) }
        boolean invalidExecutionBase = hasBase && file == CorpusCase.EXECUTION_RESULT && !validExecutionResult(c, oldBase)
        if (invalidExecutionBase && sharedWriter == null) {
            addDelete(edits, base, false)
            hasBase = false
            oldBase = null
            invalidExecutionBase = false
        }
        boolean repairBase = language == sharedWriter && (invalidExecutionBase || (!hasBase && !c.hasOwnExpected(language, file)))
        if (file == CorpusCase.EXECUTION_RESULT && (!hasBase || invalidExecutionBase)) {
            repairBase = !initial.hasOwnExpected(language, file) && !c.hasOwnExpected(language, file)
        }
        if (hasBase && !repairBase && c.hasOwnExpected(language, file)) {
            if (sameExpected(file, oldBase, text)) {
                planDeleteExpectedOverride(c, language, file, edits)
            } else {
                addWrite(edits, own, text)
            }
        } else if (repairBase || language == sharedWriter && hasBase) {
            // Keep the old result for every other language that currently inherits the base. A later update removes or
            // refreshes its override after that language has been recomputed.
            if (hasBase) {
                c.languages().findAll { it != language && !c.hasOwnExpected(it, file) }.each { Language skipped ->
                    if (!sameExpected(file, oldBase, text) && (file != CorpusCase.EXECUTION_RESULT || validExecutionResult(c, oldBase))) {
                        Path skippedPath = c.expectedPath(skipped, file)
                        addWrite(edits, skippedPath, oldBase)
                    }
                }
            }
            addWrite(edits, base, text)
            planDeleteEquivalentOverrides(c, file, text, edits)
        } else if (!hasBase) {
            addWrite(edits, own, text)
        } else if (sameExpected(file, oldBase, text)) {
            planDeleteExpectedOverride(c, language, file, edits)
        } else {
            addWrite(edits, own, text)
        }
    }

    private static void planRemoveFailedManifest(CorpusCase corpusCase, Language language, List<GoldenEdit> edits) {
        String file = 'manifest.txt'
        Path base = corpusCase.expectedPath(null, file)
        if (Files.isRegularFile(base)) {
            String shared = Files.readString(base, StandardCharsets.UTF_8)
            corpusCase.languages().findAll { Language candidate ->
                candidate != language && !corpusCase.hasOwnExpected(candidate, file)
            }.each { Language inheritor ->
                addWrite(edits, corpusCase.expectedPath(inheritor, file), shared)
            }
            addDelete(edits, base, false)
        }
        planDeleteExpectedOverride(corpusCase, language, file, edits)
    }

    private static void addWrite(List<GoldenEdit> edits, Path path, String text) {
        edits.add(new GoldenEdit(GoldenEditKind.WRITE, path, text, path.fileName.toString()))
    }

    private static void addDelete(List<GoldenEdit> edits, Path path, boolean pruneParent) {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            edits.add(new GoldenEdit(GoldenEditKind.DELETE, path, null, path.fileName.toString()))
            if (pruneParent) {
                edits.add(new GoldenEdit(GoldenEditKind.PRUNE_EMPTY_PARENT, path.parent, null, path.fileName.toString()))
            }
        }
    }

    private static List<GoldenEdit> planEmptyParentPrunes(List<GoldenEdit> edits) {
        List<GoldenEdit> fileEdits = []
        Map<Path, GoldenEdit> pruneCandidates = new LinkedHashMap<>()
        Map<Path, GoldenEditKind> finalActions = new LinkedHashMap<>()
        edits.each { GoldenEdit edit ->
            Path path = edit.path.toAbsolutePath().normalize()
            if (edit.kind == GoldenEditKind.PRUNE_EMPTY_PARENT) {
                if (!pruneCandidates.containsKey(path)) {
                    pruneCandidates.put(path, edit)
                }
            } else {
                fileEdits.add(edit)
                finalActions.put(path, edit.kind)
            }
        }

        List<GoldenEdit> result = new ArrayList<>(fileEdits)
        Set<Path> candidatePaths = pruneCandidates.keySet()
        pruneCandidates.each { Path path, GoldenEdit edit ->
            if (projectedDirectoryEmpty(path, finalActions, candidatePaths)) {
                result.add(edit)
            }
        }
        return result
    }

    private static boolean projectedDirectoryEmpty(Path directory, Map<Path, GoldenEditKind> finalActions,
                                                   Set<Path> pruneCandidates) {
        Path normalizedDirectory = directory.toAbsolutePath().normalize()
        if (!Files.isDirectory(normalizedDirectory, LinkOption.NOFOLLOW_LINKS)) {
            return false
        }
        for (Map.Entry<Path, GoldenEditKind> action : finalActions.entrySet()) {
            if (action.getValue() == GoldenEditKind.WRITE && normalizedDirectory.equals(action.getKey().parent)) {
                return false
            }
        }
        try (Stream<Path> children = Files.list(normalizedDirectory)) {
            java.util.Iterator<Path> iterator = children.iterator()
            while (iterator.hasNext()) {
                Path child = iterator.next().toAbsolutePath().normalize()
                GoldenEditKind action = finalActions.get(child)
                if (action == GoldenEditKind.DELETE) {
                    continue
                }
                if (action == GoldenEditKind.WRITE) {
                    return false
                }
                if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS) && pruneCandidates.contains(child) &&
                        projectedDirectoryEmpty(child, finalActions, pruneCandidates)) {
                    continue
                }
                return false
            }
            return true
        } catch (IOException ignored) {
            // If the directory cannot be inspected, leave it in place; a leftover empty directory is harmless.
            return false
        }
    }

    private static void planDeleteExpectedOverride(CorpusCase corpusCase, Language language, String file, List<GoldenEdit> edits) {
        addDelete(edits, corpusCase.expectedPath(language, file), true)
    }

    private static void preflight(Path corpusRoot, CorpusCase corpusCase, Language language, List<GoldenEdit> edits) {
        if (!edits.empty) {
            preflightCaseAncestry(corpusRoot, corpusCase, language)
        }
        Path expectedRoot = corpusCase.dir.resolve(CorpusCase.EXPECTED)
        edits.each { GoldenEdit edit ->
            boolean exists = Files.exists(edit.path, LinkOption.NOFOLLOW_LINKS)
            if (edit.kind == GoldenEditKind.PRUNE_EMPTY_PARENT) {
                if (exists && Files.isSymbolicLink(edit.path)) {
                    String relative = relativePath(corpusCase, edit.path)
                    throw new AssertionError("${label(corpusCase, language)}: cannot update ${CorpusCase.EXPECTED}/${edit.file} because destination parent ${relative} is a symbolic link".toString())
                }
                if (Files.isDirectory(edit.path, LinkOption.NOFOLLOW_LINKS)) {
                    preflightParents(corpusCase, language, edit.path, edit.file, expectedRoot)
                    preflightMutationParent(corpusCase, language, edit.path, edit.file, expectedRoot)
                    if (!Files.isReadable(edit.path) || !Files.isExecutable(edit.path)) {
                        String relative = relativePath(corpusCase, edit.path)
                        throw new AssertionError("${label(corpusCase, language)}: cannot inspect ${relative} while updating ${CorpusCase.EXPECTED}/${edit.file} because the directory is not readable and searchable".toString())
                    }
                }
                return
            }
            if (edit.kind == GoldenEditKind.DELETE && !exists) {
                return
            }
            String relative = relativePath(corpusCase, edit.path)
            if (exists && Files.isSymbolicLink(edit.path)) {
                throw new AssertionError("${label(corpusCase, language)}: cannot update ${CorpusCase.EXPECTED}/${edit.file} because destination ${relative} is a symbolic link".toString())
            }
            if (exists && Files.isDirectory(edit.path, LinkOption.NOFOLLOW_LINKS)) {
                throw new AssertionError("${label(corpusCase, language)}: cannot update ${CorpusCase.EXPECTED}/${edit.file} because destination ${relative} is a directory".toString())
            }
            if (exists && !Files.isRegularFile(edit.path, LinkOption.NOFOLLOW_LINKS)) {
                throw new AssertionError("${label(corpusCase, language)}: cannot update ${CorpusCase.EXPECTED}/${edit.file} because destination ${relative} is not a regular file".toString())
            }
            preflightParents(corpusCase, language, edit.path, edit.file, expectedRoot)
            preflightMutationParent(corpusCase, language, edit.path, edit.file, expectedRoot)
        }
    }

    private static void preflightCaseAncestry(Path corpusRoot, CorpusCase corpusCase, Language language) {
        Path root = corpusRoot.toAbsolutePath().normalize()
        Path caseDir = corpusCase.dir.toAbsolutePath().normalize()
        if (!caseDir.startsWith(root)) {
            throw new AssertionError("${label(corpusCase, language)}: cannot update expected files because case path is outside the configured corpus root".toString())
        }
        Path relativeCase = root.relativize(caseDir)
        Path current = root
        relativeCase.each { Path component ->
            current = current.resolve(component)
            if (Files.isSymbolicLink(current)) {
                String relative = root.relativize(current).toString().replace(File.separatorChar, '/' as char)
                throw new AssertionError("${label(corpusCase, language)}: cannot update expected files because case path ${relative} is a symbolic link".toString())
            }
        }
    }

    private static void preflightParents(CorpusCase corpusCase, Language language, Path destination, String file, Path expectedRoot) {
        Path parent = destination.parent
        while (parent != null && parent.startsWith(expectedRoot)) {
            boolean exists = Files.exists(parent, LinkOption.NOFOLLOW_LINKS)
            if (exists && Files.isSymbolicLink(parent)) {
                String relative = relativePath(corpusCase, parent)
                throw new AssertionError("${label(corpusCase, language)}: cannot update ${CorpusCase.EXPECTED}/${file} because destination parent ${relative} is a symbolic link".toString())
            }
            if (exists && !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
                String relative = relativePath(corpusCase, parent)
                throw new AssertionError("${label(corpusCase, language)}: cannot update ${CorpusCase.EXPECTED}/${file} because destination parent ${relative} is not a directory".toString())
            }
            if (parent.equals(expectedRoot)) {
                break
            }
            parent = parent.parent
        }
    }

    private static void preflightMutationParent(CorpusCase corpusCase, Language language, Path destination,
                                                String file, Path expectedRoot) {
        Path parent = destination.parent
        Path existing = parent
        while (existing != null && existing.startsWith(expectedRoot) && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            existing = existing.parent
        }
        if (existing == null) {
            throw new AssertionError("${label(corpusCase, language)}: cannot update ${CorpusCase.EXPECTED}/${file} because no existing destination parent can be modified".toString())
        }
        String relative = relativePath(corpusCase, existing)
        if (!Files.isWritable(existing) || !Files.isExecutable(existing)) {
            String relativeDestination = relativePath(corpusCase, destination)
            throw new AssertionError("${label(corpusCase, language)}: cannot update ${relativeDestination} because destination parent ${relative} is not writable and searchable".toString())
        }
    }

    private static String relativePath(CorpusCase corpusCase, Path path) {
        return corpusCase.dir.relativize(path).toString().replace(File.separatorChar, '/' as char)
    }

    private static void apply(CorpusCase corpusCase, List<GoldenEdit> edits) {
        Path expectedRoot = corpusCase.dir.resolve(CorpusCase.EXPECTED)
        List<Path> createdDirectories = []
        Map<GoldenEdit, Path> stagedWrites = new IdentityHashMap<>()
        List<Path> pruneParents = []
        try {
            edits.each { GoldenEdit edit ->
                if (edit.kind == GoldenEditKind.WRITE) {
                    createExpectedParents(edit.path.parent, expectedRoot, createdDirectories)
                    Path staged = Files.createTempFile(edit.path.parent, '.corpus-golden-', '.tmp')
                    stagedWrites.put(edit, staged)
                    Files.writeString(staged, edit.text, StandardCharsets.UTF_8)
                    setGoldenPermissions(edit.path, staged)
                }
            }

            edits.each { GoldenEdit edit ->
                if (edit.kind == GoldenEditKind.WRITE) {
                    Files.move(stagedWrites.get(edit), edit.path,
                            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } else if (edit.kind == GoldenEditKind.DELETE) {
                    Files.deleteIfExists(edit.path)
                } else if (!pruneParents.contains(edit.path)) {
                    pruneParents.add(edit.path)
                }
            }
            pruneParents.each { Path parent ->
                if (Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
                    boolean empty
                    try (Stream<Path> children = Files.list(parent)) {
                        empty = !children.findAny().isPresent()
                    }
                    if (empty) {
                        Files.delete(parent)
                    }
                }
            }
        } finally {
            stagedWrites.values().each { Path staged -> Files.deleteIfExists(staged) }
            cleanupEmptyDirectories(createdDirectories)
        }
    }

    private static void createExpectedParents(Path parent, Path expectedRoot, List<Path> createdDirectories) {
        List<Path> missing = []
        Path current = parent
        while (current != null && current.startsWith(expectedRoot) && !Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
            missing.add(current)
            current = current.parent
        }
        missing.reverseEach { Path directory ->
            Files.createDirectory(directory)
            createdDirectories.add(directory)
        }
    }

    private static void setGoldenPermissions(Path destination, Path staged) {
        if (!Files.getFileStore(staged.parent).supportsFileAttributeView('posix')) {
            return
        }
        Set<PosixFilePermission> permissions
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
            permissions = Files.getPosixFilePermissions(destination, LinkOption.NOFOLLOW_LINKS)
        } else {
            permissions = ordinaryFilePermissions(staged.parent)
        }
        Files.setPosixFilePermissions(staged, permissions)
    }

    private static Set<PosixFilePermission> ordinaryFilePermissions(Path parent) {
        Path probe = parent.resolve('.corpus-golden-mode-' + UUID.randomUUID().toString() + '.tmp')
        boolean created = false
        try {
            Files.createFile(probe)
            created = true
            return Files.getPosixFilePermissions(probe, LinkOption.NOFOLLOW_LINKS)
        } finally {
            if (created) {
                Files.deleteIfExists(probe)
            }
        }
    }

    private static void cleanupEmptyDirectories(List<Path> directories) {
        directories.reverseEach { Path directory ->
            try {
                Files.deleteIfExists(directory)
            } catch (java.nio.file.DirectoryNotEmptyException ignored) {
                // A completed write uses the directory; a failed staged update leaves it empty and removable.
            }
        }
    }

    private static boolean sameExpected(String file, String left, String right) {
        if (left == null || right == null) {
            return false
        }
        return file == CorpusCase.EXECUTION_RESULT ? ExecutionExpectation.sameJsonObject(left, right) : left == right
    }

    /** A refreshed base makes any equal language override redundant, even if that language was updated earlier. */
    private static void planDeleteEquivalentOverrides(CorpusCase c, String file, String text, List<GoldenEdit> edits) {
        c.languages().each { Language language ->
            Path own = c.expectedPath(language, file)
            if (!Files.isRegularFile(own)) {
                return
            }
            String existing = c.ownExpectedText(language, file)
            if (existing == null) {
                return
            }
            boolean equivalent
            try {
                equivalent = sameExpected(file, existing, text)
            } catch (IllegalArgumentException ignored) {
                // Keep malformed language-specific data for its own update to repair; another language must not erase it.
                return
            }
            if (equivalent) {
                planDeleteExpectedOverride(c, language, file, edits)
            }
        }
    }

    private static String label(CorpusCase c, Language language) {
        return "${c.name} [${language.dir}]".toString()
    }

    private static String diff(List<String> expected, List<String> actual) {
        List<String> lines = []
        expected.findAll { !actual.contains(it) }.each { lines.add("    - expected: ${it}".toString()) }
        actual.findAll { !expected.contains(it) }.each { lines.add("    + actual:   ${it}".toString()) }
        return lines.empty ? '    (same lines, different order)' : lines.join('\n')
    }

}

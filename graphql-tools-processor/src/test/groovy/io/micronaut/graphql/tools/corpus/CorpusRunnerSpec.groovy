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

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.util.stream.Stream

/**
 * The tests of the corpus runner itself (#142): the layout rules, runtime and compile assertions, the divergence ceiling and the
 * golden update, on small corpora written to a temporary directory and judged by stub binders, so that no compiler and
 * no application context is involved.
 */
class CorpusRunnerSpec extends Specification {

    static final Finding UNBOUND = new Finding('unbound-resolver-method', 'example.A#stray()')
    static final Finding MISSING = new Finding('field-not-bound', 'Query.missing', 'schema.graphqls:3:3')

    @TempDir
    Path dir

    @TempDir
    Path outsideDir

    // ------------------------------------------------------------------------------------------------ fixtures

    /** One case `a` in Java, with the given expected files. */
    private Path corpus(Map<String, String> expected = [:], String divergences = 'max-entries: 0\n', Map<String, String> more = [:],
                        String exceptions = 'max-entries: 0\n') {
        Map<String, String> files = [
                'a/case.properties'          : 'description=a\ntags=area:test\n',
                'a/schema.graphqls'          : 'type Query { a: String }\n',
                'a/java/example/A.java'      : 'package example; class A { }\n',
                'corpus-divergences.txt'     : divergences,
                'corpus-soundness-exceptions.txt': exceptions,
                'corpus-language-differences.txt': 'max-entries: 0\n',
        ]
        expected.each { name, text -> files.put('a/expected/' + name, text) }
        files.putAll(more)
        files.each { name, text ->
            Path file = dir.resolve(name)
            Files.createDirectories(file.parent)
            Files.writeString(file, text)
        }
        return dir
    }

    private CorpusRunner runner(Path root, Verdict runtime, Verdict compile = Verdict.unavailable(), boolean update = false) {
        return runner(new Corpus(root), Language.JAVA, runtime, compile, update)
    }

    private CorpusRunner runner(Corpus corpus, Language language, Verdict runtime, Verdict compile = Verdict.unavailable(), boolean update = false) {
        return new CorpusRunner(corpus, [new StubCompiler(language)], new StubBinder('runtime', runtime),
                new StubCompileTimeBinder(compile), update)
    }

    private static byte[] malformedUtf8Json() {
        byte[] prefix = '{"data":{"value":"old"},"metadata":"'.getBytes(StandardCharsets.UTF_8)
        byte[] invalid = [(byte) 0xC3, (byte) 0x28] as byte[]
        byte[] suffix = '"}'.getBytes(StandardCharsets.UTF_8)
        byte[] result = new byte[prefix.length + invalid.length + suffix.length]
        System.arraycopy(prefix, 0, result, 0, prefix.length)
        System.arraycopy(invalid, 0, result, prefix.length, invalid.length)
        System.arraycopy(suffix, 0, result, prefix.length + invalid.length, suffix.length)
        return result
    }

    private static String nestedExecutionJson(int nestedArrays) {
        StringBuilder json = new StringBuilder('{"data":')
        for (int depth = 0; depth < nestedArrays; depth++) {
            json.append('[')
        }
        json.append('0')
        for (int depth = 0; depth < nestedArrays; depth++) {
            json.append(']')
        }
        json.append('}')
        return json.toString()
    }

    static class StubCompiler implements CaseCompiler {
        final Language language

        StubCompiler(Language language = Language.JAVA) {
            this.language = language
        }

        Language getLanguage() { language }

        CompiledCase compile(CorpusCase corpusCase, Path work) {
            return new CompiledCase(true, Files.createDirectories(work), [])
        }
    }

    static class StubBinder implements Binder {
        final String name
        final Verdict verdict

        StubBinder(String name, Verdict verdict) {
            this.name = name
            this.verdict = verdict
        }

        Verdict bind(BindRequest request) { verdict }
    }

    static class LanguageStubBinder implements Binder {
        final Map<Language, Verdict> verdicts

        LanguageStubBinder(Map<Language, Verdict> verdicts) {
            this.verdicts = verdicts
        }

        String getName() { 'runtime' }

        Verdict bind(BindRequest request) { verdicts.get(request.language) }
    }

    static class StubCompileTimeBinder implements CompileTimeBinder {
        final Verdict verdict

        StubCompileTimeBinder(Verdict verdict) {
            this.verdict = verdict
        }

        String getName() { 'compile-time (stub)' }

        Verdict bind(BindRequest request) { verdict }
    }

    /** no fragment: the run must pass; else it must fail with a message that contains it */
    private static boolean matches(String message, String fragment) {
        return fragment == null ? message == null : message?.contains(fragment)
    }

    private static String message(Closure<?> action) {
        try {
            action.call()
        } catch (AssertionError e) {
            return e.message
        }
        return null
    }

    private static boolean hasStagedGolden(Path directory) {
        if (!Files.isDirectory(directory)) {
            return false
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.anyMatch { Path file -> file.fileName.toString().startsWith('.corpus-golden-') }
        }
    }

    // ------------------------------------------------------------------------------------------------ cases are data

    void "a case directory is discovered without any change of the harness, in each language it has sources for"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'])
        Files.createDirectories(dir.resolve('b/c/groovy/example'))
        Files.writeString(dir.resolve('b/c/case.properties'), 'description=nested\n')
        Files.writeString(dir.resolve('b/c/schema.graphqls'), 'type Query { a: String }\n')
        Files.writeString(dir.resolve('b/c/groovy/example/C.groovy'), 'class C { }\n')
        Files.createDirectories(dir.resolve('b/c/expected'))
        Files.writeString(dir.resolve('b/c/expected/runtime.txt'), 'ok\n')

        when:
        Corpus corpus = new Corpus(root)

        then:
        corpus.problems == []
        corpus.cases*.name == ['a', 'b/c']
        corpus.units().collect { [it[0].toString(), ((Language) it[1]).dir] } == [['a', 'java'], ['b/c', 'groovy']]
    }

    void "a language directory of module directories is one compilation per module, in name order"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'], 'max-entries: 0\n', [
                'a/java/module-b-feature/example/B.java': 'package example; class B { }\n',
                'a/java/module-a-model/example/A.java'  : 'package example; class A { }\n',
        ])
        Files.delete(dir.resolve('a/java/example/A.java'))
        Files.delete(dir.resolve('a/java/example'))

        when:
        CorpusCase c = new Corpus(root).byName('a')

        then:
        c.problems == []
        c.units(Language.JAVA)*.name == ['module-a-model', 'module-b-feature']
        c.units(Language.JAVA).collect { it.sources*.fileName*.toString() } == [['A.java'], ['B.java']]
        c.sources(Language.JAVA)*.fileName*.toString() == ['A.java', 'B.java']
    }

    void "a language directory that mixes packages and module directories, or has an empty module, is a problem"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'], 'max-entries: 0\n', [
                'a/java/module-a/example/B.java': 'package example; class B { }\n',
                'a/java/module-empty/readme.txt': 'nothing\n',
        ])

        when:
        CorpusCase c = new Corpus(root).byName('a')

        then:
        c.problems.any { it.contains('java/example sits next to the module-* directories') }
        c.problems.any { it.contains('java/module-empty/ has no .java source') }
        c.units(Language.JAVA)*.name == ['module-a', 'module-empty']
    }

    void "the properties of a case: tags, environments and the runtime configuration"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'])
        Files.writeString(dir.resolve('a/case.properties'),
                'description=a\ntags=lang:all, kotlin:pr\nenvironments=test, other\nconfig.micronaut.graphql.tools.strict=false\n')

        when:
        CorpusCase c = new Corpus(root).byName('a')

        then:
        c.tags == ['lang:all', 'kotlin:pr']
        c.environments == ['test', 'other']
        c.config == ['micronaut.graphql.tools.strict': 'false']
    }

    // ------------------------------------------------------------------------------------------------ the verdict assertions

    void "a bound case passes and a failing case reports the missing and the unexpected findings"() {
        given:
        Path root = corpus(['runtime.txt': expected])
        CorpusCase c = new Corpus(root).byName('a')

        expect:
        matches(message { runner(root, actual).run(c, Language.JAVA) }, fragment)

        where:
        expected                                                         | actual                        | fragment
        'ok\n'                                                           | Verdict.bound()               | null
        'field-not-bound Query.missing schema.graphqls:3:3\n'    | Verdict.failed([MISSING])     | null
        'ok\n'                                                           | Verdict.failed([MISSING])     | '+ actual:   field-not-bound Query.missing schema.graphqls:3:3'
        'field-not-bound Query.missing schema.graphqls:3:3\n'    | Verdict.bound()               | '- expected: field-not-bound Query.missing schema.graphqls:3:3'
        'field-not-bound Query.missing schema.graphqls:4:3\n'    | Verdict.failed([MISSING])     | '- expected: field-not-bound Query.missing schema.graphqls:4:3'
    }

    void "the binding manifest of a bound startup is compared where one is recorded"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'manifest.txt': 'Query.a: String -> root\n'])
        CorpusCase c = new Corpus(root).byName('a')

        expect:
        message { runner(root, Verdict.bound('Query.a: String -> root\n')).run(c, Language.JAVA) } == null
        message { runner(root, Verdict.bound('Query.a: String -> property\n')).run(c, Language.JAVA) }
                .contains('the binding manifest differs from expected/manifest.txt')
        message { runner(root, Verdict.bound()).run(c, Language.JAVA) }.contains('the case does not record a manifest')
    }

    void "an execution result is compared as a JSON object"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"book":{"id":1,"title":"Parcel","rating":1.5,"tags":["fragile","sealed"]}}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ book { title id rating tags } }\n'])
        CorpusCase c = new Corpus(root).byName('a')
        Verdict matching = Verdict.bound(null, null, [data: [book: [title: 'Parcel', id: 1, rating: 1.5d, tags: ['fragile', 'sealed']]]])
        Verdict mismatching = Verdict.bound(null, null, [data: [book: [title: 'Other', id: 1, rating: 1.5d, tags: ['fragile', 'sealed']]]])
        Verdict reordered = Verdict.bound(null, null, [data: [book: [title: 'Parcel', id: 1, rating: 1.5d, tags: ['sealed', 'fragile']]]])

        expect:
        new Corpus(root).problems == []
        message { runner(root, matching).run(c, Language.JAVA) } == null
        message { runner(root, mismatching).run(c, Language.JAVA) }
                .contains('GraphQL execution result differs from expected/execution.json')
        message { runner(root, reordered).run(c, Language.JAVA) }
                .contains('GraphQL execution result differs from expected/execution.json')
    }

    void "an unserializable actual execution result becomes a case-labeled corpus mismatch"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"ready"}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        Corpus corpus = new Corpus(root)
        CorpusCase c = corpus.byName('a')
        Verdict nonFinite = Verdict.bound(null, null, [data: [value: Double.NaN]])
        Verdict finiteMismatch = Verdict.bound(null, null, [data: [value: 'other']])
        String invalidFailure
        String finiteFailure

        when:
        invalidFailure = message { runner(corpus, Language.JAVA, nonFinite).run(c, Language.JAVA) }

        then:
        invalidFailure.contains('a [java]:')
        invalidFailure.contains('GraphQL execution result differs from expected/execution.json')
        invalidFailure.contains('actual:   (not valid JSON:')

        when:
        finiteFailure = message { runner(corpus, Language.JAVA, finiteMismatch).run(c, Language.JAVA) }

        then:
        finiteFailure.contains('a [java]:')
        finiteFailure.contains('actual:   {"data":{"value":"other"}}')
    }

    void "update mode writes the execution result to its expected JSON file"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        CorpusCase c = new Corpus(root).byName('a')
        Verdict actual = Verdict.bound(null, null, [data: [value: 'new']])

        when:
        runner(root, actual, Verdict.unavailable(), true).run(c, Language.JAVA)

        then:
        new groovy.json.JsonSlurper().parseText(Files.readString(dir.resolve('a/expected/execution.json'))) == [data: [value: 'new']]
    }

    void "golden updates replace hard-linked files when their planned texts differ"() {
        given:
        if (!Files.getFileStore(dir).supportsFileAttributeView('posix')) {
            return
        }
        Path root = corpus(['runtime.txt': 'ok\n', 'compile.txt': 'ok\n'])
        Path runtimePath = dir.resolve('a/expected/runtime.txt')
        Path compilePath = dir.resolve('a/expected/compile.txt')
        Files.delete(compilePath)
        Files.createLink(compilePath, runtimePath)
        Set<PosixFilePermission> originalPermissions = PosixFilePermissions.fromString('rw-r-----')
        Files.setPosixFilePermissions(runtimePath, originalPermissions)
        CorpusCase c = new Corpus(root).byName('a')
        Verdict runtime = Verdict.failed([MISSING, UNBOUND])
        Verdict compile = Verdict.failed([UNBOUND])
        String runtimeText = runtime.lines().join('\n') + '\n'
        boolean linkedBefore = Files.isSameFile(runtimePath, compilePath)

        when:
        runner(root, runtime, compile, true).run(c, Language.JAVA)

        then:
        linkedBefore
        Files.readString(runtimePath) == runtimeText
        Files.readString(compilePath) == UNBOUND.line() + '\n'
        !Files.isSameFile(runtimePath, compilePath)
        Files.getPosixFilePermissions(runtimePath) == originalPermissions
        Files.getPosixFilePermissions(compilePath) == originalPermissions
    }

    void "new golden files use ordinary creation permissions"() {
        given:
        if (!Files.getFileStore(dir).supportsFileAttributeView('posix')) {
            return
        }
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', [
                'a/execution.graphql'                 : '{ value }\n',
                'a/kotlin/example/Resolver.kt'        : 'package example\nclass Resolver\n',
        ])
        Corpus corpus = new Corpus(root)
        CorpusRunner kotlinRunner = new CorpusRunner(corpus, [new StubCompiler(Language.KOTLIN)],
                new StubBinder('runtime', Verdict.bound(null, null, [data: [value: 'new']])),
                new StubCompileTimeBinder(Verdict.unavailable()), true)
        Path golden = dir.resolve('a/expected/kotlin/execution.json')
        Set<PosixFilePermission> ordinaryPermissions

        when:
        kotlinRunner.run(corpus.byName('a'), Language.KOTLIN)
        Path permissionProbe = Files.createTempFile(golden.parent, '.ordinary-mode-', '.tmp')
        Files.delete(permissionProbe)
        Files.createFile(permissionProbe)
        try {
            ordinaryPermissions = Files.getPosixFilePermissions(permissionProbe)
        } finally {
            Files.deleteIfExists(permissionProbe)
        }

        then:
        Files.getPosixFilePermissions(golden) == ordinaryPermissions
    }

    void "update preflights an unwritable planned parent before replacing any golden"() {
        given:
        if (!Files.getFileStore(dir).supportsFileAttributeView('posix')) {
            return
        }
        Path root = corpus(['runtime.txt': UNBOUND.line() + '\n', 'compile.txt': MISSING.line() + '\n'],
                'max-entries: 0\n', [
                'a/expected/java/compile.txt'   : UNBOUND.line() + '\n',
                'corpus-language-differences.txt': 'max-entries: 1\na java compile.txt distinct result\n',
        ])
        Path expected = dir.resolve('a/expected')
        Path javaExpected = expected.resolve('java')
        Set<PosixFilePermission> originalPermissions = Files.getPosixFilePermissions(javaExpected)
        Set<PosixFilePermission> blockedPermissions = PosixFilePermissions.fromString('r-xr-xr-x')
        boolean permissionsChanged = false
        Throwable failure = null
        Files.setPosixFilePermissions(javaExpected, blockedPermissions)
        if (Files.isWritable(javaExpected)) {
            Files.setPosixFilePermissions(javaExpected, originalPermissions)
            return
        }
        permissionsChanged = true
        Corpus observed = new Corpus(root)
        CorpusCase c = observed.byName('a')

        when:
        try {
            runner(observed, Language.JAVA, Verdict.bound(), Verdict.bound(), true).run(c, Language.JAVA)
        } catch (Throwable error) {
            failure = error
        }

        then:
        failure instanceof AssertionError
        failure.message.contains('cannot update expected/java/compile.txt because')
        failure.message.contains('not writable')
        Files.readString(expected.resolve('runtime.txt')) == UNBOUND.line() + '\n'
        Files.readString(expected.resolve('compile.txt')) == MISSING.line() + '\n'
        Files.readString(javaExpected.resolve('compile.txt')) == UNBOUND.line() + '\n'
        !hasStagedGolden(expected)
        !hasStagedGolden(javaExpected)

        cleanup:
        if (permissionsChanged && Files.exists(javaExpected)) {
            Files.setPosixFilePermissions(javaExpected, originalPermissions)
        }
    }

    void "update does not preflight pruning a language directory that a planned write keeps nonempty"() {
        given:
        if (!Files.getFileStore(dir).supportsFileAttributeView('posix')) {
            return
        }
        Path root = corpus(['runtime.txt': 'ok\n', 'compile.txt': 'ok\n'], 'max-entries: 0\n', [
                'a/groovy/example/G.groovy'      : 'class G { }\n',
                'a/expected/groovy/runtime.txt'  : UNBOUND.line() + '\n',
                'a/expected/groovy/compile.txt'  : UNBOUND.line() + '\n',
                'corpus-language-differences.txt': 'max-entries: 2\na groovy compile.txt language-specific compile expectation\na groovy runtime.txt language-specific runtime expectation\n',
        ])
        Path expected = dir.resolve('a/expected')
        Path groovyExpected = expected.resolve('groovy')
        Set<PosixFilePermission> originalPermissions = Files.getPosixFilePermissions(expected)
        Set<PosixFilePermission> readOnlyPermissions = PosixFilePermissions.fromString('r-xr-xr-x')
        boolean permissionsChanged = false
        Files.setPosixFilePermissions(expected, readOnlyPermissions)
        if (Files.isWritable(expected)) {
            Files.setPosixFilePermissions(expected, originalPermissions)
            return
        }
        permissionsChanged = true
        Corpus observed = new Corpus(root)
        CorpusCase c = observed.byName('a')

        when:
        runner(observed, Language.GROOVY, Verdict.failed([MISSING]), Verdict.bound(), true).run(c, Language.GROOVY)

        then:
        Files.readString(groovyExpected.resolve('runtime.txt')) == MISSING.line() + '\n'
        !Files.exists(groovyExpected.resolve('compile.txt'))
        Files.exists(expected.resolve('compile.txt'))

        cleanup:
        if (permissionsChanged && Files.exists(expected)) {
            Files.setPosixFilePermissions(expected, originalPermissions)
        }
    }

    void "update rejects a symlinked case group before writing outside its corpus root"() {
        given:
        Path root = dir.resolve('configured-corpus/root')
        Files.createDirectories(root)
        Files.writeString(root.resolve(Corpus.DIVERGENCES), 'max-entries: 0\n')
        Files.writeString(root.resolve(SoundnessExceptions.FILE), 'max-entries: 0\n')
        Files.writeString(root.resolve(LanguageDifferences.FILE), 'max-entries: 0\n')
        Files.writeString(root.resolve(MutationGaps.FILE), 'max-entries: 0\n')
        Path outsideGroup = outsideDir.resolve('linked-group')
        Path outsideCase = outsideGroup.resolve('a')
        Files.createDirectories(outsideCase.resolve('java/example'))
        Files.createDirectories(outsideCase.resolve('expected'))
        Files.writeString(outsideCase.resolve('case.properties'), 'description=linked case\ntags=area:test\n')
        Files.writeString(outsideCase.resolve('schema.graphqls'), 'type Query { a: String }\n')
        Files.writeString(outsideCase.resolve('java/example/A.java'), 'package example; class A { }\n')
        Path outsideGolden = outsideCase.resolve('expected/runtime.txt')
        Files.writeString(outsideGolden, UNBOUND.line() + '\n')
        Files.createSymbolicLink(root.resolve('linked-group'), outsideGroup)
        Corpus observed = new Corpus(root)
        CorpusCase c = observed.byName('linked-group/a')

        when:
        String failure = message { runner(observed, Language.JAVA, Verdict.bound(), Verdict.unavailable(), true)
                .run(c, Language.JAVA) }

        then:
        failure.contains('case path linked-group is a symbolic link')
        Files.readString(outsideGolden) == UNBOUND.line() + '\n'
    }

    void "update rejects a symlinked case below a corpus root with a symlinked parent traversal"() {
        given:
        Path configuredParent = dir.resolve('configured')
        Files.createDirectories(configuredParent)
        Path jumpTarget = outsideDir.resolve('deeper')
        Files.createDirectories(jumpTarget)
        Files.createSymbolicLink(configuredParent.resolve('jump'), jumpTarget)
        Path root = configuredParent.resolve('jump/../corpus')
        Path effectiveRoot = outsideDir.resolve('corpus')
        Files.createDirectories(effectiveRoot)
        Files.writeString(effectiveRoot.resolve(Corpus.DIVERGENCES), 'max-entries: 0\n')
        Files.writeString(effectiveRoot.resolve(SoundnessExceptions.FILE), 'max-entries: 0\n')
        Files.writeString(effectiveRoot.resolve(LanguageDifferences.FILE), 'max-entries: 0\n')
        Files.writeString(effectiveRoot.resolve(MutationGaps.FILE), 'max-entries: 0\n')
        Path outsideGroup = outsideDir.resolve('linked-group')
        Path outsideCase = outsideGroup.resolve('a')
        Files.createDirectories(outsideCase.resolve('java/example'))
        Files.createDirectories(outsideCase.resolve('expected'))
        Files.writeString(outsideCase.resolve('case.properties'), 'description=linked case\ntags=area:test\n')
        Files.writeString(outsideCase.resolve('schema.graphqls'), 'type Query { a: String }\n')
        Files.writeString(outsideCase.resolve('java/example/A.java'), 'package example; class A { }\n')
        Path outsideGolden = outsideCase.resolve('expected/runtime.txt')
        Files.writeString(outsideGolden, UNBOUND.line() + '\n')
        Files.createSymbolicLink(effectiveRoot.resolve('linked-group'), outsideGroup)
        Corpus observed = new Corpus(root)
        CorpusCase c = observed.byName('linked-group/a')

        when:
        String failure = message { runner(observed, Language.JAVA, Verdict.bound(), Verdict.unavailable(), true)
                .run(c, Language.JAVA) }

        then:
        observed.root == effectiveRoot.toRealPath()
        failure.contains('case path linked-group is a symbolic link')
        Files.readString(outsideGolden) == UNBOUND.line() + '\n'
    }

    void "update mode rejects an execution result whose JSON keys collide after serialization before writing any golden"() {
        given:
        Path root = corpus(['runtime.txt': UNBOUND.line() + '\n', 'compile.txt': UNBOUND.line() + '\n',
                            'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        CorpusCase c = new Corpus(root).byName('a')
        Map<Object, Object> collidingKeys = new LinkedHashMap<>()
        collidingKeys.put(1, 'number key')
        collidingKeys.put('1', 'string key')
        Verdict actual = Verdict.bound(null, null, [data: [value: collidingKeys]])

        when:
        String failure = message { runner(root, actual, Verdict.unavailable(), true).run(c, Language.JAVA) }

        then:
        failure.contains('cannot update expected/execution.json because the generated result is not valid JSON')
        Files.readString(dir.resolve('a/expected/runtime.txt')) == UNBOUND.line() + '\n'
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"old"}}\n'
        new Corpus(root).problems == []
    }

    void "update mode rejects a non-finite execution result before writing any golden"() {
        given:
        Path root = corpus(['runtime.txt': UNBOUND.line() + '\n', 'compile.txt': UNBOUND.line() + '\n',
                            'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        CorpusCase c = new Corpus(root).byName('a')
        Verdict actual = Verdict.bound(null, null, [data: [value: Double.NaN]])

        when:
        String failure = message { runner(root, actual, Verdict.unavailable(), true).run(c, Language.JAVA) }

        then:
        failure.contains('cannot update expected/execution.json because the generated result is not valid JSON')
        Files.readString(dir.resolve('a/expected/runtime.txt')) == UNBOUND.line() + '\n'
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"old"}}\n'
        new Corpus(root).problems == []
    }

    void "update mode rejects a cyclic execution result before writing any golden"() {
        given:
        Path root = corpus(['runtime.txt': UNBOUND.line() + '\n', 'compile.txt': UNBOUND.line() + '\n',
                            'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        CorpusCase c = new Corpus(root).byName('a')
        Map<Object, Object> cyclic = new LinkedHashMap<>()
        cyclic.put('self', cyclic)
        Verdict actual = Verdict.bound(null, null, [data: [value: cyclic]])

        when:
        String failure = message { runner(root, actual, Verdict.unavailable(), true).run(c, Language.JAVA) }

        then:
        failure.contains('cannot update expected/execution.json because the generated result is not valid JSON')
        failure.contains('cyclic or excessively nested value')
        Files.readString(dir.resolve('a/expected/runtime.txt')) == UNBOUND.line() + '\n'
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"old"}}\n'
        new Corpus(root).problems == []
    }

    void "comparison reports a cyclic execution result as invalid JSON"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        CorpusCase c = new Corpus(root).byName('a')
        Map<Object, Object> cyclic = new LinkedHashMap<>()
        cyclic.put('self', cyclic)
        Verdict actual = Verdict.bound(null, null, [data: [value: cyclic]])

        when:
        String failure = message { runner(root, actual).run(c, Language.JAVA) }

        then:
        failure.contains('a [java]')
        failure.contains('differs from expected/execution.json')
        failure.contains('not valid JSON: could not serialize result as JSON: cyclic or excessively nested value')
        Files.readString(dir.resolve('a/expected/runtime.txt')) == 'ok\n'
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"old"}}\n'
    }

    void "update mode rejects a deeply nested execution result before writing any golden"() {
        given:
        Path root = corpus(['runtime.txt': UNBOUND.line() + '\n', 'compile.txt': UNBOUND.line() + '\n',
                            'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        CorpusCase c = new Corpus(root).byName('a')
        Object nested = 'leaf'
        for (int depth = 0; depth < 10000; depth++) {
            nested = [value: nested]
        }
        Verdict actual = Verdict.bound(null, null, [data: [value: nested]])

        when:
        String failure = message { runner(root, actual, Verdict.unavailable(), true).run(c, Language.JAVA) }

        then:
        failure.contains('cannot update expected/execution.json because the generated result is not valid JSON')
        failure.contains('cyclic or excessively nested value')
        Files.readString(dir.resolve('a/expected/runtime.txt')) == UNBOUND.line() + '\n'
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"old"}}\n'
        new Corpus(root).problems == []
    }

    void "update mode accepts a shared nested value used more than once"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        CorpusCase c = new Corpus(root).byName('a')
        Map<String, Object> shared = [value: 'reused']
        Verdict actual = Verdict.bound(null, null, [data: [left: shared, right: shared]])

        when:
        runner(root, actual, Verdict.unavailable(), true).run(c, Language.JAVA)

        then:
        new groovy.json.JsonSlurper().parseText(Files.readString(dir.resolve('a/expected/execution.json'))) ==
                [data: [left: [value: 'reused'], right: [value: 'reused']]]
        new Corpus(root).problems == []
    }

    void "update mode preflights the shared execution destination before writing other goldens"() {
        given:
        String previousRuntime = MISSING.line() + '\n'
        String previousCompile = UNBOUND.line() + '\n'
        Path root = corpus(['runtime.txt': previousRuntime, 'compile.txt': previousCompile,
                            'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        Path destination = dir.resolve('a/expected/execution.json')
        Files.delete(destination)
        Files.createDirectory(destination)
        Path sentinel = destination.resolve('sentinel.txt')
        Files.writeString(sentinel, 'keep this file\n')
        Corpus observed = new Corpus(root)
        CorpusCase c = observed.byName('a')
        Verdict actual = Verdict.bound(null, null, [data: [value: 'new']])
        Throwable failure = null

        when:
        try {
            runner(observed, Language.JAVA, actual, Verdict.bound(), true).run(c, Language.JAVA)
        } catch (Throwable error) {
            failure = error
        }

        then:
        Files.readString(dir.resolve('a/expected/runtime.txt')) == previousRuntime
        Files.readString(dir.resolve('a/expected/compile.txt')) == previousCompile
        Files.readString(sentinel) == 'keep this file\n'
        failure instanceof AssertionError
        failure.message.contains('expected/execution.json')
        failure.message.contains('directory')
    }

    void "update mode preflights inherited execution preservation before writing other goldens"() {
        given:
        String previousRuntime = MISSING.line() + '\n'
        String previousCompile = UNBOUND.line() + '\n'
        String previousExecution = '{"data":{"value":"old"}}\n'
        Path root = corpus(['runtime.txt': previousRuntime, 'compile.txt': previousCompile,
                            'execution.json': previousExecution],
                'max-entries: 0\n', [
                'a/execution.graphql'     : '{ value }\n',
                'a/kotlin/example/Resolver.kt': 'package example\nclass Resolver\n',
        ])
        Path destination = dir.resolve('a/expected/kotlin/execution.json')
        Files.createDirectories(destination)
        Path sentinel = destination.resolve('sentinel.txt')
        Files.writeString(sentinel, 'keep this file\n')
        Corpus observed = new Corpus(root)
        CorpusCase c = observed.byName('a')
        Verdict actual = Verdict.bound(null, null, [data: [value: 'new']])
        Throwable failure = null

        when:
        try {
            runner(observed, Language.JAVA, actual, Verdict.bound(), true).run(c, Language.JAVA)
        } catch (Throwable error) {
            failure = error
        }

        then:
        Files.readString(dir.resolve('a/expected/runtime.txt')) == previousRuntime
        Files.readString(dir.resolve('a/expected/compile.txt')) == previousCompile
        Files.readString(dir.resolve('a/expected/execution.json')) == previousExecution
        Files.readString(sentinel) == 'keep this file\n'
        failure instanceof AssertionError
        failure.message.contains('expected/kotlin/execution.json')
        failure.message.contains('directory')
    }

    void "update mode preflights the compile destination before writing runtime and execution goldens"() {
        given:
        String previousRuntime = MISSING.line() + '\n'
        String previousExecution = '{"data":{"value":"old"}}\n'
        Path root = corpus(['runtime.txt': previousRuntime, 'execution.json': previousExecution],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        Path destination = dir.resolve('a/expected/compile.txt')
        Files.createDirectory(destination)
        Path sentinel = destination.resolve('sentinel.txt')
        Files.writeString(sentinel, 'keep this file\n')
        Corpus observed = new Corpus(root)
        CorpusCase c = observed.byName('a')
        Verdict actual = Verdict.bound(null, null, [data: [value: 'new']])
        Throwable failure = null

        when:
        try {
            runner(observed, Language.JAVA, actual, Verdict.bound(), true).run(c, Language.JAVA)
        } catch (Throwable error) {
            failure = error
        }

        then:
        Files.readString(dir.resolve('a/expected/runtime.txt')) == previousRuntime
        Files.readString(dir.resolve('a/expected/execution.json')) == previousExecution
        Files.readString(sentinel) == 'keep this file\n'
        failure instanceof AssertionError
        failure.message.contains('expected/compile.txt')
        failure.message.contains('directory')
    }

    void "update mode preflights a failed-manifest override deletion before copying or deleting goldens"() {
        given:
        String previousRuntime = 'ok\n'
        String previousManifest = 'Query.value: String -> root\n'
        Path root = corpus(['runtime.txt': previousRuntime, 'manifest.txt': previousManifest],
                'max-entries: 0\n', ['a/groovy/example/Resolver.groovy': 'package example\nclass Resolver { }\n'])
        Path destination = dir.resolve('a/expected/java/manifest.txt')
        Files.createDirectories(destination)
        Corpus observed = new Corpus(root)
        CorpusCase c = observed.byName('a')
        Verdict actual = Verdict.failed([MISSING])
        Throwable failure = null

        when:
        try {
            runner(observed, Language.JAVA, actual, Verdict.unavailable(), true).run(c, Language.JAVA)
        } catch (Throwable error) {
            failure = error
        }

        then:
        Files.readString(dir.resolve('a/expected/runtime.txt')) == previousRuntime
        Files.readString(dir.resolve('a/expected/manifest.txt')) == previousManifest
        Files.isDirectory(destination)
        !Files.exists(dir.resolve('a/expected/groovy/manifest.txt'))
        failure instanceof AssertionError
        failure.message.contains('expected/java/manifest.txt')
        failure.message.contains('directory')
    }

    void "update mode leaves an unused malformed language destination alone"() {
        given:
        String previousExecution = '{"data":{"value":"old"}}\n'
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': previousExecution],
                'max-entries: 0\n', [
                'a/execution.graphql': '{ value }\n',
                'a/kotlin/example/Resolver.kt': 'package example\nclass Resolver\n',
        ])
        Path unusedDestination = dir.resolve('a/expected/kotlin/execution.json')
        Files.createDirectories(unusedDestination)
        Path sentinel = unusedDestination.resolve('sentinel.txt')
        Files.writeString(sentinel, 'leave unused destination alone\n')
        Corpus observed = new Corpus(root)
        CorpusCase c = observed.byName('a')
        Verdict actual = Verdict.bound(null, null, [data: [value: 'old']])

        when:
        runner(observed, Language.JAVA, actual, Verdict.unavailable(), true).run(c, Language.JAVA)

        then:
        Files.readString(dir.resolve('a/expected/runtime.txt')) == 'ok\n'
        Files.readString(dir.resolve('a/expected/execution.json')) == previousExecution
        Files.readString(sentinel) == 'leave unused destination alone\n'
    }

    void "update mode rejects symlinked golden destinations without following them"() {
        given:
        String previousCompile = UNBOUND.line() + '\n'
        Path root = corpus(['runtime.txt': 'ok\n', 'compile.txt': previousCompile])
        Path runtime = dir.resolve('a/expected/runtime.txt')
        Path compile = dir.resolve('a/expected/compile.txt')
        Files.delete(runtime)
        Files.createSymbolicLink(runtime, compile)
        Path linkedOverrides = dir.resolve('a/expected/java')
        Path targetOverrides = dir.resolve('unrelated-overrides')
        Files.createDirectory(targetOverrides)
        Files.createSymbolicLink(linkedOverrides, targetOverrides)
        Corpus observed = new Corpus(root)
        CorpusCase c = observed.byName('a')
        Throwable failure = null

        when:
        try {
            runner(observed, Language.JAVA, Verdict.failed([MISSING]), Verdict.unavailable(), true).run(c, Language.JAVA)
        } catch (Throwable error) {
            failure = error
        }

        then:
        Files.readString(compile) == previousCompile
        Files.isSymbolicLink(runtime)
        Files.isSymbolicLink(linkedOverrides)
        observed.problems.any { it.contains('expected/java') && it.contains('directory') }
        failure instanceof AssertionError
        failure.message.contains('expected/runtime.txt')
        failure.message.contains('symbolic link')
    }

    void "corpus update reports and repairs invalid UTF-8 in the shared execution result"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"old"},"metadata":"broken"}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        Path golden = dir.resolve('a/expected/execution.json')
        Files.write(golden, malformedUtf8Json())
        Corpus observed = null
        Verdict actual = Verdict.bound(null, null, [data: [value: 'repaired']])

        when:
        observed = new Corpus(root)

        then:
        observed.problems.any { it.contains('expected/execution.json: is not valid UTF-8') }

        when:
        runner(observed, Language.JAVA, actual, Verdict.unavailable(), true).run(observed.byName('a'), Language.JAVA)

        then:
        Files.readString(golden, StandardCharsets.UTF_8) == '{"data":{"value":"repaired"}}\n'
        new Corpus(root).problems == []
    }

    void "a refreshed shared result preserves a malformed language override until that language is updated"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', [
                'a/execution.graphql'                  : '{ value }\n',
                'a/groovy/example/Resolver.groovy'     : 'package example\nclass Resolver { }\n',
                'a/expected/java/execution.json'       : 'placeholder\n',
                'corpus-language-differences.txt': 'max-entries: 1\na java execution.json malformed prior result\n',
        ])
        Path javaGolden = dir.resolve('a/expected/java/execution.json')
        byte[] malformed = malformedUtf8Json()
        Files.write(javaGolden, malformed)
        Corpus observed
        Verdict groovyResult = Verdict.bound(null, null, [data: [value: 'groovy']])
        Verdict javaResult = Verdict.bound(null, null, [data: [value: 'java']])

        when:
        observed = new Corpus(root)

        then:
        observed.problems.any { it.contains('expected/java/execution.json: is not valid UTF-8') }

        when:
        runner(observed, Language.GROOVY, groovyResult, Verdict.unavailable(), true)
                .run(observed.byName('a'), Language.GROOVY)

        then:
        Files.readString(dir.resolve('a/expected/execution.json'), StandardCharsets.UTF_8) == '{"data":{"value":"groovy"}}\n'
        Files.readAllBytes(javaGolden).toList() == malformed.toList()
        new Corpus(root).problems.any { it.contains('expected/java/execution.json: is not valid UTF-8') }

        when:
        Corpus afterGroovyUpdate = new Corpus(root)
        runner(afterGroovyUpdate, Language.JAVA, javaResult, Verdict.unavailable(), true)
                .run(afterGroovyUpdate.byName('a'), Language.JAVA)

        then:
        Files.readString(javaGolden, StandardCharsets.UTF_8) == '{"data":{"value":"java"}}\n'
        new Corpus(root).problems == []
    }

    void "update mode repairs a malformed first-language execution override"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', [
                'a/execution.graphql'             : '{ value }\n',
                'a/expected/java/execution.json'  : '{ broken',
                'corpus-language-differences.txt': 'max-entries: 1\na java execution.json repaired result\n',
        ])
        CorpusCase c = new Corpus(root).byName('a')
        Verdict actual = Verdict.bound(null, null, [data: [value: 'new']])

        when:
        runner(root, actual, Verdict.unavailable(), true).run(c, Language.JAVA)

        then:
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"old"}}\n'
        new groovy.json.JsonSlurper().parseText(Files.readString(dir.resolve('a/expected/java/execution.json'))) == [data: [value: 'new']]
        new Corpus(root).problems == []
    }

    void "update mode keeps a documented first-language override while its result still differs"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"shared"}}\n'],
                'max-entries: 0\n', [
                'a/execution.graphql'             : '{ value }\n',
                'a/expected/java/execution.json'  : '{"data":{"value":"java"}}\n',
                'corpus-language-differences.txt': 'max-entries: 1\na java execution.json distinct result\n',
        ])
        CorpusCase c = new Corpus(root).byName('a')

        when:
        runner(root, Verdict.bound(null, null, [data: [value: 'java']]), Verdict.unavailable(), true).run(c, Language.JAVA)

        then:
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"shared"}}\n'
        Files.readString(dir.resolve('a/expected/java/execution.json')) == '{"data":{"value":"java"}}\n'
        new Corpus(root).problems == []
    }

    void "update keeps all-language execution overrides when no valid base is recorded"() {
        given:
        Map<String, String> expected = ['runtime.txt': 'ok\n']
        if (baseResult != null) {
            expected.put('execution.json', baseResult)
        }
        Path root = corpus(expected, 'max-entries: 0\n', [
                'a/execution.graphql'                 : '{ value }\n',
                'a/groovy/example/Resolver.groovy'   : 'class Resolver { }\n',
                'a/kotlin/example/Resolver.kt'        : 'package example\nclass Resolver\n',
                'a/expected/java/execution.json'     : '{"data":{"value":"java"}}\n',
                'a/expected/groovy/execution.json'   : '{"data":{"value":"groovy"}}\n',
                'a/expected/kotlin/execution.json'  : '{"data":{"value":"kotlin"}}\n',
                'corpus-language-differences.txt'   : 'max-entries: 3\na java execution.json java result\na groovy execution.json groovy result\na kotlin execution.json kotlin result\n',
        ])
        CorpusCase c = new Corpus(root).byName('a')

        when:
        runner(root, Verdict.bound(null, null, [data: [value: 'java']]), Verdict.unavailable(), true).run(c, Language.JAVA)

        then:
        !Files.exists(dir.resolve('a/expected/execution.json'))
        new groovy.json.JsonSlurper().parseText(Files.readString(dir.resolve('a/expected/java/execution.json'))) == [data: [value: 'java']]
        new groovy.json.JsonSlurper().parseText(Files.readString(dir.resolve('a/expected/groovy/execution.json'))) == [data: [value: 'groovy']]
        new groovy.json.JsonSlurper().parseText(Files.readString(dir.resolve('a/expected/kotlin/execution.json'))) == [data: [value: 'kotlin']]
        new Corpus(root).problems == []

        where:
        baseResult << [null, '{ broken']
    }

    void "a language override leaves a malformed shared result for its inheritor to repair"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{ broken'],
                'max-entries: 0\n', [
                'a/execution.graphql'            : '{ value }\n',
                'a/kotlin/example/Resolver.kt'   : 'package example\nclass Resolver\n',
                'a/expected/java/execution.json': '{"data":{"value":"java"}}\n',
                'corpus-language-differences.txt': 'max-entries: 1\na java execution.json distinct result\n',
        ])
        Map<Language, Verdict> outcomes = [
                (Language.JAVA)  : Verdict.bound(null, null, [data: [value: 'java']]),
                (Language.KOTLIN): Verdict.bound(null, null, [data: [value: 'kotlin']]),
        ]
        Corpus javaCorpus = new Corpus(root)
        CorpusRunner javaRunner = new CorpusRunner(javaCorpus, [new StubCompiler(Language.JAVA)],
                new LanguageStubBinder(outcomes), new StubCompileTimeBinder(Verdict.unavailable()), true)
        String sharedBeforeKotlin

        when:
        javaRunner.run(javaCorpus.byName('a'), Language.JAVA)
        sharedBeforeKotlin = Files.readString(dir.resolve('a/expected/execution.json'))
        Corpus kotlinCorpus = new Corpus(root)
        CorpusRunner kotlinRunner = new CorpusRunner(kotlinCorpus, [new StubCompiler(Language.KOTLIN)],
                new LanguageStubBinder(outcomes), new StubCompileTimeBinder(Verdict.unavailable()), true)
        kotlinRunner.run(kotlinCorpus.byName('a'), Language.KOTLIN)

        then:
        sharedBeforeKotlin == '{ broken'
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"kotlin"}}\n'
        Files.readString(dir.resolve('a/expected/java/execution.json')) == '{"data":{"value":"java"}}\n'
        new Corpus(root).problems == []
    }

    void "the first language inheriting the base refreshes it without adding equivalent overrides"() {
        given:
        String oldBase = '{"data":{"value":"shared"}}\n'
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': oldBase],
                'max-entries: 0\n', [
                'a/execution.graphql'             : '{ value }\n',
                'a/expected/java/execution.json'  : '{"data":{"value":"java"}}\n',
                'a/groovy/example/Resolver.groovy': 'class Resolver { }\n',
                'a/kotlin/example/Resolver.kt'   : 'package example\nclass Resolver\n',
                'corpus-language-differences.txt': 'max-entries: 1\na java execution.json distinct result\n',
        ])
        Corpus corpus = new Corpus(root)
        CorpusCase c = corpus.byName('a')
        Map<Language, Verdict> outcomes = [
                (Language.JAVA)  : Verdict.bound(null, null, [data: [value: 'java']]),
                (Language.GROOVY): Verdict.bound(null, null, [data: [value: 'current']]),
                (Language.KOTLIN): Verdict.bound(null, null, [data: [value: 'current']]),
        ]
        CorpusRunner jvmRunner = new CorpusRunner(corpus, [new StubCompiler(Language.JAVA), new StubCompiler(Language.GROOVY)],
                new LanguageStubBinder(outcomes), new StubCompileTimeBinder(Verdict.unavailable()), true)
        String kotlinGoldenBeforeRun

        when:
        jvmRunner.run(c, Language.JAVA)
        jvmRunner.run(c, Language.GROOVY)
        kotlinGoldenBeforeRun = Files.readString(dir.resolve('a/expected/kotlin/execution.json'))
        Corpus kotlinCorpus = new Corpus(root)
        CorpusRunner kotlinRunner = new CorpusRunner(kotlinCorpus, [new StubCompiler(Language.KOTLIN)],
                new LanguageStubBinder(outcomes), new StubCompileTimeBinder(Verdict.unavailable()), true)
        kotlinRunner.run(kotlinCorpus.byName('a'), Language.KOTLIN)

        then:
        kotlinGoldenBeforeRun == oldBase
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"current"}}\n'
        Files.readString(dir.resolve('a/expected/java/execution.json')) == '{"data":{"value":"java"}}\n'
        !Files.exists(dir.resolve('a/expected/groovy/execution.json'))
        !Files.exists(dir.resolve('a/expected/kotlin/execution.json'))
        new Corpus(root).problems == []
    }

    void "update mode repairs a missing or malformed execution result from the query"() {
        given:
        Map<String, String> more = ['a/execution.graphql': '{ value }\n']
        if (previous != null) {
            more.put('a/expected/execution.json', previous)
        }
        more.put('a/kotlin/example/Resolver.kt', 'package example\nclass Resolver\n')
        Path root = corpus(['runtime.txt': 'ok\n'], 'max-entries: 0\n', more)
        CorpusCase c = new Corpus(root).byName('a')
        Verdict actual = Verdict.bound(null, null, [data: [value: 'fresh']])

        when:
        runner(root, actual, Verdict.unavailable(), true).run(c, Language.JAVA)

        then:
        c.executionQuery == '{ value }\n'
        new groovy.json.JsonSlurper().parseText(Files.readString(dir.resolve('a/expected/execution.json'))) == [data: [value: 'fresh']]
        new Corpus(root).problems == []

        where:
        previous << [null, '{ broken']
    }

    void "a Kotlin-only update repairs a missing or malformed shared execution result"() {
        given:
        Map<String, String> expected = ['runtime.txt': 'ok\n']
        if (previous != null) {
            expected.put('execution.json', previous)
        }
        Path root = corpus(expected, 'max-entries: 0\n', [
                'a/execution.graphql'          : '{ value }\n',
                'a/kotlin/example/Resolver.kt': 'package example\nclass Resolver\n',
        ])
        Corpus corpus = new Corpus(root)
        CorpusRunner kotlinRunner = new CorpusRunner(corpus, [new StubCompiler(Language.KOTLIN)],
                new StubBinder('runtime', Verdict.bound(null, null, [data: [value: 'kotlin']])),
                new StubCompileTimeBinder(Verdict.unavailable()), true)

        when:
        kotlinRunner.run(corpus.byName('a'), Language.KOTLIN)

        then:
        kotlinRunner.languages() == [Language.KOTLIN] as Set
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"kotlin"}}\n'
        !Files.exists(dir.resolve('a/expected/kotlin/execution.json'))
        new Corpus(root).problems == []

        where:
        previous << [null, '{ broken']
    }

    void "a Kotlin override does not take ownership of a malformed shared execution result"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{ broken'],
                'max-entries: 0\n', [
                'a/execution.graphql'                   : '{ value }\n',
                'a/kotlin/example/Resolver.kt'          : 'package example\nclass Resolver\n',
                'a/expected/kotlin/execution.json'      : '{"data":{"value":"old-kotlin"}}\n',
                'corpus-language-differences.txt': 'max-entries: 1\na kotlin execution.json distinct result\n',
        ])
        Corpus corpus = new Corpus(root)
        CorpusRunner kotlinRunner = new CorpusRunner(corpus, [new StubCompiler(Language.KOTLIN)],
                new StubBinder('runtime', Verdict.bound(null, null, [data: [value: 'new-kotlin']])),
                new StubCompileTimeBinder(Verdict.unavailable()), true)

        when:
        kotlinRunner.run(corpus.byName('a'), Language.KOTLIN)

        then:
        Files.readString(dir.resolve('a/expected/execution.json')) == '{ broken'
        Files.readString(dir.resolve('a/expected/kotlin/execution.json')) == '{"data":{"value":"new-kotlin"}}\n'
        new Corpus(root).problems.any { it.contains('expected/execution.json (java): is not valid JSON') }
    }

    void "update mode checks startup message fragments before writing expected files"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'])
        Files.writeString(dir.resolve('a/case.properties'), 'description=a\nmessage-contains=required fragment\n')
        CorpusCase c = new Corpus(root).byName('a')

        when:
        String failure = message {
            runner(root, Verdict.failed([MISSING], 'different startup message'), Verdict.unavailable(), true)
                    .run(c, Language.JAVA)
        }

        then:
        failure.contains('required fragment')
        Files.readString(dir.resolve('a/expected/runtime.txt')) == 'ok\n'
    }

    void "update mode fails before writing when an execution case does not bind"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"old"}}\n'],
                'max-entries: 0\n', ['a/execution.graphql': '{ value }\n'])
        CorpusCase c = new Corpus(root).byName('a')

        when:
        String failure = message { runner(root, Verdict.failed([MISSING]), Verdict.unavailable(), true).run(c, Language.JAVA) }

        then:
        failure.contains('cannot update expected/execution.json because the startup does not bind')
        Files.readString(dir.resolve('a/expected/runtime.txt')) == 'ok\n'
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"old"}}\n'
    }

    void "update mode refuses an execution result without a query before writing"() {
        given:
        Path root = corpus(['runtime.txt': 'field-not-bound Query.missing schema.graphqls:3:3\n',
                            'execution.json': '{"data":{"value":"old"}}\n'])
        CorpusCase c = new Corpus(root).byName('a')

        when:
        String failure = message { runner(root, Verdict.bound(), Verdict.unavailable(), true).run(c, Language.JAVA) }

        then:
        failure.contains('cannot update expected/execution.json because execution.graphql is missing')
        Files.readString(dir.resolve('a/expected/runtime.txt')) == 'field-not-bound Query.missing schema.graphqls:3:3\n'
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"old"}}\n'
    }

    void "an execution query requires its expected JSON result"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'], 'max-entries: 0\n', ['a/execution.graphql': '{ a }\n'])

        expect:
        new Corpus(root).problems.any { it.contains('execution.graphql requires expected/execution.json') }
    }

    void "an execution result requires its query"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'], 'max-entries: 0\n', ['a/expected/execution.json': '{"data":{}}\n'])

        expect:
        new Corpus(root).problems.any { it.contains('expected/execution.json requires execution.graphql') }
    }

    void "an execution result must be valid JSON and an object"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'], 'max-entries: 0\n', [
                'a/execution.graphql'       : '{ a }\n',
                'a/expected/execution.json': json,
        ])

        expect:
        new Corpus(root).problems.any { it.contains(problem) }

        where:
        json                                  | problem
        '{ broken'                            | 'expected/execution.json (java): is not valid JSON'
        '[]'                                  | 'expected/execution.json (java): must be a JSON object'
        '{"data":{"value":+1}}'             | 'expected/execution.json (java): is not valid JSON'
        '{"data":{"value":"one","value":"two"}}' | 'expected/execution.json (java): is not valid JSON'
        '{"data":{"value":"ready"}} junk' | 'expected/execution.json (java): is not valid JSON'
    }

    void "execution JSON accepts the nesting limit and rejects deeper documents with a clear error"() {
        given:
        String atLimit = nestedExecutionJson(127)
        String tooDeep = nestedExecutionJson(128)
        ExecutionExpectation accepted

        when:
        accepted = ExecutionExpectation.parse('query', atLimit)
        ExecutionExpectation.parse('query', tooDeep)

        then:
        accepted != null
        IllegalArgumentException failure = thrown()
        failure.message.contains('maximum JSON nesting depth')
    }

    void "execution JSON preserves integers beyond the long range"() {
        given:
        ExecutionExpectation expectation = ExecutionExpectation.parse('query', '{"data":{"value":27670116110564327423}}')

        expect:
        expectation.matches([data: [value: new java.math.BigInteger('27670116110564327423')]])
        !expectation.matches([data: [value: new java.math.BigInteger('9223372036854775807')]])
    }

    void "the shared execution result is validated even when every language overrides it"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{ broken'],
                'max-entries: 0\n', [
                'a/execution.graphql'            : '{ value }\n',
                'a/expected/java/execution.json' : '{"data":{"value":"ready"}}\n',
        ])

        expect:
        new Corpus(root).byName('a').problems.any { it.contains('expected/execution.json (base): is not valid JSON') }
    }

    void "execution overrides with equivalent JSON content are stale"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{"data":{"value":"ready"}}\n'],
                'max-entries: 0\n', [
                'a/execution.graphql'            : '{ value }\n',
                'a/expected/java/execution.json' : '{\n  "data": {"value": "ready"}\n}\n',
        ])

        expect:
        new Corpus(root).byName('a').problems.any { it.contains('stale override expected/java/execution.json') }
    }

    void "a Kotlin update does not write a semantic duplicate of pretty-printed shared JSON"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': '{\n  "data": {"value": "ready"}\n}\n'],
                'max-entries: 0\n', [
                'a/execution.graphql'                  : '{ value }\n',
                'a/kotlin/example/Resolver.kt'         : 'package example\nclass Resolver\n',
        ])
        Corpus corpus = new Corpus(root)
        CorpusCase c = corpus.byName('a')
        CorpusRunner kotlinRunner = new CorpusRunner(corpus, [new StubCompiler(Language.KOTLIN)],
                new StubBinder('runtime', Verdict.bound(null, null, [data: [value: 'ready']])),
                new StubCompileTimeBinder(Verdict.unavailable()), true)

        when:
        kotlinRunner.run(c, Language.KOTLIN)

        then:
        !Files.exists(dir.resolve('a/expected/kotlin/execution.json'))
        new Corpus(root).problems == []
    }

    void "message-contains checks each configured fragment against the startup message"() {
        given:
        Path root = corpus(['runtime.txt': MISSING.line() + '\n'])
        Files.writeString(dir.resolve('a/case.properties'),
                'description=a\nmessage-contains=GraphQL coordinate: Query.missing\\nexample.Query#missing()\n')
        CorpusCase c = new Corpus(root).byName('a')
        Verdict matching = Verdict.failed([MISSING], 'failure at GraphQL coordinate: Query.missing in example.Query#missing()')
        Verdict mismatching = Verdict.failed([MISSING], 'failure at GraphQL coordinate: Query.missing')

        expect:
        message { runner(root, matching).run(c, Language.JAVA) } == null
        message { runner(root, mismatching).run(c, Language.JAVA) }
                .contains('example.Query#missing()')
    }

    void "message-once requires each fragment exactly once in the startup message"() {
        given:
        Path root = corpus(['runtime.txt': MISSING.line() + '\n'])
        Files.writeString(dir.resolve('a/case.properties'), 'description=a\nmessage-once=GraphQL coordinate: Query.missing\n')
        CorpusCase c = new Corpus(root).byName('a')
        Verdict once = Verdict.failed([MISSING], 'failure\nGraphQL coordinate: Query.missing')
        Verdict twice = Verdict.failed([MISSING], 'failure\nGraphQL coordinate: Query.missing\nGraphQL coordinate: Query.missing')

        expect:
        message { runner(root, once).run(c, Language.JAVA) } == null
        message { runner(root, twice).run(c, Language.JAVA) }.contains('exactly once')
    }

    void "startup-phase requires the startup failure to happen in that phase"() {
        given:
        Path root = corpus(['runtime.txt': MISSING.line() + '\n'])
        Files.writeString(dir.resolve('a/case.properties'), 'description=a\nstartup-phase=context.start\n')
        CorpusCase c = new Corpus(root).byName('a')

        expect:
        message { runner(root, Verdict.failed([MISSING], 'failure', 'context.start')).run(c, Language.JAVA) } == null
        message { runner(root, Verdict.failed([MISSING], 'failure', 'lookup')).run(c, Language.JAVA) }
                .contains('startup-phase is context.start in case.properties, but the startup failure is at lookup')
    }

    void "a case without startup-phase does not check the phase"() {
        given:
        Path root = corpus(['runtime.txt': MISSING.line() + '\n'])
        CorpusCase c = new Corpus(root).byName('a')

        expect:
        message { runner(root, Verdict.failed([MISSING], 'failure', 'lookup')).run(c, Language.JAVA) } == null
    }

    void "startup-phase on a case that expects a bound startup is a load-time problem"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'])
        Files.writeString(dir.resolve('a/case.properties'), 'description=a\nstartup-phase=context.start\n')

        when:
        CorpusCase c = new Corpus(root).byName('a')

        then:
        c.problems.any { it.contains('startup-phase needs a binding failure, but expected/runtime.txt expects a bound startup') }
    }

    void "startup-phase on a case that expects a binding failure is not a load-time problem"() {
        given:
        Path root = corpus(['runtime.txt': MISSING.line() + '\n'])
        Files.writeString(dir.resolve('a/case.properties'), 'description=a\nstartup-phase=context.start\n')

        when:
        CorpusCase c = new Corpus(root).byName('a')

        then:
        c.problems.every { !it.contains('startup-phase') }
    }

    void "message-absent requires that no fragment occurs in the startup message"() {
        given:
        Path root = corpus(['runtime.txt': MISSING.line() + '\n'])
        Files.writeString(dir.resolve('a/case.properties'), 'description=a\nmessage-absent=[x] [x]\n')
        CorpusCase c = new Corpus(root).byName('a')
        Verdict clean = Verdict.failed([MISSING], 'failure\n[x] one\n[x] two')
        Verdict doubled = Verdict.failed([MISSING], 'failure\n[x] [x] one')

        expect:
        message { runner(root, clean).run(c, Language.JAVA) } == null
        message { runner(root, doubled).run(c, Language.JAVA) }.contains('(absent)')
    }

    void "the time of each case and language is recorded"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'])
        CorpusRunner runner = runner(root, Verdict.bound())

        when:
        runner.run(runner.corpus.byName('a'), Language.JAVA)

        then:
        runner.timings.keySet() == ['a [java]'] as Set
        runner.report() ==~ /\s*\d+ ms  a \[java\]\n/
    }

    // ------------------------------------------------------------------------------------------------ the layout rules

    void "orphan and stale files fail: #name"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'])
        mutate.call(dir)

        expect:
        new Corpus(root).problems.any { it.contains(fragment) }

        where:
        [name, mutate, fragment] << orphanCases()
    }

    static List<List<Object>> orphanCases() {
        Closure<?> write = { String file, String text -> { Path d -> Files.createDirectories(d.resolve(file).parent); Files.writeString(d.resolve(file), text) } }
        return [
                ['an unknown file in the case', write('a/notes.txt', 'x'), "orphan entry 'notes.txt'"],
                ['an unknown expected file', write('a/expected/verdict.txt', 'x'), 'orphan expected file expected/verdict.txt'],
                ['a file that is not a source', write('a/java/example/a.txt', 'x'), 'orphan file java/example/a.txt'],
                ['an expected directory of no language', { Path d -> Files.createDirectories(d.resolve('a/expected/kotlin')) }, 'orphan expected directory expected/kotlin/'],
                ['a file at the corpus root', write('stray.txt', 'x'), 'orphan file stray.txt'],
                ['a directory without a case', { Path d -> Files.createDirectories(d.resolve('empty/dir')) }, 'orphan directory empty'],
                ['an override equal to the base', write('a/expected/java/runtime.txt', 'ok\n'), 'stale override expected/java/runtime.txt'],
                ['an unsorted verdict', write('a/expected/runtime.txt', 'B x -\nA x -\n'), 'runtime.txt (java) is not sorted'],
                ['a malformed verdict', write('a/expected/runtime.txt', 'broken\n'), 'Not a finding line'],
                ['no expected runtime verdict', { Path d -> Files.delete(d.resolve('a/expected/runtime.txt')) }, 'no expected runtime verdict for java'],
                ['no schema', { Path d -> Files.delete(d.resolve('a/schema.graphqls')) }, 'no *.graphqls schema file'],
                ['an unknown property', write('a/case.properties', 'verdict=ok\n'), "unknown key 'verdict'"],
                ['lang:all without three languages', write('a/case.properties', 'tags=lang:all\n'), 'tag lang:all needs'],
        ] as List<List<Object>>
    }

    // ------------------------------------------------------------------------------------------------ parity

    void "soundness holds on the recorded expectations: a compile finding the startup does not report is a problem"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'compile.txt': 'unbound-resolver-method example.A#stray() -\n'])

        expect:
        new Corpus(root).problems.any { it.contains("soundness: the compile side reports 'unbound-resolver-method example.A#stray()' but the startup does not") }
    }

    void "a whole-program fixture passes the compile and fails at startup, and a per-class one fails both sides with the same code and coordinate"() {
        given:
        Path whole = corpus(['runtime.txt': MISSING.line() + '\n', 'compile.txt': 'ok\n'])
        Path perClass = Files.createDirectories(dir.resolve('b'))
        Files.createDirectories(perClass.resolve('java/example'))
        Files.createDirectories(perClass.resolve('expected'))
        Files.writeString(perClass.resolve('case.properties'), 'description=b\n')
        Files.writeString(perClass.resolve('schema.graphqls'), 'type Query { a: String }\n')
        Files.writeString(perClass.resolve('java/example/A.java'), 'package example; class A { }\n')
        Files.writeString(perClass.resolve('expected/runtime.txt'), UNBOUND.line() + '\n')
        Files.writeString(perClass.resolve('expected/compile.txt'), UNBOUND.line() + '\n')

        expect:
        new Corpus(whole).problems == []
    }

    void "completeness: a per-class startup finding that the compile side does not report needs an entry in the divergence list"() {
        given:
        Path root = corpus(['runtime.txt': UNBOUND.line() + '\n', 'compile.txt': compile] as Map, divergences)

        expect:
        new Corpus(root).problems.any { it.contains('completeness') } == incomplete

        where:
        compile | divergences                                                                  | incomplete
        'ok\n'  | 'max-entries: 0\n'                                                           | true
        'ok\n'  | 'max-entries: 1\na java unbound-resolver-method example.A#stray()\n'        | false
        'ok\n'  | 'max-entries: 1\na all unbound-resolver-method example.A#stray()\n'         | false
        'ok\n'  | 'max-entries: 1\nb java unbound-resolver-method example.A#stray()\n'        | true
    }

    // ------------------------------------------------------------------------------------------------ the soundness exceptions

    void "a documented exception excuses one compile error of one case and language, and nothing else"() {
        given:
        Path root = corpus(['runtime.txt': 'field-not-bound Query.missing schema.graphqls:3:3\n', 'compile.txt': 'argument-mismatch Query.a -\nunbound-resolver-method example.A#stray() -\n'],
                'max-entries: 0\n', [:], exceptions)

        expect:
        new Corpus(root).problems.any { it.contains("soundness: the compile side reports 'unbound-resolver-method example.A#stray()'") } == other
        new Corpus(root).problems.any { it.contains("soundness: the compile side reports 'argument-mismatch Query.a'") } == excused

        where:
        exceptions                                                                                       | excused | other
        'max-entries: 0\n'                                                                               | true    | true
        'max-entries: 1\na java argument-mismatch Query.a customizer-claimed-field\n'                    | false   | true
        'max-entries: 1\na all argument-mismatch Query.a customizer-claimed-field\n'                     | false   | true
        'max-entries: 1\nb java argument-mismatch Query.a customizer-claimed-field\n'                    | true    | true
        'max-entries: 1\na groovy argument-mismatch Query.a customizer-claimed-field\n'                  | true    | true
    }

    void "an exception is stale when the compile side does not report the error or the startup does, and it names a known reason"() {
        given:
        Path root = corpus(['runtime.txt': runtime, 'compile.txt': compile], 'max-entries: 0\n', [:], 'max-entries: 1\n' + entry + '\n')

        expect:
        new Corpus(root).problems.any { it.contains(fragment) }

        where:
        runtime                    | compile                      | entry                                                          | fragment
        'ok\n'                     | 'ok\n'                       | 'a java argument-mismatch Query.a customizer-claimed-field'    | 'is stale: java/compile.txt has no such error'
        'argument-mismatch Query.a -\n' | 'argument-mismatch Query.a -\n' | 'a java argument-mismatch Query.a customizer-claimed-field' | 'is stale: java/runtime.txt reports it'
        'ok\n'                     | 'argument-mismatch Query.a -\n' | 'a java argument-mismatch Query.a because'                  | "unknown reason 'because'"
        'ok\n'                     | 'argument-mismatch Query.a -\n' | 'gone java argument-mismatch Query.a customizer-claimed-field' | 'names no case'
        'ok\n'                     | 'argument-mismatch Query.a -\n' | 'a java argument-mismatch Query.a'                             | 'expected'
    }

    void "the exception list may only shrink: the ceiling must equal the number of entries"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'compile.txt': 'argument-mismatch Query.a -\n'], 'max-entries: 0\n', [:], exceptions)

        expect:
        new Corpus(root).problems.any { it.contains(fragment) } == (fragment != null)

        where:
        exceptions                                                                           | fragment
        'max-entries: 1\na java argument-mismatch Query.a customizer-claimed-field\n'        | null
        'max-entries: 0\na java argument-mismatch Query.a customizer-claimed-field\n'        | 'exceed the ceiling max-entries: 0'
        'max-entries: 2\na java argument-mismatch Query.a customizer-claimed-field\n'        | 'lower the ceiling to 1'
        'a java argument-mismatch Query.a customizer-claimed-field\n'                         | "the header 'max-entries: N' is missing"
    }

    void "a compile warning is outside the soundness rule and counts as the compile side seeing the finding"() {
        given:
        Path root = corpus(['runtime.txt': runtime, 'compile.txt': 'warning class-not-introspected Filter schema.graphqls:3:3\n'])

        expect:
        new Corpus(root).problems.any { it.contains('soundness') } == false
        new Corpus(root).problems.any { it.contains('completeness') } == false

        where:
        runtime << ['ok\n', 'class-not-introspected Filter schema.graphqls:3:3\n']
    }

    void "a whole-program code is not a completeness gap"() {
        given:
        Path root = corpus(['runtime.txt': MISSING.line() + '\n'])

        expect:
        new Corpus(root).problems == []
    }

    // ------------------------------------------------------------------------------------------------ the divergence list

    void "the divergence list may only shrink: the ceiling must equal the number of entries"() {
        given:
        Path root = corpus(['runtime.txt': UNBOUND.line() + '\n', 'compile.txt': 'ok\n'], divergences)

        expect:
        new Corpus(root).problems.any { it.contains(fragment) } == (fragment != null)

        where:
        divergences                                                                          | fragment
        'max-entries: 1\na java unbound-resolver-method example.A#stray()\n'                 | null
        'max-entries: 0\na java unbound-resolver-method example.A#stray()\n'                 | '1 entries exceed the ceiling max-entries: 0; the list may only shrink'
        'max-entries: 2\na java unbound-resolver-method example.A#stray()\n'                 | 'below the ceiling max-entries: 2; lower the ceiling to 1'
        'a java unbound-resolver-method example.A#stray()\n'                                 | "the header 'max-entries: N' is missing"
    }

    void "an entry that no longer diverges, or that names nothing, is stale"() {
        given:
        Path root = corpus(['runtime.txt': runtime, 'compile.txt': compile], 'max-entries: 1\n' + entry + '\n')

        expect:
        new Corpus(root).problems.any { it.contains(fragment) }

        where:
        runtime                    | compile                                   | entry                                                     | fragment
        'ok\n'                     | 'ok\n'                                    | 'a java unbound-resolver-method example.A#stray()'        | "is stale: java/runtime.txt has no such finding"
        UNBOUND.line() + '\n'      | UNBOUND.line() + '\n'                     | 'a java unbound-resolver-method example.A#stray()'        | "is stale: java/compile.txt reports it"
        UNBOUND.line() + '\n'      | 'ok\n'                                    | 'gone java unbound-resolver-method example.A#stray()'     | "names no case"
        UNBOUND.line() + '\n'      | 'ok\n'                                    | 'a kotlin unbound-resolver-method example.A#stray()'      | "the case has no such language"
    }

    // ------------------------------------------------------------------------------------------------ both binders

    void "where the compile-time backend exists, its verdict must equal compile.txt and runtime and compile must agree"() {
        given:
        Path root = corpus(['runtime.txt': runtimeText, 'compile.txt': compileText])
        CorpusCase c = new Corpus(root).byName('a')

        expect:
        matches(message { runner(root, runtime, compile).run(c, Language.JAVA) }, fragment)

        where:
        runtimeText           | compileText           | runtime                      | compile                       | fragment
        UNBOUND.line() + '\n' | UNBOUND.line() + '\n' | Verdict.failed([UNBOUND])    | Verdict.failed([UNBOUND])     | null
        MISSING.line() + '\n' | 'ok\n'                | Verdict.failed([MISSING])    | Verdict.bound()               | null
        MISSING.line() + '\n' | 'ok\n'                | Verdict.failed([MISSING])    | Verdict.failed([UNBOUND])     | 'compile-time (stub) verdict differs from expected/compile.txt'
        MISSING.line() + '\n' | UNBOUND.line() + '\n' | Verdict.failed([MISSING])    | Verdict.failed([UNBOUND])     | "soundness: the compile side reports 'unbound-resolver-method example.A#stray()' but the startup does not"
    }

    void "soundness is asserted on the actual verdicts, and no divergence entry excuses a false compile error"() {
        given:
        Path root = corpus(['runtime.txt': MISSING.line() + '\n', 'compile.txt': UNBOUND.line() + '\n'])
        CorpusCase c = new Corpus(root).byName('a')

        expect: 'the recorded expectation is itself unsound'
        new Corpus(root).problems.any { it.contains('soundness') }

        and: 'the run fails on the actual verdicts too'
        message { runner(root, Verdict.failed([MISSING]), Verdict.failed([UNBOUND])).run(c, Language.JAVA) }.contains('soundness')
    }

    void "the compile-time backend does not exist yet: the stub says so and the runner needs no compile.txt"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'])

        expect:
        !NoCompileTimeBinder.INSTANCE.bind(null).available
        message { runner(root, Verdict.bound()).run(new Corpus(root).byName('a'), Language.JAVA) } == null
    }

    // ------------------------------------------------------------------------------------------------ the golden update

    void "the golden update rewrites the expected files from what the binders say, and the result passes"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n', 'manifest.txt': ''])
        Verdict bound = Verdict.bound('Query.a: String -> root\n')

        when:
        runner(root, Verdict.failed([MISSING, UNBOUND]), Verdict.unavailable(), true).run(new Corpus(root).byName('a'), Language.JAVA)

        then: 'a failing startup has no manifest, so the recorded manifest expectation is removed'
        !Files.exists(dir.resolve('a/expected/manifest.txt'))
        Files.readString(dir.resolve('a/expected/runtime.txt')) == "field-not-bound Query.missing schema.graphqls:3:3\nunbound-resolver-method example.A#stray() -\n"

        when: 'the expectation is recorded again (an empty manifest file marks the case)'
        Files.writeString(dir.resolve('a/expected/manifest.txt'), '')
        runner(root, bound, Verdict.unavailable(), true).run(new Corpus(root).byName('a'), Language.JAVA)

        then:
        Files.readString(dir.resolve('a/expected/runtime.txt')) == 'ok\n'
        Files.readString(dir.resolve('a/expected/manifest.txt')) == 'Query.a: String -> root\n'
        message { runner(root, bound).run(new Corpus(root).byName('a'), Language.JAVA) } == null
    }

    void "a failed language preserves a shared manifest for the other inheritors"() {
        given:
        String javaManifest = 'Query.a: String -> java\n'
        String sharedManifest = 'Query.a: String -> shared\n'
        Path root = corpus(['runtime.txt': 'ok\n', 'manifest.txt': sharedManifest], 'max-entries: 0\n', [
                'a/groovy/example/A.groovy'  : 'package example\nclass A { }\n',
                'a/expected/java/manifest.txt': javaManifest,
                'corpus-language-differences.txt': 'max-entries: 1\na java manifest.txt the Java startup fails to bind\n',
        ])
        CorpusCase c = new Corpus(root).byName('a')

        when:
        String failure = message { runner(root, Verdict.failed([MISSING]), Verdict.unavailable(), true).run(c, Language.JAVA) }
        Files.writeString(dir.resolve('corpus-language-differences.txt'),
                'max-entries: 2\na groovy manifest.txt the shared manifest is preserved for Groovy\na groovy runtime.txt the Groovy startup remains bound\n')

        then:
        failure == null
        !Files.exists(dir.resolve('a/expected/java/manifest.txt'))
        !Files.exists(dir.resolve('a/expected/manifest.txt'))
        Files.readString(dir.resolve('a/expected/groovy/manifest.txt')) == sharedManifest
        Files.readString(dir.resolve('a/expected/runtime.txt')) == 'field-not-bound Query.missing schema.graphqls:3:3\n'
        Files.readString(dir.resolve('a/expected/groovy/runtime.txt')) == 'ok\n'
        new Corpus(root).problems == []
    }

    void "a shared manifest can be removed after every inheriting language fails"() {
        given:
        String manifest = 'Query.a: String -> root\n'
        String runtime = 'field-not-bound Query.missing schema.graphqls:3:3\n'
        Path root = corpus(['runtime.txt': runtime, 'manifest.txt': manifest], 'max-entries: 0\n', [
                'a/groovy/example/A.groovy': 'package example\nclass A { }\n',
        ])
        Corpus original = new Corpus(root)
        CorpusCase c = original.byName('a')
        Map<Language, Verdict> outcomes = [
                (Language.JAVA)  : Verdict.failed([MISSING]),
                (Language.GROOVY): Verdict.failed([MISSING]),
        ]
        CorpusRunner corpusRunner = new CorpusRunner(original, [new StubCompiler(Language.JAVA), new StubCompiler(Language.GROOVY)],
                new LanguageStubBinder(outcomes), new StubCompileTimeBinder(Verdict.unavailable()), true)

        when:
        corpusRunner.run(c, Language.JAVA)

        then:
        !Files.exists(dir.resolve('a/expected/manifest.txt'))
        Files.readString(dir.resolve('a/expected/groovy/manifest.txt')) == manifest

        when:
        corpusRunner.run(c, Language.GROOVY)

        then:
        !Files.exists(dir.resolve('a/expected/groovy/manifest.txt'))
        new Corpus(root).problems == []
    }

    void "a failed language removes only its stale manifest when each language owns one"() {
        given:
        String javaManifest = 'Query.a: String -> java\n'
        String groovyManifest = 'Query.a: String -> groovy\n'
        String javaRuntime = 'field-not-bound Query.missing schema.graphqls:3:3\n'
        Path root = corpus(['runtime.txt': 'ok\n'], 'max-entries: 0\n', [
                'a/groovy/example/A.groovy'     : 'package example\nclass A { }\n',
                'a/expected/java/runtime.txt'   : javaRuntime,
                'a/expected/java/manifest.txt'  : javaManifest,
                'a/expected/groovy/manifest.txt': groovyManifest,
                'corpus-language-differences.txt': 'max-entries: 1\na java runtime.txt the Java startup has an unbound field\n',
        ])

        when:
        runner(root, Verdict.failed([MISSING]), Verdict.unavailable(), true).run(new Corpus(root).byName('a'), Language.JAVA)

        then:
        !Files.exists(dir.resolve('a/expected/java/manifest.txt'))
        Files.readString(dir.resolve('a/expected/groovy/manifest.txt')) == groovyManifest
        !Files.exists(dir.resolve('a/expected/manifest.txt'))
    }

    void "a later failing language uses the manifest ownership after an earlier update removes the base"() {
        given:
        String sharedManifest = 'Query.a: String -> java\n'
        String groovyManifest = 'Query.a: String -> groovy\n'
        String runtime = 'field-not-bound Query.missing schema.graphqls:3:3\n'
        Path root = corpus(['runtime.txt': runtime, 'manifest.txt': sharedManifest],
                'max-entries: 0\n', [
                'a/groovy/example/A.groovy'     : 'package example\nclass A { }\n',
                'a/expected/groovy/manifest.txt': groovyManifest,
                'corpus-language-differences.txt': 'max-entries: 1\na groovy manifest.txt the Groovy binding is language-specific\n',
        ])
        Corpus original = new Corpus(root)
        CorpusCase c = original.byName('a')
        Map<Language, Verdict> outcomes = [
                (Language.JAVA)  : Verdict.failed([MISSING]),
                (Language.GROOVY): Verdict.failed([MISSING]),
        ]
        CorpusRunner corpusRunner = new CorpusRunner(original, [new StubCompiler(Language.JAVA), new StubCompiler(Language.GROOVY)],
                new LanguageStubBinder(outcomes), new StubCompileTimeBinder(Verdict.unavailable()), true)

        when:
        String failure = message {
            corpusRunner.run(c, Language.JAVA)
            corpusRunner.run(c, Language.GROOVY)
        }
        Files.writeString(dir.resolve('corpus-language-differences.txt'), 'max-entries: 0\n')

        then:
        failure == null
        !Files.exists(dir.resolve('a/expected/manifest.txt'))
        !Files.exists(dir.resolve('a/expected/groovy/manifest.txt'))
        new Corpus(root).problems == []
    }

    void "a shared execution update removes converged overrides and keeps distinct language files"() {
        given:
        String oldBase = '{"data":{"value":"old"}}\n'
        String javaOverride = '{\n  "data": { "value": "current" }\n}\n'
        String kotlinOverride = '{"data":{"value":"kotlin"}}\n'
        String javaManifest = 'Query.a: String -> java\n'
        Path root = corpus(['runtime.txt': 'ok\n', 'execution.json': oldBase], 'max-entries: 0\n', [
                'a/execution.graphql'                     : '{ value }\n',
                'a/groovy/example/Resolver.groovy'         : 'package example\nclass Resolver { }\n',
                'a/kotlin/example/Resolver.kt'             : 'package example\nclass Resolver\n',
                'a/expected/java/execution.json'           : javaOverride,
                'a/expected/java/manifest.txt'             : javaManifest,
                'a/expected/kotlin/execution.json'         : kotlinOverride,
                'corpus-language-differences.txt'          : 'max-entries: 3\na java execution.json result converges after shared update\na java manifest.txt language-specific manifest\na kotlin execution.json distinct result\n',
        ])
        Corpus original = new Corpus(root)
        CorpusCase c = original.byName('a')
        Map<Language, Verdict> outcomes = [(Language.GROOVY): Verdict.bound(null, null, [data: [value: 'current']])]
        CorpusRunner groovyRunner = new CorpusRunner(original, [new StubCompiler(Language.GROOVY)],
                new LanguageStubBinder(outcomes), new StubCompileTimeBinder(Verdict.unavailable()), true)

        when:
        groovyRunner.run(c, Language.GROOVY)
        Files.writeString(dir.resolve('corpus-language-differences.txt'),
                'max-entries: 2\na java manifest.txt language-specific manifest\na kotlin execution.json distinct result\n')

        then:
        Files.readString(dir.resolve('a/expected/execution.json')) == '{"data":{"value":"current"}}\n'
        !Files.exists(dir.resolve('a/expected/java/execution.json'))
        Files.readString(dir.resolve('a/expected/kotlin/execution.json')) == kotlinOverride
        Files.readString(dir.resolve('a/expected/java/manifest.txt')) == javaManifest
        new Corpus(root).problems == []
    }

    void "the golden update keeps the verdict of a language it does not compile (Kotlin) as an override"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'], 'max-entries: 0\n', ['a/kotlin/example/A.kt': 'package example\n'])

        when:
        runner(root, Verdict.failed([MISSING]), Verdict.unavailable(), true).run(new Corpus(root).byName('a'), Language.JAVA)

        then:
        Files.readString(dir.resolve('a/expected/runtime.txt')) == "field-not-bound Query.missing schema.graphqls:3:3\n"
        Files.readString(dir.resolve('a/expected/kotlin/runtime.txt')) == 'ok\n'

        and: 'the language that differs has to be documented, or corrected by the run of its own backend'
        new Corpus(root).problems.any { it.contains('expected/kotlin/runtime.txt makes kotlin differ') }
    }

    void "a language that differs from the others is allowed only with an entry that gives its reason, and the list may only shrink"() {
        given:
        Map<String, String> kotlin = ['a/kotlin/example/A.kt': 'package example\n', 'a/expected/kotlin/runtime.txt': 'ok\n']
        Path root = corpus(['runtime.txt': 'field-not-bound Query.missing schema.graphqls:3:3\n'], 'max-entries: 0\n', kotlin)

        expect: 'an override without an entry'
        new Corpus(root).problems.any { it.contains('makes kotlin differ from the other languages') }

        when: 'with an entry, a reason and the matching ceiling'
        Files.writeString(dir.resolve('corpus-language-differences.txt'), 'max-entries: 1\na kotlin runtime.txt the schema field is not bound in Kotlin\n')

        then:
        new Corpus(root).problems == []

        when: 'the ceiling is not lowered with the entry, or raised without one'
        Files.writeString(dir.resolve('corpus-language-differences.txt'), 'max-entries: 2\na kotlin runtime.txt a reason\n')

        then:
        new Corpus(root).problems.any { it.contains('below the ceiling') }

        when: 'the override is gone: the entry is stale'
        Files.delete(dir.resolve('a/expected/kotlin/runtime.txt'))
        Files.writeString(dir.resolve('corpus-language-differences.txt'), 'max-entries: 1\na kotlin runtime.txt a reason\n')

        then:
        new Corpus(root).problems.any { it.contains('is stale: there is no expected/kotlin/runtime.txt') }
    }

    void "the application of a case starts without the websocket keep-alive, which fails on a background thread and stops the context, unless the case asks for it"() {
        expect:
        CorpusStartup.properties([:], ['file:x/*.graphqls'])['graphql.graphql-ws.enabled'] == false
        CorpusStartup.properties(['graphql.graphql-ws.enabled': 'true'], ['file:x/*.graphqls'])['graphql.graphql-ws.enabled'] == 'true'
    }

    void "the compile settings of a case: the schema directories and further options; an unknown setting is a problem"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'])
        Files.writeString(dir.resolve('a/case.properties'), 'description=a\ncompile.schema-dirs=split\ncompile.option.micronaut.graphql.tools.processor.checks=false\n')

        expect:
        new Corpus(root).problems == []
        new Corpus(root).byName('a').compile == ['schema-dirs': 'split', 'option.micronaut.graphql.tools.processor.checks': 'false']
        new Corpus(root).byName('a').checksOff()

        when:
        Files.writeString(dir.resolve('a/case.properties'), 'description=a\ncompile.schema-dirs=somewhere\ncompile.other=1\n')

        then:
        new Corpus(root).problems.count { it.contains('unknown compile setting') } == 2
    }

    void "the schema directories of the checked compilation follow the case: its files, none, a missing directory, an empty one, or two"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'], 'max-entries: 0\n', ['a/b-extension.graphqls': 'extend type Query { b: String }\n'])
        def dirsOf = { String mode ->
            Files.writeString(dir.resolve('a/case.properties'), "description=a\ncompile.schema-dirs=${mode}\n".toString())
            Path work = Files.createTempDirectory(dir, 'work')
            return CompileOptions.of(new Corpus(root).byName('a'), work)[CompileOptions.SCHEMA_DIRS]
        }

        expect:
        dirsOf('none') == null
        !Files.exists(Path.of(dirsOf('missing')))
        Files.list(Path.of(dirsOf('empty'))).map { it.fileName.toString() }.toList() == ['readme.txt']
        Files.list(Path.of(dirsOf('case'))).count() == 2
        dirsOf('split').split(File.pathSeparator).collect { Files.list(Path.of(it)).count() } == [1L, 1L]
    }

    void "a duplicated divergence entry is a problem"() {
        given:
        Path root = corpus(['runtime.txt': 'ok\n'], 'max-entries: 2\na all field-not-bound Query.x\na all field-not-bound Query.x\n')

        expect:
        new Corpus(root).problems.any { it.contains('is listed twice') }
    }

    // ------------------------------------------------------------------------------------------------ compile.unchecked-impossible

    static class FailingCompiler implements CaseCompiler {
        final List<String> errors

        FailingCompiler(List<String> errors) {
            this.errors = errors
        }

        Language getLanguage() { Language.KOTLIN }

        CompiledCase compile(CorpusCase corpusCase, Path work) {
            return errors.empty ? new CompiledCase(true, Files.createDirectories(work), []) : new CompiledCase(false, work, errors)
        }
    }

    /** the case `exception/ksp-repeated-declaration`, in Kotlin, without a startup verdict: its escape hatch fails as well */
    private Path impossibleCorpus(String name = 'exception/ksp-repeated-declaration', String reason = 'ksp-repeated-declaration',
                                  Map<String, String> more = [:]) {
        Map<String, String> files = [
                (name + '/case.properties')           : "description=x\ncompile.unchecked-impossible=${reason}\n".toString(),
                (name + '/schema.graphqls')           : 'type Query { a: String }\n',
                (name + '/kotlin/example/A.kt')       : 'package example\n',
                (name + '/expected/compile.txt')      : 'hand-written-repeated-declaration Hand.level -\n',
                'corpus-divergences.txt'              : 'max-entries: 0\n',
                'corpus-soundness-exceptions.txt'     : 'max-entries: 0\n',
                'corpus-language-differences.txt'     : 'max-entries: 0\n',
        ]
        files.putAll(more)
        files.each { path, text ->
            Path file = dir.resolve(path)
            Files.createDirectories(file.parent)
            Files.writeString(file, text)
        }
        return dir
    }

    private static CorpusRunner impossibleRunner(Corpus corpus, List<String> uncheckedErrors, Verdict compile) {
        return new CorpusRunner(corpus, [new FailingCompiler(uncheckedErrors)], new StubBinder('runtime', Verdict.bound()),
                new StubCompileTimeBinder(compile))
    }

    void "a case whose escape hatch cannot compile is judged by its checked compilation alone, once the unchecked build fails with the error of the reason"() {
        given:
        Path root = impossibleCorpus()
        Corpus corpus = new Corpus(root)
        Verdict hand = Verdict.failed([new Finding('hand-written-repeated-declaration', 'Hand.level')])

        expect:
        corpus.problems == []

        and: 'the failing escape hatch and the recorded compile verdict pass'
        impossibleRunner(corpus, ['e: [ksp] [hand-written-repeated-declaration] Hand.level: x'], hand).run(corpus.byName('exception/ksp-repeated-declaration'), Language.KOTLIN)

        when: 'the checked compilation reports something else'
        impossibleRunner(corpus, ['e: [ksp] [hand-written-repeated-declaration] Hand.level: x'], Verdict.bound())
                .run(corpus.byName('exception/ksp-repeated-declaration'), Language.KOTLIN)

        then:
        AssertionError e = thrown()
        e.message.contains('verdict differs from expected/compile.txt')
    }

    void "the escape hatch of a case with compile.unchecked-impossible must fail with the error of its reason, and must not compile"() {
        given:
        Corpus corpus = new Corpus(impossibleCorpus())
        Verdict hand = Verdict.failed([new Finding('hand-written-repeated-declaration', 'Hand.level')])

        expect: 'a different failure is a different problem'
        message { impossibleRunner(corpus, ['java.lang.ClassFormatError: Duplicate method name'], hand).run(corpus.byName('exception/ksp-repeated-declaration'), Language.KOTLIN) }
                .contains('fails, but not with hand-written-repeated-declaration')

        and: 'a build that compiles means the setting is not needed'
        message { impossibleRunner(corpus, [], hand).run(corpus.byName('exception/ksp-repeated-declaration'), Language.KOTLIN) }
                .contains('the sources compile with the checks off')
    }

    void "compile.unchecked-impossible is an allow-list of reasons, belongs to the case of its reason, has no startup verdict and records its error"() {
        expect: 'an unknown reason'
        new Corpus(impossibleCorpus('exception/ksp-repeated-declaration', 'anything')).problems.any { it.contains("unknown compile setting 'compile.unchecked-impossible'") }
    }

    void "compile.unchecked-impossible on another case, with a startup verdict or without its error is a problem"() {
        expect:
        new Corpus(impossibleCorpus('a/b')).problems.any { it.contains('belongs to the case exception/ksp-repeated-declaration') }

        and:
        new Corpus(impossibleCorpus('exception/ksp-repeated-declaration', 'ksp-repeated-declaration',
                ['exception/ksp-repeated-declaration/expected/runtime.txt': 'ok\n'])).problems.any { it.contains('has no startup to judge') }

        and:
        new Corpus(impossibleCorpus('exception/ksp-repeated-declaration', 'ksp-repeated-declaration',
                ['exception/ksp-repeated-declaration/expected/compile.txt': 'ok\n'])).problems.any { it.contains('must report hand-written-repeated-declaration') }
    }

}

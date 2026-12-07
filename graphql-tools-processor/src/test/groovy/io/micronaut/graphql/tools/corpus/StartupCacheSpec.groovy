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
import spock.lang.Unroll

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.Supplier
import java.util.stream.Stream

/**
 * What lets the two passes of a Kotlin case share one startup: the key of the startup follows every input of it, a result is
 * kept only when it is made of JDK values, every reader gets a copy of its own, and a startup that fails is never kept.
 */
class StartupCacheSpec extends Specification {

    static final String SOURCE = 'bound/strict-off-unbound-method'

    @TempDir
    Path dir

    StartupCache cache = new StartupCache()

    private Path caseDir() {
        return dir.resolve('case')
    }

    /** a copy of a corpus case with a Java source, in a directory of its own so that its files can be changed */
    private void copyCase() {
        Path source = new Corpus(CorpusFixtures.root()).byName(SOURCE).dir
        try (Stream<Path> files = Files.walk(source)) {
            files.filter { Files.isRegularFile(it) && !source.relativize(it).startsWith('expected') }.each { Path file ->
                Path target = caseDir().resolve(source.relativize(file).toString())
                Files.createDirectories(target.parent)
                Files.copy(file, target)
            }
        }
    }

    private CorpusCase load() {
        return CorpusCase.load(dir, caseDir())
    }

    private void properties(String text) {
        Files.writeString(caseDir().resolve('case.properties'), text, StandardCharsets.UTF_8)
    }

    private BindRequest compile(CorpusCase corpusCase, Path work = dir.resolve('work')) {
        JavaCaseCompiler compiler = new JavaCaseCompiler()
        CompiledCase compiled = compiler.compile(corpusCase, work.resolve('unchecked'))
        assert compiled.success: compiled.errors.join('\n')
        return new BindRequest(corpusCase, Language.JAVA, compiler, compiled, work)
    }

    private String key(BindRequest request, boolean introspect = false, boolean query = true, List<URL> more = []) {
        List<URL> classpath = ([request.unchecked.classes] + request.unchecked.more).collect { it.toUri().toURL() } + more
        return cache.key(request, introspect, query, classpath,
                ["file:${request.corpusCase.dir.toAbsolutePath()}/*.graphqls".toString()])
    }

    void "the key is the same for the same inputs, whichever object holds them"() {
        given:
        copyCase()
        BindRequest first = compile(load())

        expect:
        key(first) == key(first)
        key(new BindRequest(load(), Language.JAVA, first.compiler, first.unchecked, dir.resolve('other-work'))) == key(first)
    }

    @Unroll
    void "the key follows #input"() {
        given:
        copyCase()
        BindRequest request = compile(load())
        String before = key(request)

        when:
        change.call(caseDir(), request.unchecked.classes)
        BindRequest changed = new BindRequest(load(), Language.JAVA, request.compiler, request.unchecked, request.work)

        then:
        key(changed) != before

        where:
        input                                 | change
        'the runtime configuration'           | { Path c, Path classes -> Files.writeString(c.resolve('case.properties'), c.resolve('case.properties').text + 'config.some.option=1\n') }
        'the removal of the configuration'    | { Path c, Path classes -> Files.writeString(c.resolve('case.properties'), 'description=none\n') }
        'the environments'                    | { Path c, Path classes -> Files.writeString(c.resolve('case.properties'), c.resolve('case.properties').text + 'environments=extra\n') }
        'the schema file of the case'         | { Path c, Path classes -> Files.writeString(c.resolve('schema.graphqls'), c.resolve('schema.graphqls').text + '\n# changed\n') }
        'a schema file of the dependency jar' | { Path c, Path classes -> Files.createDirectories(c.resolve('jar')); Files.writeString(c.resolve('jar/dep.graphqls'), 'type Dep { id: ID }\n') }
        'the execution query'                 | { Path c, Path classes -> Files.writeString(c.resolve('execution.graphql'), '{ __typename }\n') }
        'a class of the compiled case'        | { Path c, Path classes -> Files.write(classes.resolve('Extra.class'), [1, 2, 3] as byte[]) }
    }

    void "the key follows the mode of the startup, the content of a jar schema file and the class path"() {
        given:
        copyCase()
        Files.createDirectories(caseDir().resolve('jar'))
        Path jarSchema = caseDir().resolve('jar/dep.graphqls')
        Files.writeString(jarSchema, 'type Dep { id: ID }\n')
        BindRequest request = compile(load())
        Path extra = Files.writeString(dir.resolve('extra.jar'), 'one')

        when:
        String base = key(request, false, true, [extra.toUri().toURL()])
        String introspecting = key(request, true, true, [extra.toUri().toURL()])
        String noQuery = key(request, false, false, [extra.toUri().toURL()])
        String withoutExtra = key(request, false, true)
        Files.writeString(extra, 'longer')
        String longer = key(request, false, true, [extra.toUri().toURL()])
        Files.writeString(jarSchema, 'type Dep { name: String }\n')
        String changedJarSchema = key(request, false, true, [extra.toUri().toURL()])

        then:
        [base, introspecting, noQuery, withoutExtra, longer, changedJarSchema].toSet().size() == 6
    }

    void "a case that differs only in its options does not reuse the startup of the other, and each verdict is the one an uncached start gives"() {
        given:
        copyCase()
        String strictOff = caseDir().resolve('case.properties').text
        assert strictOff.contains('config.micronaut.graphql.tools.strict=false')
        BindRequest off = compile(load())
        properties(strictOff.replace('config.micronaut.graphql.tools.strict=false', 'config.micronaut.graphql.tools.strict=true'))
        BindRequest on = new BindRequest(load(), Language.JAVA, off.compiler, off.unchecked, off.work)
        StartupCache cache = new StartupCache()
        RuntimeBinder cached = new RuntimeBinder(cache)

        when:
        Verdict strictOffFirst = cached.bind(off)
        Verdict strictOnFirst = cached.bind(on)
        Verdict strictOffAgain = cached.bind(off)
        Verdict strictOnAgain = cached.bind(on)

        then: 'the same classes, the same schema, one option apart: two startups, each read once more'
        cache.started() == 2
        cache.reused() == 2
        cache.notKept() == 0
        strictOffFirst.bound
        !strictOnFirst.bound
        strictOffAgain.lines() == strictOffFirst.lines()
        strictOnAgain.lines() == strictOnFirst.lines()
        strictOffAgain.manifest == strictOffFirst.manifest

        and: 'what is read is what a start with no cache says'
        strictOffAgain.lines() == new RuntimeBinder().bind(off).lines()
        strictOnAgain.lines() == new RuntimeBinder().bind(on).lines()
        strictOffAgain.manifest == new RuntimeBinder().bind(off).manifest
        strictOnAgain.startupMessage == new RuntimeBinder().bind(on).startupMessage
    }

    void "a startup is made once for a key and every reader gets a copy of its own"() {
        given:
        StartupCache cache = new StartupCache()
        int calls = 0
        Supplier<Map<String, Object>> startup = {
            calls++
            return [findings: [['a', 'b', 'c']], message: 'm', execution: [data: [list: [1, 2L, 3.5d]]]] as Map<String, Object>
        } as Supplier<Map<String, Object>>

        when:
        Map<String, Object> first = cache.startup('k', startup)
        first.get('findings').add(['x', 'y', 'z'])
        first.put('message', 'changed by the first reader')
        Map<String, Object> second = cache.startup('k', startup)
        ((List) ((Map) ((Map) second.get('execution')).get('data')).get('list')).add('changed by the second reader')
        Map<String, Object> third = cache.startup('k', startup)

        then:
        calls == 1
        cache.started() == 1
        cache.reused() == 2
        second.get('findings') == [['a', 'b', 'c']]
        second.get('message') == 'm'
        third.get('execution') == [data: [list: [1, 2L, 3.5d]]]
        !second.is(third)

        and: 'another key starts again'
        cache.startup('other', startup)
        calls == 2
    }

    void "a startup that throws is kept for nobody: the next caller starts again and fails the same way"() {
        given:
        StartupCache cache = new StartupCache()
        int calls = 0
        Supplier<Map<String, Object>> failing = {
            calls++
            throw new AssertionError('the startup failed outside the bindings')
        } as Supplier<Map<String, Object>>

        when:
        cache.startup('k', failing)

        then:
        AssertionError first = thrown()
        first.message == 'the startup failed outside the bindings'

        when:
        cache.startup('k', failing)

        then:
        AssertionError second = thrown()
        second.message == first.message
        calls == 2
        cache.started() == 0
        cache.reused() == 0
    }

    void "a result with a value that is not a JDK value is not kept"() {
        given:
        StartupCache cache = new StartupCache()
        int calls = 0
        Supplier<Map<String, Object>> startup = {
            calls++
            return [execution: [data: [value: new Object()]]] as Map<String, Object>
        } as Supplier<Map<String, Object>>

        when:
        cache.startup('k', startup)
        cache.startup('k', startup)

        then:
        calls == 2
        cache.started() == 2
        cache.reused() == 0
        cache.notKept() == 2
    }

    void "a cache of the same inputs answers a Kotlin-like pair of passes with one start"() {
        given:
        copyCase()
        BindRequest request = compile(load())
        StartupCache cache = new StartupCache()

        when: 'the [kotlin] pass, then the [post-compile kotlin] pass: a runtime binder and the parity binder share the cache'
        Verdict judged = new RuntimeBinder(cache).bind(request)
        Map<String, Object> second = new RuntimeBinder(cache).start(request)

        then:
        cache.started() == 1
        cache.reused() == 1
        judged.bound
        second.get('manifest') == judged.manifest
        second.get('message') == null
    }
}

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

import spock.lang.IgnoreIf
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Timeout

import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * Checks the Kotlin error reference against the startup messages ({@code // corpus-kotlin: <case>}) and compiler
 * diagnostics ({@code // compile-kotlin: <case>}) of the marked corpus cases. Runs with {@link KotlinCorpusSpec}
 * in the Gradle task {@code corpusKotlin}. It checks fixed examples, not a slice of the corpus, so a sharded run
 * ({@code -Pcorpus.kotlin.shard}) runs it on the first slice only.
 */
@IgnoreIf({ !CorpusSlice.kotlin().first })
@Timeout(value = 10, unit = TimeUnit.MINUTES)
class KotlinErrorReferenceSpec extends Specification {

    @Shared
    Corpus corpus = new Corpus(CorpusFixtures.root())

    @Shared
    Map<String, String> startupExamples = ErrorReferenceSpec.readExamples('// corpus-kotlin: ')

    @Shared
    Map<String, String> compileExamples = ErrorReferenceSpec.readExamples('// compile-kotlin: ')

    @Shared
    Path buildDir = Path.of(System.getProperty('corpus.kotlin.errors.dir', 'build/corpus-kotlin-errors')).toAbsolutePath()

    @Shared
    KotlinBatchCompiler.Processor processor = KotlinBatchCompiler.Processor.fromProperty()

    @Shared
    KotlinBatchCompiler startupCompiler = compiler(buildDir, KotlinBatchCompiler.Processor.KSP,
            processor == KotlinBatchCompiler.Processor.KSP ? startupExamples.keySet() + compileExamples.keySet() : startupExamples.keySet())

    @Shared
    KotlinBatchCompiler checkedCompiler = processor == KotlinBatchCompiler.Processor.KSP ? startupCompiler :
            compiler(buildDir.resolveSibling(buildDir.fileName.toString() + '-kapt'), processor, compileExamples.keySet())

    @TempDir
    Path work

    // the Gradle build of the examples is a fixture of the spec, not of the first example (see KotlinCorpusSpec)
    void setupSpec() {
        if (!startupExamples.empty || (processor == KotlinBatchCompiler.Processor.KSP && !compileExamples.empty)) {
            startupCompiler.prepare()
        }
        if (checkedCompiler != startupCompiler && !compileExamples.empty) {
            checkedCompiler.prepare()
        }
    }

    void "the page has Kotlin examples"() {
        expect:
        !startupExamples.empty
        compileExamples.keySet().containsAll(['exception/kotlin-nullability', 'nullability/loose-warned'])
    }

    void "the example of #caseName is the message of the startup"() {
        given:
        CorpusCase corpusCase = corpus.byName(caseName)

        when:
        CompiledCase compiled = startupCompiler.compile(corpusCase, work.resolve('unchecked'))
        Map<String, Object> result = new RuntimeBinder().start(new BindRequest(corpusCase, Language.KOTLIN, startupCompiler, compiled, work))

        then:
        compiled.success
        ((String) result.get('message')).replace(corpusCase.dir.toAbsolutePath().toString(), '<case directory>')
                .readLines()*.stripTrailing().join('\n') == expected

        where:
        [caseName, expected] << startupExamples.collect { [it.key, it.value] }
    }

    void "the example of #caseName is the compiler diagnostic"() {
        given:
        CorpusCase corpusCase = corpus.byName(caseName)
        String heading = expected.find(/^\[[a-z-]+\] \S+: /)

        when:
        CompiledCase compiled = checkedCompiler.compileChecked(corpusCase, work.resolve('checked'))
        List<String> diagnostics = compiled.errors + compiled.warnings

        then:
        heading != null
        diagnostics.findAll { it.contains(heading) }.collect { String diagnostic ->
            documentedMessage(diagnostic.substring(diagnostic.indexOf(heading)), compiled.classes.resolve('schema'))
        } == [expected]

        where:
        [caseName, expected] << compileExamples.collect { [it.key, it.value] }
    }

    private String documentedMessage(String diagnostic, Path schemaDir) {
        List<String> lines = diagnostic.readLines()
        List<String> details = lines.drop(1)
        if (processor == KotlinBatchCompiler.Processor.KAPT) {
            // javac echoes the stub source line and caret before indenting the diagnostic details.
            if (details.size() >= 2 && details[1].strip() == '^') {
                details = details.drop(2)
            }
            details = details.collect { it.replaceFirst(/^  /, '') }
        }
        String schemaPrefix = '  schema ' + schemaDir + File.separator
        return ([lines.first()] + details.collect {
            it.startsWith(schemaPrefix) ? '  schema ' + it.substring(schemaPrefix.length()) : it
        })*.stripTrailing().join('\n')
    }

    private KotlinBatchCompiler compiler(Path dir, KotlinBatchCompiler.Processor backend, Set<String> caseNames) {
        String only = '^(' + caseNames.collect { Pattern.quote(it) }.join('|') + ')$'
        return new KotlinBatchCompiler(corpus, dir, backend, only, CorpusSlice.ALL)
    }

}

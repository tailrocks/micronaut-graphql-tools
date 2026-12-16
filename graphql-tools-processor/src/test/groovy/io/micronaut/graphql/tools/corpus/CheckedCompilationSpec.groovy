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

import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Path

/**
 * The double compilation of a failing case (#150): with the checks on the compilation fails with the findings of the visitor, and
 * with {@code micronaut.graphql.tools.processor.checks=false} the same sources compile clean, which is the escape hatch. A warning
 * does not fail the compilation. The corpus does this for every case; this is the criterion on its own, with the real compilers
 * of both languages.
 */
class CheckedCompilationSpec extends Specification {

    @Shared
    Corpus corpus = new Corpus(CorpusFixtures.root())

    @TempDir
    Path work

    void "#caseName [#language.dir]: checks on fail with #finding, checks off compile clean"() {
        given:
        CheckedCaseCompiler compiler = compilers.get(language)
        CorpusCase corpusCase = corpus.byName(caseName)

        when:
        CompiledCase on = compiler.compileChecked(corpusCase, work.resolve('on'))
        CompiledCase off = compiler.compile(corpusCase, work.resolve('off'))

        then:
        !on.success
        on.errors.any { it.contains(finding) }
        off.success
        off.errors == []

        where:
        caseName                              | language        | finding
        'strict/unbound-resolver-method'          | Language.JAVA   | '[unbound-resolver-method] example.Query#stray(java.lang.String)'
        'failure/optional-primitive-non-null'     | Language.JAVA   | '[unsupported-return-type] Query.count'
        'failure/optional-primitive-non-null'     | Language.GROOVY | '[unsupported-return-type] Query.count'
    }

    void "an inferred type resolver mismatch warns because a dictionary can override its source class [#language.dir]"() {
        given:
        CheckedCaseCompiler compiler = compilers.get(language)
        CorpusCase corpusCase = corpus.byName('failure/type-resolver-optional-non-null')

        when:
        CompiledCase checked = compiler.compileChecked(corpusCase, work.resolve('checked'))

        then:
        checked.success
        checked.errors == []
        checked.warnings.any { it.contains('[unsupported-return-type] Book.author') && it.contains('SchemaMappingDictionary') }

        where:
        language << [Language.JAVA, Language.GROOVY]
    }

    void "a case that binds compiles with the checks on and off [#language.dir]"() {
        given:
        CheckedCaseCompiler compiler = compilers.get(language)
        CorpusCase corpusCase = corpus.byName('bound/root-and-type-fields')

        expect:
        compiler.compileChecked(corpusCase, work.resolve('on')).success
        compiler.compile(corpusCase, work.resolve('off')).success

        where:
        language << [Language.JAVA, Language.GROOVY]
    }

    void "a finding that the check cannot prove is a warning: the checks-on compilation succeeds [#language.dir]"() {
        given:
        CheckedCaseCompiler compiler = compilers.get(language)
        CorpusCase corpusCase = corpus.byName('input/introspected-elsewhere')

        when:
        CompiledCase on = compiler.compileChecked(corpusCase, work.resolve('on'))

        then:
        on.success
        on.errors == []
        on.warnings.any { it.contains('[class-not-introspected] Query.describe') && it.contains('@Introspected(classes)') }

        where:
        language << [Language.JAVA, Language.GROOVY]
    }

    void "a case split into modules is compiled module by module: a module with a finding does not hide the next one's [#language.dir]"() {
        given:
        CheckedCaseCompiler compiler = compilers.get(language)
        CorpusCase corpusCase = corpus.byName('modules/findings-in-two-modules')

        when:
        CompiledCase on = compiler.compileChecked(corpusCase, work.resolve('on'))
        CompiledCase off = compiler.compile(corpusCase, work.resolve('off'))

        then:
        !on.success
        on.errors.any { it.contains('[nullable-primitive] Query.books(limit:)') }
        on.errors.any { it.contains('[argument-mismatch] Query.authors') }
        off.success
        off.more.size() == 2

        where:
        language << [Language.JAVA, Language.GROOVY]
    }

    static final Map<Language, CheckedCaseCompiler> compilers = [
            (Language.JAVA)  : new JavaCaseCompiler(),
            (Language.GROOVY): new GroovyCaseCompiler(),
    ]

}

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
package io.micronaut.graphql.tools.codegen

import io.micronaut.graphql.tools.codegen.golden.GroovyInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.KotlinBatch
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path

/**
 * Only a contract method named differently from its field, through identifierMappings, declares
 * {@code @GraphQLSchemaCoordinate}, and a contract of several fields declares it on all of its methods then; contracts without a
 * renamed method are left to binding by name, in Java, Kotlin and Groovy.
 */
class ContractCoordinatesSpec extends Specification {

    static final String SCHEMA = '''type Query { class: String! title: String! }
type Rule { id: ID! case(prefix: String): String! }
'''

    static final Map<String, String> MAPPINGS = ['Query.class': 'classValue', 'Rule.case': 'caseValue']

    @TempDir Path dir

    static final String RENAMED_ROOTS = 'type Query { foo: Int class: Int }\ntype Mutation { foo: Int }\n'

    /** The Kotlin rows of the spec, compiled by one kotlinc call; each case has a package of its own. */
    static final KotlinBatch KOTLIN = new KotlinBatch()
            .add('renamed') { batchFiles('k1', SCHEMA, MAPPINGS, RootContracts.PER_FIELD) }
            .add('two-root-types') { batchFiles('k2', RENAMED_ROOTS, ['Query.class': 'classValue'], RootContracts.PER_FIELD) }
            .add('per-type') { batchFiles('k3', SCHEMA, MAPPINGS, RootContracts.PER_TYPE) }

    private static List<GeneratedFile> batchFiles(String packageSuffix, String sdl, Map<String, String> mappings, RootContracts roots) {
        KotlinBatch.generate(sdl, Options.builder().packageName('com.example.' + packageSuffix).language(Language.KOTLIN)
                .identifierMappings(mappings).rootContracts(roots).build())
    }

    @Unroll
    def "#language only the renamed contract methods carry their schema coordinate"() {
        when:
        def files = generate(language, MAPPINGS)
        def all = files.findAll { it.path().contains('/resolver/') && !it.path().endsWith('package-info.java') }*.content().join('\n')

        then:
        all.contains('GraphQLSchemaCoordinate("Query.class")')
        !all.contains('GraphQLSchemaCoordinate("Query.title")')
        all.count('GraphQLSchemaCoordinate("') == 2
        all.contains('GraphQLSchemaCoordinate("Rule.case")')
        compiles(language, files, 'renamed')

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }

    @Unroll
    def "#language contracts without a renamed method carry no coordinate"() {
        when:
        def files = generate(language, [:], SCHEMA.replace('class', 'kind').replace('case', 'rule'))

        then:
        files.every { !it.content().contains('GraphQLSchemaCoordinate') }

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }

    @Unroll
    def "#language the same field of two root types keeps a coordinate only on the renamed contract"() {
        when:
        def files = generate(language, ['Query.class': 'classValue'], RENAMED_ROOTS)
        def all = files.findAll { it.path().contains('/resolver/') && !it.path().endsWith('package-info.java') }

        then:
        all.find { it.path().contains('ClassValueQueryResolver') }.content().contains('GraphQLSchemaCoordinate("Query.class")')
        !all.find { it.path().contains('FooQueryResolver') }.content().contains('GraphQLSchemaCoordinate')
        !all.find { it.path().contains('FooMutationResolver') }.content().contains('GraphQLSchemaCoordinate')
        compiles(language, files, 'two-root-types')

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }

    @Unroll
    def "#language a contract of several fields declares the coordinate on every method once one is renamed"() {
        when:
        def files = generate(language, MAPPINGS, SCHEMA, RootContracts.PER_TYPE)
        def query = files.find { it.path().contains('/resolver/QueryContract') }.content()

        then:
        query.contains('GraphQLSchemaCoordinate("Query.class")')
        query.contains('GraphQLSchemaCoordinate("Query.title")')
        compiles(language, files, 'per-type')

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }

    private static boolean compiles(Language language, List<GeneratedFile> files, String kotlinCase) {
        switch (language) {
            case Language.JAVA: new JavaInMemoryCompiler().assertCompiles(files); break
            case Language.KOTLIN: KOTLIN.assertCompiles(kotlinCase); break
            default: new GroovyInMemoryCompiler().assertCompiles(files)
        }
        true
    }

    private List<GeneratedFile> generate(Language language, Map<String, String> mappings, String sdl = SCHEMA, RootContracts roots = RootContracts.PER_FIELD) {
        Path schema = Files.writeString(dir.resolve("schema-${System.nanoTime()}.graphqls"), sdl)
        def options = Options.builder().packageName('com.example').language(language).identifierMappings(mappings).rootContracts(roots).build()
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve("out-${System.nanoTime()}"))
                .withOptions(options).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty: result.diagnostics().toString()
        result.files()
    }
}

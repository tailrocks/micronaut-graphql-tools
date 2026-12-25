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
import io.micronaut.graphql.tools.codegen.golden.KotlinInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class BindingIndexEmitterSpec extends Specification {

    @TempDir Path dir

    private static final String SCHEMA = '''
interface Node { id: ID! }
type Book implements Node { id: ID! title: String! }
type Author implements Node { id: ID! name: String! }
union SearchResult = Book | Author
enum Genre { FICTION }
input Filter { genre: Genre }
scalar Instant
type Query { search(filter: Filter, limit: Int!, enabled: Boolean, stamp: Instant!): [SearchResult!]! stamp: Instant! }
'''

    def "the generated binding index is opt-in and compiles as #language"() {
        given:
        Path schema = Files.writeString(dir.resolve('schema.graphqls'), SCHEMA)
        def options = Options.builder().packageName('example.generated').language(language)
                .resolverPackage('example.bindings').typeMappings([Instant: 'java.time.Instant'])
                .environmentParameter(true).generateBindingIndex(true).build()
        def files = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build().generate().files()
        def index = files.find { it.path().endsWith("GraphQLGeneratedBindingsIndex.${extension}") }
        def expected = files.find {
            it.path() == 'META-INF/micronaut-graphql-tools/binding-index/example/bindings/binding-index.expected'
        }

        expect:
        index != null
        expected != null
        index.content().contains('GraphQLGeneratedBindings')
        expected.content().contains('# schema-sha256: ')
        expected.content().contains('Query.search')
        expected.content().contains('Filter')
        compiler.assertCompiles(files)

        where:
        language       | extension | compiler
        Language.JAVA  | 'java'    | new JavaInMemoryCompiler()
        Language.KOTLIN | 'kt'     | new KotlinInMemoryCompiler()
        Language.GROOVY | 'groovy' | new GroovyInMemoryCompiler()
    }

    def "a nullable argument of a mapped nested type compiles in the binding index as #language"() {
        given:
        Path schema = Files.writeString(dir.resolve('nullable-nested.graphqls'), 'scalar Mode\ntype Query { pick(mode: Mode): String }')
        def options = Options.builder().packageName('example.generated').language(language)
                .resolverPackage('example.bindings').typeMappings([Mode: 'java.lang.Thread.State']).generateBindingIndex(true).build()
        def files = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('nullable-nested-out'))
                .withOptions(options).build().generate().files()
        def index = files.find { it.path().endsWith("GraphQLGeneratedBindingsIndex.${extension}") }.content()

        expect:
        index.contains('Thread.')
        compiler.assertCompiles(files)

        where:
        language        | extension | compiler
        Language.JAVA   | 'java'    | new JavaInMemoryCompiler()
        Language.GROOVY | 'groovy'  | new GroovyInMemoryCompiler()
    }

    def "the generated Groovy binding index compiles when Groovy spells the getter of a field otherwise: #type"() {
        given:
        Path schema = Files.writeString(dir.resolve("capital-${System.nanoTime()}.graphqls"),
                "directive @hidden on FIELD_DEFINITION\n${types}\ntype Query { box: Box }\n")
        def options = Options.builder().packageName('example.generated').language(Language.GROOVY)
                .resolverPackage('example.bindings').directiveAnnotations(['hidden': 'java.lang.Deprecated']).generateBindingIndex(true).build()

        when:
        def files = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve("capital-out-${System.nanoTime()}"))
                .withOptions(options).build().generate().files()

        then:
        files.find { it.path().endsWith('GraphQLGeneratedBindingsIndex.groovy') } != null
        new GroovyInMemoryCompiler().assertCompiles(files)

        where:
        type                  | types
        'capital letters'     | 'type Box { Upper: String X: String URL: String Return2: Int }'
        'a second capital'    | 'type Box { aB: String iOSVersion: String }'
        'guarded fields'      | 'type Box { Upper: String @hidden aB: String @hidden URL: String @hidden }'
        'an interface'        | 'interface Shape { Upper: String aB: String }\ntype Box implements Shape { Upper: String aB: String }'
    }

    def "a contract template cannot overwrite the fixed generated index class"() {
        given:
        Path schema = Files.writeString(dir.resolve('collision.graphqls'), 'type Query { search: String }')
        def options = Options.builder().packageName('example.generated')
                .contractNameTemplate('GraphQLGeneratedBindingsIndex').generateBindingIndex(true).build()

        when:
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('collision-out'))
                .withOptions(options).build().generate()
        def collision = result.diagnostics().find { it.code() == Diagnostic.NAME_COLLISION }

        then:
        collision != null
        collision.message().contains('GraphQLGeneratedBindingsIndex')
        collision.message().contains('generated binding index')
        collision.message().contains('resolver contract')
        result.files().empty
    }

    def "a mapped scalar class with a lowercase simple name is emitted without guessing a nested type"() {
        given:
        Path schema = Files.writeString(dir.resolve('lower.graphqls'), 'scalar Money\ntype Query { price: Money }')
        def options = Options.builder().packageName('example.generated').language(Language.JAVA)
                .typeMappings([Money: 'example.types.money']).generateBindingIndex(true).build()

        when:
        def files = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('lower-out'))
                .withOptions(options).build().generate().files()
        def index = files.find { it.path().endsWith('GraphQLGeneratedBindingsIndex.java') }

        then:
        index.content().contains('import example.types.money;')
        index.content().contains('money.class')
    }

    def "the expected manifest names a nested mapped scalar by its binary name like the runtime index"() {
        given:
        Path schema = Files.writeString(dir.resolve('nested.graphqls'), 'scalar Entry\ntype Query { entry: Entry }')
        def options = Options.builder().packageName('example.generated').language(Language.JAVA)
                .resolverPackage('example.bindings').typeMappings([Entry: 'java.util.Map.Entry']).generateBindingIndex(true).build()

        when:
        def files = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('nested-out'))
                .withOptions(options).build().generate().files()
        def manifest = files.find { it.path().endsWith('binding-index.expected') }.content()

        then:
        manifest.contains('Entry -> scalar-assumption ; ' + Map.Entry.name + ' ;')
        !manifest.contains('java.util.Map.Entry')
    }

    def "a Kotlin index registers a boxed mapped scalar as its wrapper class"() {
        given:
        Path schema = Files.writeString(dir.resolve('boxed.graphqls'), 'scalar Count\ntype Query { total: Count }')
        def options = Options.builder().packageName('example.generated').language(Language.KOTLIN)
                .typeMappings([Count: 'java.lang.Integer']).generateBindingIndex(true).build()

        when:
        def files = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('boxed-out'))
                .withOptions(options).build().generate().files()
        def index = files.find { it.path().endsWith('GraphQLGeneratedBindingsIndex.kt') }

        then:
        index.content().contains('Int::class.javaObjectType')
    }
}

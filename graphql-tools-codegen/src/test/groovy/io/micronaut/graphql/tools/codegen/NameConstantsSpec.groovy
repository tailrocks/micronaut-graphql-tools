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

import io.micronaut.graphql.tools.codegen.golden.Determinism
import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.graphql.tools.codegen.golden.GroovyInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.KotlinBatch
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path

class NameConstantsSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''type Query {
  pet(id: ID!, fooBar: String): Pet
}

interface Node {
  id: ID!
}

type Pet implements Node {
  id: ID!
  v2Api: String
  HTTPStatus: Int
}

input PetInput {
  fooBar: String
}

enum Color { RED }

union Thing = Pet

scalar Date
'''

    static final Map<String, String> MAPPINGS = [Date: 'java.time.LocalDate']

    static final String EXTERNAL_SCHEMA = 'type Query { external: External }\ntype External { value: String }'
    static final String TYPE_FIELD_SCHEMA = 'type Query { hello: String }\ntype Pet { type: String }\ntype Film { type: String }'
    static final String UNDERSCORE_SCHEMA = 'type Query { value: _ }\nscalar _'

    /** The Kotlin rows of the spec, compiled by one kotlinc call; each case has a package of its own. */
    static final KotlinBatch KOTLIN = new KotlinBatch()
            .add('external') {
                KotlinBatch.generate(EXTERNAL_SCHEMA, Options.builder().packageName('com.example.k1').language(Language.KOTLIN)
                        .nameConstants(NameConstants.TYPES).typeMappings([External: 'java.lang.Object']).build())
            }
            .add('underscore') {
                KotlinBatch.generate(UNDERSCORE_SCHEMA, Options.builder().packageName('com.example.k2').language(Language.KOTLIN)
                        .nameConstants(NameConstants.TYPES).typeMappings(['_': 'java.lang.String']).build())
            }
            .add('type-field') {
                KotlinBatch.generate(TYPE_FIELD_SCHEMA, Options.builder().packageName('com.example.k3').language(Language.KOTLIN).build())
            }

    def "the name classes of a schema compile in memory and match the golden snapshot"() {
        given:
        def files = generate(Options.builder().packageName('com.example').typeMappings(MAPPINGS), write('a.graphqls', SCHEMA))

        expect:
        new GoldenFiles().assertMatches('name-constants-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "the constants are the same for every order of the schema files"() {
        given:
        def files = [write('a.graphqls', SCHEMA), write('b.graphqls', 'enum Size { SMALL }')]

        expect:
        Determinism.assertDeterministic(files) { order -> generate(Options.builder().packageName('com.example').build(), *order) }
    }

    def "the type constant and the field constants are in upper snake case, and the name classes follow the types"() {
        when:
        def pet = generate(Options.builder().packageName('com.example').typeMappings(MAPPINGS), write('a.graphqls', SCHEMA))
                .find { it.path() == 'com/example/names/PetNames.java' }.content()

        then:
        pet.contains('    public static final String TYPE = "Pet";\n')
        pet.contains('    public static final String V2_API = "v2Api";\n')
        pet.contains('    public static final String HTTP_STATUS = "HTTPStatus";\n')
        pet.contains('    public static final String ID = "id";\n')
    }

    def "the names of the enums, the unions and the scalars share the class GraphQLTypeNames"() {
        when:
        def files = generate(Options.builder().packageName('com.example').typeMappings(MAPPINGS), write('a.graphqls', SCHEMA))
        def names = files.find { it.path() == 'com/example/names/GraphQLTypeNames.java' }.content()

        then:
        names.contains('public static final String COLOR = "Color";')
        names.contains('public static final String THING = "Thing";')
        names.contains('public static final String DATE = "Date";')
        !names.contains('PET')
    }

    def "TYPES puts every type name in GraphQLTypeNames and emits no class per type"() {
        when:
        def files = generate(Options.builder().packageName('com.example').nameConstants(NameConstants.TYPES).typeMappings(MAPPINGS),
                write('a.graphqls', SCHEMA))

        then:
        files*.path().findAll { it.endsWith('Names.java') } == ['com/example/names/GraphQLTypeNames.java']
        files.find { it.path() == 'com/example/names/GraphQLTypeNames.java' }.content().contains('String PET = "Pet";')
    }

    @Unroll
    def "TYPES includes externally mapped schema types in #language"() {
        when:
        def files = generate(Options.builder().packageName('com.example').language(language).nameConstants(NameConstants.TYPES)
                .typeMappings([External: 'java.lang.Object']).build(),
                write('mapped.graphqls', EXTERNAL_SCHEMA))
        def names = files.find { it.path() == "com/example/names/GraphQLTypeNames.${extension}" }.content()

        then:
        names.contains(declaration)
        !files*.path().any { it.startsWith('com/example/model/External.') }
        assertCompiles(language, files, 'external')

        where:
        language        | extension | declaration
        Language.JAVA   | 'java'    | 'String EXTERNAL = "External";'
        Language.KOTLIN | 'kt'      | 'const val EXTERNAL: String = "External"'
        Language.GROOVY | 'groovy'  | 'String EXTERNAL = "External";'
    }

    @Unroll
    def "the underscore schema name has a valid type constant identifier in #language"() {
        when:
        def files = generate(Options.builder().packageName('com.example').language(language).nameConstants(NameConstants.TYPES)
                .typeMappings(['_': 'java.lang.String']).build(),
                write('underscore.graphqls', UNDERSCORE_SCHEMA))
        def names = files.find { it.path() == "com/example/names/GraphQLTypeNames.${extension}" }.content()

        then:
        names.contains(declaration)
        assertCompiles(language, files, 'underscore')

        where:
        language        | extension | declaration
        Language.JAVA   | 'java'    | 'String UNDERSCORE = "_";'
        Language.KOTLIN | 'kt'      | 'const val UNDERSCORE: String = "_"'
        Language.GROOVY | 'groovy'  | 'String UNDERSCORE = "_";'
    }

    def "NONE emits no name class"() {
        expect:
        generate(Options.builder().packageName('com.example').nameConstants(NameConstants.NONE).typeMappings(MAPPINGS),
                write('a.graphqls', SCHEMA))*.path().findAll { it.contains('/names/') }.empty
    }

    def "a field whose constant collides with another field of its type is a diagnostic that names both"() {
        given:
        def schema = write('a.graphqls', 'type Query { hello: String }\ntype Pet { fooBar: String, foo_bar: String }')

        when:
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('com.example').build()).build().generate()

        then:
        result.hasErrors()
        result.files().empty
        def diagnostic = result.diagnostics().find { it.code() == Diagnostic.NAME_COLLISION }
        diagnostic.message().contains('FOO_BAR')
        diagnostic.message().contains("the field 'Pet.fooBar'")
        diagnostic.message().contains("the field 'Pet.foo_bar'")
    }

    @Unroll
    def "a field named type gets TYPE_FIELD, so that it does not clash with the type constant, in #language"() {
        when:
        def files = generate(Options.builder().packageName('com.example').language(language).build(),
                write('a.graphqls', TYPE_FIELD_SCHEMA))
        def pet = files.find { it.path() == "com/example/names/PetNames.${extension}" }.content()
        def film = files.find { it.path() == "com/example/names/FilmNames.${extension}" }.content()

        then:
        pet.contains(type)
        pet.contains(field)
        film.contains(field)
        assertCompiles(language, files, 'type-field')

        where:
        language        | extension | type                                     | field
        Language.JAVA   | 'java'    | 'String TYPE = "Pet";'                   | 'String TYPE_FIELD = "type";'
        Language.KOTLIN | 'kt'      | 'const val TYPE: String = "Pet"'         | 'const val TYPE_FIELD: String = "type"'
        Language.GROOVY | 'groovy'  | 'String TYPE = "Pet";'                   | 'String TYPE_FIELD = "type";'
    }

    def "the name classes of types with a field named type match the golden snapshot"() {
        given:
        def files = generate(Options.builder().packageName('com.example').build(),
                write('a.graphqls', 'type Query { hello: String }\ntype Pet { type: String, name: String }\ntype Film { type: String }'))

        expect:
        new GoldenFiles().assertMatches('name-constants-type-field', files.findAll { it.path().contains('/names/') })
    }

    def "the constant of a field named type is the same for every order of the schema files"() {
        given:
        def files = [write('a.graphqls', 'type Query { hello: String }\ntype Pet { type: String }'), write('b.graphqls', 'type Film { type: String }')]

        expect:
        Determinism.assertDeterministic(files) { order -> generate(Options.builder().packageName('com.example').build(), *order) }
    }

    def "a field named type and a field named typeField both generate TYPE_FIELD and the diagnostic names both"() {
        given:
        def schema = write('a.graphqls', 'type Query { hello: String }\ntype Pet { type: String, typeField: String }')

        when:
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('com.example').build()).build().generate()

        then:
        def message = result.diagnostics().find { it.code() == Diagnostic.NAME_COLLISION }.message()
        message.contains('TYPE_FIELD')
        message.contains("the field 'Pet.type'")
        message.contains("the field 'Pet.typeField'")
    }

    def "two shared names with one identifier collide in GraphQLTypeNames"() {
        given:
        def schema = write('a.graphqls', 'type Query { hello: String }\nenum HttpStatus { OK }\nscalar HTTP_STATUS')

        when:
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('com.example').typeMappings([HTTP_STATUS: 'java.lang.String']).build())
                .build().generate()

        then:
        def diagnostic = result.diagnostics().find { it.code() == Diagnostic.NAME_COLLISION }
        diagnostic.message().contains('HTTP_STATUS in the class com.example.names.GraphQLTypeNames')
    }

    private List<GeneratedFile> generate(Options.Builder options, Path... schemaFiles) {
        generate(options.build(), schemaFiles)
    }

    private List<GeneratedFile> generate(Options options, Path... schemaFiles) {
        GraphQLCodeGenerator.builder().withSchemaFiles(schemaFiles).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build().generate().files()
    }

    private Path write(String name, String text) {
        Files.writeString(dir.resolve(name), text)
    }

    private static void assertCompiles(Language language, List<GeneratedFile> files, String kotlinCase) {
        if (language == Language.JAVA) {
            new JavaInMemoryCompiler().assertCompiles(files)
        } else if (language == Language.KOTLIN) {
            KOTLIN.assertCompiles(kotlinCase)
        } else {
            new GroovyInMemoryCompiler().assertCompiles(files)
        }
    }
}

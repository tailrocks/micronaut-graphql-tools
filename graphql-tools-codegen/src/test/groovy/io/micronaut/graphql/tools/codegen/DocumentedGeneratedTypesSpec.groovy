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

import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.graphql.tools.codegen.golden.GroovyInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.KotlinBatch
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

/**
 * The generated types that the codegen guide states, in server mode, pinned by golden snapshots and compiled in Java, Kotlin
 * and Groovy: the default type of the JSON scalar without a mapping and the error of an unmapped custom scalar (#1285), the
 * shape of a {@code @oneOf} input and the constant names of an enum (#1278), and the ID scalar mapped through typeMappings
 * (#1280). The positive declarations of a scalar entry, of a Type.field entry, of a @oneOf input, of an enum constant and of
 * the ID scalar (with and without a mapping) are matched as whole declaration lines, because a substring such as 'String
 * body' also matches 'java.lang.String body'. The reserved-name message is checked for the field name and for the text
 * identifierMappings, as substrings. A change to one of these outputs fails here, and the snapshots are refreshed with
 * -PupdateGolden after the guide agrees.
 */
class DocumentedGeneratedTypesSpec extends Specification {

    @TempDir Path dir

    static final String DEFAULTS = '''scalar JSON

type Query {
  doc: Doc
  search(lookup: Lookup, pick: Pick, filter: Filter): [Doc]
}

type Doc {
  body: JSON
  mood: Mood!
}

input Filter {
  meta: JSON
}

input Lookup @oneOf {
  id: ID
  email: String
}

input Pick @oneOf {
  key: String!
  count: Int
}

enum Mood { ACTIVE, in_progress, camelCase, class }
'''

    static final String PAYLOAD = '''scalar Payload

type Query {
  doc: Doc
}

type Doc {
  body: Payload!
}
'''

    static final String ID_SCHEMA = '''type Query {
  item(key: ID!): Item
}

type Item {
  id: ID!
  parent: ID
}

input ItemInput {
  key: ID!
  others: [ID!]
}
'''

    static final String PAYLOAD_PAIR = '''scalar Payload

type Query {
  doc: Doc
}

type Doc {
  body: Payload!
  extra: Payload
}
'''

    static final String KEYWORD_FIELD = '''type Query {
  doc: Doc
}

type Doc {
  class: String
}
'''

    static final String KEYWORD_ARGUMENT = '''type Query {
  doc(class: String): Doc
}

type Doc {
  id: ID
}
'''

    static final Map<String, String> MOOD = ['Mood.class': 'CLASS_VALUE']

    def "the documented generated types match their golden snapshots and compile in Java, Kotlin and Groovy"() {
        given:
        def javaDefaults = generate(DEFAULTS, base().identifierMappings(MOOD).build())
        def kotlinDefaults = KotlinBatch.generate(DEFAULTS, base().identifierMappings(MOOD).language(Language.KOTLIN).build())
        def kotlin = new KotlinBatch()
                .add('defaults', { KotlinBatch.generate(DEFAULTS, base().packageName('com.example.defaults').identifierMappings(MOOD).language(Language.KOTLIN).build()) })
                .add('id', { KotlinBatch.generate(ID_SCHEMA, base().packageName('com.example.id').typeMappings([ID: 'java.util.UUID']).language(Language.KOTLIN).build()) })
        def groovyDefaults = generate(DEFAULTS, base().identifierMappings(MOOD).language(Language.GROOVY).build())
        def javaId = generate(ID_SCHEMA, base().typeMappings([ID: 'java.util.UUID']).build())
        def kotlinId = KotlinBatch.generate(ID_SCHEMA, base().typeMappings([ID: 'java.util.UUID']).language(Language.KOTLIN).build())
        def groovyId = generate(ID_SCHEMA, base().typeMappings([ID: 'java.util.UUID']).language(Language.GROOVY).build())

        expect: 'the JSON scalar without a mapping is Object (Kotlin Any), and an unmapped custom scalar is the error unmapped-scalar'
        content(javaDefaults, 'model/Doc.java').contains('Object body')
        content(javaDefaults, 'model/Filter.java').contains('Object meta')
        def unmapped = run(PAYLOAD, base().build()).diagnostics().find { it.code() == Diagnostic.UNMAPPED_SCALAR }
        unmapped.severity() == Diagnostic.Severity.ERROR
        unmapped.message().contains('typeMappings.Payload')
        declares(content(generate(PAYLOAD, base().typeMappings([Payload: 'java.lang.String']).build()), 'model/Doc.java'), 'String body')
        declares(content(generate(PAYLOAD, base().typeMappings([Payload: 'com.example.hand.Payload']).build()), 'model/Doc.java'), 'Payload body')
        declares(content(generate(DEFAULTS, base().identifierMappings(MOOD).typeMappings([JSON: 'java.lang.String']).build()), 'model/Doc.java'), '@Nullable String body,')

        and: 'the Kotlin and the Groovy output of the two Payload entries is the same as the Java output'
        declares(content(KotlinBatch.generate(PAYLOAD, base().typeMappings([Payload: 'java.lang.String']).language(Language.KOTLIN).build()), 'model/Doc.kt'), 'public val body: String,')
        declares(content(generate(PAYLOAD, base().typeMappings([Payload: 'java.lang.String']).language(Language.GROOVY).build()), 'model/Doc.groovy'), 'final String body;')
        declares(content(KotlinBatch.generate(PAYLOAD, base().typeMappings([Payload: 'com.example.hand.Payload']).language(Language.KOTLIN).build()), 'model/Doc.kt'), 'public val body: Payload,')
        declares(content(generate(PAYLOAD, base().typeMappings([Payload: 'com.example.hand.Payload']).language(Language.GROOVY).build()), 'model/Doc.groovy'), 'final Payload body;')

        and: 'an entry Type.field maps that one field and wins over the entry by name; the other fields keep the entry by name'
        def fieldEntry = generate(PAYLOAD_PAIR, base().typeMappings([Payload: 'com.example.hand.Payload', 'Doc.body': 'java.lang.String']).build())
        declares(content(fieldEntry, 'model/Doc.java'), 'String body,')
        declares(content(fieldEntry, 'model/Doc.java'), '@Nullable Payload extra')
        !content(fieldEntry, 'model/Doc.java').contains('Payload body')

        and: 'an entry Type.field of ID maps one field of the type, and the other ID positions keep String'
        def idField = generate(ID_SCHEMA, base().typeMappings(['Item.id': 'java.util.UUID']).build())
        declares(content(idField, 'model/Item.java'), 'UUID id,')
        declares(content(idField, 'model/Item.java'), '@Nullable String parent')
        declares(content(idField, 'model/ItemInput.java'), 'String key,')

        and: 'a keyword field or argument without an identifierMappings entry fails with reserved-name, and the message names identifierMappings'
        def keywordField = run(KEYWORD_FIELD, base().build()).diagnostics().find { it.code() == Diagnostic.RESERVED_NAME }
        keywordField.severity() == Diagnostic.Severity.ERROR
        keywordField.message().contains('Doc.class')
        keywordField.message().contains('identifierMappings')
        def keywordArgument = run(KEYWORD_ARGUMENT, base().build()).diagnostics().find { it.code() == Diagnostic.RESERVED_NAME }
        keywordArgument.severity() == Diagnostic.Severity.ERROR
        keywordArgument.message().contains('identifierMappings')

        and: 'a @oneOf input is a plain input with nullable members, and a non-null member stays non-null, with no diagnostic'
        declares(content(javaDefaults, 'model/Lookup.java'), '@Nullable String id,')
        declares(content(javaDefaults, 'model/Lookup.java'), '@Nullable String email')
        declares(content(javaDefaults, 'model/Pick.java'), 'String key,')
        !content(javaDefaults, 'model/Pick.java').contains('@Nullable String key')
        run(DEFAULTS, base().identifierMappings(MOOD).build()).diagnostics().isEmpty()

        and: 'enum constants keep their SDL names; a keyword without its identifierMappings entry is the error reserved-name'
        declares(content(javaDefaults, 'model/Mood.java'), 'in_progress,')
        declares(content(javaDefaults, 'model/Mood.java'), 'camelCase,')
        declares(content(javaDefaults, 'model/Mood.java'), 'CLASS_VALUE')
        declares(content(javaDefaults, 'model/Mood.java'), '@GraphQLField("class")')
        run(DEFAULTS, base().build()).diagnostics().any { it.code() == Diagnostic.RESERVED_NAME && it.severity() == Diagnostic.Severity.ERROR }

        and: 'typeMappings.ID replaces the class at every ID position, and with no entry ID is String'
        declares(content(javaId, 'model/ItemInput.java'), 'UUID key,')
        declares(content(javaId, 'model/ItemInput.java'), '@Nullable List<UUID> others')
        declares(content(kotlinId, 'model/ItemInput.kt'), 'public val key: UUID,')
        declares(content(groovyId, 'model/ItemInput.groovy'), 'UUID key;')
        declares(content(generate(ID_SCHEMA, base().build()), 'model/ItemInput.java'), 'String key,')

        and: 'the generated output of every case equals its golden snapshot'
        new GoldenFiles().assertMatches('doc-claim-defaults-java', javaDefaults)
        new GoldenFiles().assertMatches('doc-claim-defaults-kotlin', kotlinDefaults)
        new GoldenFiles().assertMatches('doc-claim-defaults-groovy', groovyDefaults)
        new GoldenFiles().assertMatches('doc-claim-id-java', javaId)
        new GoldenFiles().assertMatches('doc-claim-id-kotlin', kotlinId)
        new GoldenFiles().assertMatches('doc-claim-id-groovy', groovyId)

        and: 'the generated sources compile'
        new JavaInMemoryCompiler().assertCompiles(javaDefaults)
        new JavaInMemoryCompiler().assertCompiles(javaId)
        new GroovyInMemoryCompiler().assertCompiles(groovyDefaults)
        new GroovyInMemoryCompiler().assertCompiles(groovyId)
        kotlin.assertCompiles('defaults')
        kotlin.assertCompiles('id')
    }

    private static Options.Builder base() {
        Options.builder().packageName('com.example')
    }

    private static String content(List<GeneratedFile> files, String path) {
        def file = files.find { it.path().endsWith('/' + path) }
        assert file != null: "No generated file ends with ${path}: ${files*.path()}"
        file.content()
    }

    private static boolean declares(String source, String declaration) {
        source.readLines()*.trim().contains(declaration)
    }

    private List<GeneratedFile> generate(String schema, Options options) {
        def result = run(schema, options)
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty(): result.diagnostics().toString()
        result.files()
    }

    private GenerationResult run(String schema, Options options) {
        Path file = Files.writeString(Files.createTempFile(dir, 'schema', '.graphqls'), schema)
        GraphQLCodeGenerator.builder().withSchemaFiles(file).withOutputDirectory(Files.createTempDirectory(dir, 'out'))
                .withOptions(options).build().generate()
    }
}

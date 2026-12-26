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
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/**
 * The line separator U+2028, the paragraph separator U+2029 and the next line character U+0085 are source characters of GraphQL
 * text. A string literal of the output has to spell them as escapes.
 */
class LineSeparatorLiteralSpec extends Specification {

    static final String LS = String.valueOf(0x2028 as char)
    static final String PS = String.valueOf(0x2029 as char)
    static final String NEL = String.valueOf(0x85 as char)
    static final String TEXT = "one${LS}two${PS}three${NEL}four"

    @TempDir Path dir

    def "an annotation placeholder with line separators compiles in #language output"() {
        given:
        def schema = Files.writeString(dir.resolve('schema.graphqls'), "type Query { old: String @deprecated(reason: \"${TEXT}\") }\n")
        def options = Options.builder().packageName('com.example').language(language)
                .directiveAnnotations([deprecated: 'com.example.Legacy("{{reason}}")']).build()

        when:
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(dir.resolve('unused')).withOptions(options)
                .withSchemaFiles([schema]).build().generate()
        def files = result.files() + [new GeneratedFile("com/example/Legacy.${extension}", stub)]

        then:
        compiler.assertCompiles(files)
        files.any { it.content().contains('one\\u2028two\\u2029three\\u0085four') }

        where:
        language        | extension | compiler                     | stub
        Language.JAVA   | 'java'    | new JavaInMemoryCompiler()   | 'package com.example;\npublic @interface Legacy { String value(); }\n'
        Language.GROOVY | 'groovy'  | new GroovyInMemoryCompiler() | 'package com.example\n\n@interface Legacy { String value() }\n'
    }

    def "a client of style #style sends a document with a separator as written, under the hash of that document"() {
        given:
        Files.writeString(dir.resolve('schema.graphqls'), 'type Query { echo(word: String): String }\n')
        Files.createDirectories(dir.resolve('ops'))
        Files.writeString(dir.resolve('ops/echo.graphql'), "query Echo(\$word: String = \"${TEXT}\") { echo(word: \$word) }\n")
        def options = Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(style).build()

        when:
        def generated = GraphQLCodeGenerator.builder().withOutputDirectory(dir.resolve('unused')).withOptions(options)
                .withSchemaDirectory(dir).build().generate()
        def compiled = ClientCompilation.plain(Files.createTempDirectory(dir, 'classes'), generated.files())

        then:
        compiled.success

        when:
        def request = generated.files().find { it.content().contains(' DOCUMENT = ') }.path() - '.java'
        def type = compiled.isolated().loadClass(request.replace('/', '.'))
        String document = type.getField('DOCUMENT').get(null)

        then:
        document.contains(TEXT)
        type.getField('HASH').get(null) == MessageDigest.getInstance('SHA-256').digest(document.getBytes(StandardCharsets.UTF_8)).encodeHex().toString()

        where:
        style << [ClientStyle.DEFAULT, ClientStyle.APOLLO_LEGACY]
    }
}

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
import io.micronaut.graphql.tools.codegen.golden.KotlinBatch
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll


import java.nio.file.Files
import java.nio.file.Path

/**
 * The width of a model constructor in Kotlin and Groovy (#923): the widest accepted type compiles, and the first one over is the error
 * {@code model-too-wide}. A Kotlin data class is limited by its generated {@code copy$default} method; a Groovy class has a tuple
 * constructor in both model styles, so the style does not exempt it, and a Kotlin bean has one only with {@code beanConstructor} {@code ALL_ARGS}.
 */
class ModelWidthSpec extends Specification {

    @TempDir Path dir

    /** The widest Kotlin classes that must load, compiled and loaded by one kotlinc call; each case has a package of its own. */
    static final KotlinBatch KOTLIN = new KotlinBatch()
            .add('widest-of-strings', {
                KotlinBatch.generate("\ntype W {\n${fields(245, 'String')}\n}\n", kotlinOptions('com.example.w1'))
            }, 'com.example.w1.model.W')
            .add('bean-widest', {
                KotlinBatch.generate("\ntype W {\n${fields(254, 'String')}\n}\n", kotlinOptions('com.example.w3').toBuilder()
                        .modelStyle(ModelStyle.BEAN).beanConstructor(BeanConstructor.ALL_ARGS).build())
            }, 'com.example.w3.model.W')
            .add('widest-with-floats', {
                KotlinBatch.generate("\ntype W {\n${fields(124, 'Float!') + '\n  label: String'}\n}\n", kotlinOptions('com.example.w2'))
            }, 'com.example.w2.model.W')

    private static Options kotlinOptions(String packageName) {
        Options.builder().packageName(packageName).language(Language.KOTLIN).modelStyle(ModelStyle.RECORD).build()
    }

    def "a Kotlin data class includes copy masks, receiver and marker in its width"() {
        expect:
        !generate(Language.KOTLIN, ModelStyle.RECORD, fields(245, 'String')).files().isEmpty()
        KOTLIN.assertCompiles('widest-of-strings')
        def oversized = generate(Language.KOTLIN, ModelStyle.RECORD, fields(246, 'String'))
        oversized.files().isEmpty()
        oversized.diagnostics()*.code().contains(Diagnostic.MODEL_TOO_WIDE)
    }

    def "a Kotlin data class counts primitive slots and keeps nullable and list values as references"() {
        when: "all defaults cross the first mask and marker boundary"
        def oversized = generate(Language.KOTLIN, ModelStyle.RECORD, fields(125, 'Float!'))

        then:
        oversized.files().isEmpty()
        oversized.diagnostics()*.code().contains(Diagnostic.MODEL_TOO_WIDE)

        and: "the largest one-slot shape loads"
        !generate(Language.KOTLIN, ModelStyle.RECORD, fields(124, 'Float!') + '\n  label: String').files().isEmpty()
        KOTLIN.assertCompiles('widest-with-floats')
        !wide(Language.KOTLIN, ModelStyle.RECORD, fields(125, 'Float'))
    }

    def "mapped Kotlin Long and Double values use two slots unless nullable"() {
        given:
        def definitions = 'scalar WideLongJava\nscalar WideDoubleJava\nscalar WideLongKotlin\nscalar WideDoubleKotlin'
        def mappings = [WideLongJava: 'java.lang.Long', WideDoubleJava: 'java.lang.Double',
                        WideLongKotlin: 'kotlin.Long', WideDoubleKotlin: 'kotlin.Double']
        def fieldsWithMappedTypes = fields(121, 'Float!') + '''
  longJava: WideLongJava!
  doubleJava: WideDoubleJava!
  longKotlin: WideLongKotlin!
  doubleKotlin: WideDoubleKotlin!'''
        def nullableMappedTypes = fields(121, 'Float!') + '''
  longJava: WideLongJava
  doubleJava: WideDoubleJava
  longKotlin: WideLongKotlin
  doubleKotlin: WideDoubleKotlin'''

        expect:
        wide(Language.KOTLIN, ModelStyle.RECORD, fieldsWithMappedTypes, mappings, definitions)
        !wide(Language.KOTLIN, ModelStyle.RECORD, nullableMappedTypes, mappings, definitions)
    }

    def "a non-null Float in a Kotlin data class takes two JVM parameter slots"() {
        expect:
        !generate(Language.KOTLIN, ModelStyle.RECORD, fields(124, 'Float!') + '\n  label: String').files().isEmpty()
        KOTLIN.assertCompiles('widest-with-floats')
        wide(Language.KOTLIN, ModelStyle.RECORD, fields(125, 'Float!'))
        !wide(Language.KOTLIN, ModelStyle.RECORD, fields(125, 'Float'))
    }

    def "a Float field wrapped in a DataFetcherResult takes one slot"() {
        given:
        def body = fields(128, 'Float!')
        def selected = (1..128).collect { "W.f$it".toString() }

        expect:
        wide(Language.JAVA, ModelStyle.RECORD, body)
        !generateWrapped(Language.JAVA, body, selected).diagnostics()*.code().contains(Diagnostic.MODEL_TOO_WIDE)
    }

    def "a Kotlin bean has no constructor parameters, so it is not measured"() {
        expect:
        !wide(Language.KOTLIN, ModelStyle.BEAN, fields(300, 'String'))
    }

    def "a Java bean with beanConstructor ALL_ARGS is measured like a record"() {
        expect:
        !wide(Language.JAVA, ModelStyle.BEAN, fields(254, 'String'), [:], '', BeanConstructor.ALL_ARGS)
        wide(Language.JAVA, ModelStyle.BEAN, fields(255, 'String'), [:], '', BeanConstructor.ALL_ARGS)
        wide(Language.JAVA, ModelStyle.BEAN, fields(128, 'Float!'), [:], '', BeanConstructor.ALL_ARGS)
        !wide(Language.JAVA, ModelStyle.BEAN, fields(255, 'String'))
    }

    def "a Kotlin bean with beanConstructor ALL_ARGS counts its secondary constructor slots and no copy method"() {
        expect:
        !wide(Language.KOTLIN, ModelStyle.BEAN, fields(254, 'String'), [:], '', BeanConstructor.ALL_ARGS)
        KOTLIN.assertCompiles('bean-widest')
        wide(Language.KOTLIN, ModelStyle.BEAN, fields(255, 'String'), [:], '', BeanConstructor.ALL_ARGS)
        wide(Language.KOTLIN, ModelStyle.BEAN, fields(128, 'Float!'), [:], '', BeanConstructor.ALL_ARGS)
        !wide(Language.KOTLIN, ModelStyle.BEAN, fields(300, 'String'))
    }

    def "a Kotlin bean writes equals and toString as flat statements above 32 properties and as one expression up to 32"() {
        when:
        def flat = bean(33)
        def named = bean(32, '\n  length: String')
        def chained = bean(32)

        then:
        flat.contains('if (!Objects.equals(this.f1, other.f1))')
        flat.contains('= buildString {')
        flat.contains('append(this@W.f1)')
        !flat.contains('append(f1)')
        !flat.contains(' && ')
        named.contains('append(this@W.length)')
        !named.contains('append(length)')
        chained.contains('return Objects.equals(this.f1, other.f1) && ')
        !chained.contains('buildString')
    }

    def "a Kotlin record model above 32 properties is a data class that writes no equals override under the default options"() {
        given:
        def record = generate(Language.KOTLIN, ModelStyle.RECORD, fields(33, 'String')).files()
                .find { it.path().endsWith('model/W.kt') }.content()

        expect:
        record.contains('data class W(') && !record.contains('override fun equals')
    }

    @Unroll
    def "a Groovy #style class of 254 properties loads and one more is an error"() {
        given:
        def loader = new GroovyInMemoryCompiler().load(generate(Language.GROOVY, style, fields(254, 'String')).files())

        expect:
        loader.loadClass('com.example.model.W').getConstructors().collect { it.parameterCount }.max() == 254
        wide(Language.GROOVY, style, fields(255, 'String'))

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "the model width diagnostic counts only constructor components"() {
        given:
        def result = generate(Language.JAVA, ModelStyle.RECORD, fields(255, 'String') + '\n  extra(arg: String): String')

        expect:
        def diagnostic = result.diagnostics().find { it.code() == Diagnostic.MODEL_TOO_WIDE }
        diagnostic.message().contains('has 255 model components that take 255 JVM parameter slots')
    }

    private boolean wide(Language language, ModelStyle style, String body, Map mappings = [:], String definitions = '',
                         BeanConstructor constructor = BeanConstructor.NONE) {
        generate(language, style, body, mappings, definitions, constructor).diagnostics()*.code().contains(Diagnostic.MODEL_TOO_WIDE)
    }

    private String bean(int count, String extra = '') {
        generate(Language.KOTLIN, ModelStyle.BEAN, fields(count, 'String') + extra).files()
                .find { it.path().endsWith('model/W.kt') }.content()
    }

    private static String fields(int count, String type) {
        (1..count).collect { "  f$it: $type" }.join('\n')
    }

    private GenerationResult generateWrapped(Language language, String body, List<String> selected) {
        Path schema = Files.writeString(dir.resolve('schema.graphqls'), "type W {\n$body\n}\n")
        GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('com.example').language(language).modelStyle(ModelStyle.RECORD)
                        .dataFetcherResultFields(selected).build())
                .build().generate()
    }

    private GenerationResult generate(Language language, ModelStyle style, String body, Map mappings = [:], String definitions = '',
                                      BeanConstructor constructor = BeanConstructor.NONE) {
        Path schema = Files.writeString(dir.resolve('schema.graphqls'), "$definitions\ntype W {\n$body\n}\n")
        GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('com.example').language(language).modelStyle(style).beanConstructor(constructor)
                        .typeMappings(mappings).build())
                .build().generate()
    }
}

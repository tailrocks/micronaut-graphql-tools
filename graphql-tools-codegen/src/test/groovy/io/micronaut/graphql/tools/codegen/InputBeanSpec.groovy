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

import io.micronaut.core.annotation.Creator
import io.micronaut.core.annotation.Introspected
import io.micronaut.core.beans.BeanIntrospector
import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import io.micronaut.graphql.tools.input.ArgumentValue
import org.jspecify.annotations.Nullable
import spock.lang.Specification
import spock.lang.TempDir

import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.nio.file.Files
import java.nio.file.Path

/**
 * The option {@code inputStyle} BEAN in Java: a final class with private fields, getters and setters, a no-arg constructor and an
 * all-args constructor annotated {@code @Creator}, so that the runtime keeps the construction path of a record.
 */
class InputBeanSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''directive @admin on INPUT_FIELD_DEFINITION

"A book to add."
input BookInput {
  id: ID
  title: String!
  "How many copies."
  copies: Int!
  tags: [String!]
  note: String
  oldName: String @deprecated(reason: "Use title.")
  secret: String @admin
}

type Book {
  id: ID!
}

type Query {
  book(input: BookInput): Book
}
'''

    static final String CAPITALISED_INPUT = '''input BookInput {
  Title: String!
  aB: String
}

type Book {
  id: ID!
}

type Query {
  book(input: BookInput): Book
}
'''

    def "the inputs are beans that match the golden snapshot and compile"() {
        given:
        def files = generate(options())

        expect:
        new GoldenFiles().assertMatches('input-beans-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "with inputStyle BEAN, an input with capitalised fields is a bean that matches the golden snapshot and compiles"() {
        given:
        def files = generate(options(), CAPITALISED_INPUT)

        expect:
        new GoldenFiles().assertMatchesOnly('input-bc70-bean-java', files, 'com/example/model/BookInput.java')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "an input bean is a final introspected class with private fields and a getter and a setter for each field in schema order"() {
        given:
        def input = load().loadClass('com.example.model.BookInput')

        expect:
        !input.isRecord()
        Modifier.isFinal(input.modifiers)
        input.isAnnotationPresent(Introspected)
        input.declaredFields*.name == ['id', 'title', 'copies', 'tags', 'note', 'oldName', 'secret']
        input.declaredFields.every { Modifier.isPrivate(it.modifiers) }
        input.declaredMethods.findAll { it.name.startsWith('set') }*.name.sort() ==
                ['setCopies', 'setId', 'setNote', 'setOldName', 'setSecret', 'setTags', 'setTitle']
        input.getMethod('getCopies').returnType == int
        input.getMethod('getTags').annotatedReturnType.isAnnotationPresent(Nullable)
        !input.getMethod('getTitle').annotatedReturnType.isAnnotationPresent(Nullable)
    }

    def "the all-args constructor is the one that introspection selects, and the no-arg constructor is there for callers"() {
        given:
        def input = load().loadClass('com.example.model.BookInput')
        def creators = input.constructors.findAll { it.isAnnotationPresent(Creator) }
        def all = input.getConstructor(String, String, int, List, String, String, String)
        def made = all.newInstance('i1', 'Dune', 2, ['a'], null, null, 's')
        def empty = input.getConstructor().newInstance()

        expect:
        input.constructors.size() == 2
        creators == [all]
        !input.getConstructor().isAnnotationPresent(Creator)
        made.id == 'i1'
        made.title == 'Dune'
        made.copies == 2
        made.tags == ['a']
        made.secret == 's'
        empty.copies == 0
        empty.title == null
    }

    def "the setters change the state, and the equality is by value"() {
        given:
        def input = load().loadClass('com.example.model.BookInput')
        def one = input.getConstructor().newInstance()
        def two = input.getConstructor().newInstance()

        when:
        one.setTitle('Dune')
        two.setTitle('Dune')

        then:
        one == two
        one.hashCode() == two.hashCode()
        one.toString().startsWith('BookInput{id=null, title=Dune, copies=0')

        when:
        two.setCopies(3)

        then:
        one != two
    }

    def "a mapped directive annotation and a deprecation sit on the getter, and no other member carries the mapped annotation"() {
        given:
        def files = generate(options().toBuilder().directiveAnnotations([admin: 'com.example.Secured("ADMIN")']).build())
        def source = files.find { it.path() == 'com/example/model/BookInput.java' }.content()

        expect:
        source =~ /(?s)@Secured\("ADMIN"\)\s+public final @Nullable String getSecret\(\)/
        source.count('@Secured') == 1
        source =~ /(?s)@Deprecated\s+public final @Nullable String getOldName\(\)/
    }

    def "a renamed input field keeps its SDL name on the private field and the accessors and constructors use the Java name"() {
        given:
        def files = generate(options().toBuilder().identifierMappings(['BookInput.title': 'heading']).build())
        def source = files.find { it.path() == 'com/example/model/BookInput.java' }.content()
        def input = load(files).loadClass('com.example.model.BookInput')

        expect:
        source.contains('@GraphQLField("title")')
        input.getDeclaredField('heading').getAnnotation(GraphQLField).value() == 'title'
        input.getMethod('getHeading').returnType == String
        input.getMethod('setHeading', String)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "an ArgumentValue field keeps its type in the field, the accessors and both constructors"() {
        given:
        def input = load(generate(options().toBuilder().inputOmission(InputOmission.ARGUMENT_VALUE).omissionFields(['BookInput.note']).build()))
                .loadClass('com.example.model.BookInput')
        def note = { it.genericReturnType }

        expect:
        note(input.getMethod('getNote')) instanceof ParameterizedType
        (note(input.getMethod('getNote')) as ParameterizedType).rawType == ArgumentValue
        input.getMethod('setNote', ArgumentValue)
        input.getConstructor(String, String, int, List, ArgumentValue, String, String)
        input.getConstructor().newInstance().note == ArgumentValue.omitted()
    }

    def "the creator parameters have the names of the introspected properties"() {
        given:
        def names = ['xAxis', 'eMail', 'iPhone', 'xUrl', 'Title', 'aB', 'AB1', 'URL']
        def files = generate(options(), "input Odd { ${names.collect { it + ': String' }.join(' ')} }\ntype Query { q(i: Odd): Int }\n")
        def compiled = ClientCompilation.checked(dir, files, [:], null)
        assert compiled.success: compiled.toString()
        def loader = compiled.loader()
        def introspection = BeanIntrospector.forClassLoader(loader).getIntrospection(loader.loadClass('com.example.model.Odd'))
        def arguments = introspection.constructorArguments*.name

        when:
        def made = introspection.instantiate(names as Object[])

        then:
        arguments == ['xAxis', 'eMail', 'iPhone', 'xUrl', 'title', 'AB', 'aB1', 'URL']
        introspection.beanProperties*.name.sort(false) == arguments.sort(false)
        arguments.collect { introspection.getRequiredProperty(it, String).get(made) } == names
    }

    def "a field whose creator parameter would be a Java keyword is reported"() {
        when:
        def result = run(options(), 'input Odd { New: String }\ntype Query { q(i: Odd): Int }\n')

        then:
        result.diagnostics()*.code() == [Diagnostic.RESERVED_NAME]
    }

    def "the binding index constructor of an input bean compiles against the all-args constructor"() {
        given:
        def files = generate(options().toBuilder().generateBindingIndex(true).build())

        expect:
        files.any { it.path().endsWith('GraphQLGeneratedBindingsIndex.java') }
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    // the runtime's selection of the generated constructor is checked by GeneratedInputConstructorSpec in graphql-tools
    def "the binding index lists the creator parameter names of the constructor, in its order, for a field whose name differs"() {
        given:
        def names = ['xAxis', 'Title', 'aB', 'AB1', 'URL']
        def files = generate(options().toBuilder().generateBindingIndex(true).build(),
                "input Odd { ${names.collect { it + ': String' }.join(' ')} }\ntype Query { q(i: Odd): Int }\n")
        def index = files.find { it.path().endsWith('GraphQLGeneratedBindingsIndex.java') }.content()
        def compiled = ClientCompilation.checked(dir, files, [:], null)
        assert compiled.success: compiled.toString()
        def loader = compiled.loader()
        def arguments = BeanIntrospector.forClassLoader(loader).getIntrospection(loader.loadClass('com.example.model.Odd'))
                .constructorArguments*.name
        def listed = (index =~ /(?s)registrar\.input\("Odd",.*?List\.of\(([^)]*)\)/)[0][1].split(/,\s*/)*.replace('"', '')

        expect:
        listed == arguments
        listed.contains('title')
        !listed.contains('Title')
    }

    def "an explicit RECORD writes the files of the default, and modelStyle BEAN does not turn an input into a bean"() {
        expect:
        generate(Options.builder().packageName('com.example').inputStyle(InputStyle.RECORD).build()) ==
                generate(Options.builder().packageName('com.example').build())
        load(generate(Options.builder().packageName('com.example').modelStyle(ModelStyle.BEAN)
                .beanConstructor(BeanConstructor.ALL_ARGS).build())).loadClass('com.example.model.BookInput').isRecord()
    }

    def "the compatibility preset writes the same files with and without the new defaults"() {
        expect:
        generate(Options.builder().packageName('com.example').compatibility(Compatibility.THIRD_PARTY_CODEGEN).build()) ==
                generate(Options.builder().packageName('com.example').compatibility(Compatibility.THIRD_PARTY_CODEGEN)
                        .beanConstructor(BeanConstructor.NONE).inputStyle(InputStyle.RECORD).build())
    }

    def "an enum field and mapped custom scalar fields keep their types in the fields, the accessors and the all-args constructor"() {
        given:
        def schema = '''scalar Instant
scalar Money

enum Level { LOW HIGH }

input Alert {
  level: Level!
  at: Instant
  fee: Money!
}

type Query {
  alert(input: Alert): Int
}
'''
        def mapped = options().toBuilder().typeMappings([Instant: 'java.time.Instant', Money: 'java.math.BigDecimal']).build()
        def loader = load(generate(mapped, schema))
        def alert = loader.loadClass('com.example.model.Alert')
        def level = loader.loadClass('com.example.model.Level')
        def made = alert.getConstructor(level, java.time.Instant, java.math.BigDecimal)
                .newInstance(level.enumConstants[1], java.time.Instant.EPOCH, java.math.BigDecimal.ONE)

        expect:
        alert.getMethod('getLevel').returnType == level
        alert.getMethod('setLevel', level)
        alert.getMethod('getAt').returnType == java.time.Instant
        alert.getMethod('getFee').returnType == java.math.BigDecimal
        alert.getMethod('setFee', java.math.BigDecimal)
        made.level == level.enumConstants[1]
        made.at == java.time.Instant.EPOCH
        made.fee == java.math.BigDecimal.ONE
        alert.getConstructor().newInstance().level == null
    }

    def "with inputStyle BEAN the model package that holds the input beans is not null-marked"() {
        given:
        def files = generate(options())

        expect:
        files.find { it.path() == 'com/example/model/package-info.java' }.content() == 'package com.example.model;\n'
        files.find { it.path() == 'com/example/model/BookInput.java' }.content().contains('private @Nullable String id;')
        files.find { it.path() == 'com/example/model/BookInput.java' }.content().contains('public boolean equals(@Nullable Object other)')
        generate(Options.builder().packageName('com.example').build()).find { it.path() == 'com/example/model/package-info.java' }.content()
                .startsWith('@NullMarked')
    }

    def "the output is deterministic"() {
        expect:
        generate(options()) == generate(options())
    }

    // The golden input-beans-java has no ArgumentValue, unlike input-beans-kotlin and input-beans-groovy: these options leave inputOmission at its
    // default NONE, while the Kotlin and Groovy specs (and the Java bean suite) set inputOmission=ARGUMENT_VALUE with omissionFields BookInput.note (#1406).
    private static Options options() {
        Options.builder().packageName('com.example').inputStyle(InputStyle.BEAN).build()
    }

    private ClassLoader load(List<GeneratedFile> files = generate(options())) {
        new JavaInMemoryCompiler().load(files)
    }

    private GenerationResult run(Options options, String schema) {
        Path file = Files.writeString(dir.resolve('schema.graphqls'), schema)
        GraphQLCodeGenerator.builder().withSchemaFiles(file).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build().generate()
    }

    private List<GeneratedFile> generate(Options options, String schema = SCHEMA) {
        def result = run(options, schema)
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty(): result.diagnostics().toString()
        result.files()
    }
}

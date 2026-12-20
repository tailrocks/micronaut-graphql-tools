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

import io.micronaut.core.annotation.AccessorsStyle
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.graphql.tools.codegen.golden.GroovyInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

/**
 * The option interfaceAccessors: the accessor names of an object type that interfaceTypes generates as an interface, independent of
 * modelStyle.
 */
class InterfaceAccessorsSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''directive @open on OBJECT

interface Node {
  id: ID!
}

"A country that a hand-written class wraps."
type Country @open {
  id: ID!
  name: String!
  alpha2: String!
  active: Boolean!
  nickname: String
  tags: [String!]!
  "Has an argument, so a type contract resolves it."
  neighbours(first: Int): [Country!]!
}

type Item implements Node {
  id: ID!
  label: String!
  active: Boolean!
}

type Query {
  countries: [Country!]!
  items: [Item!]!
}
'''

    static final String FLUENT_RECORD = '''package com.example.app;

import com.example.model.Country;

import java.util.List;

public record CountryRecord(String id, String name, String alpha2, boolean active, String nickname, List<String> tags) implements Country {
}
'''

    static final String BEAN_CLASS = '''package com.example.app;

import com.example.model.Country;

import java.util.List;

public final class CountryBean implements Country {

    @Override
    public String getId() {
        return "1";
    }

    @Override
    public String getName() {
        return "Spain";
    }

    @Override
    public String getAlpha2() {
        return "ES";
    }

    @Override
    public boolean getActive() {
        return true;
    }

    @Override
    public String getNickname() {
        return null;
    }

    @Override
    public List<String> getTags() {
        return List.of();
    }
}
'''

    def "FLUENT under the BEAN model style writes id() with the accessor style, keeps the models beans and matches the golden snapshot"() {
        given:
        def files = generate(SCHEMA, base(ModelStyle.BEAN, InterfaceAccessors.FLUENT))
        def compiler = new JavaInMemoryCompiler()
        def sources = files + new GeneratedFile('com/example/app/CountryRecord.java', FLUENT_RECORD)

        expect:
        new GoldenFiles().assertMatches('interface-accessors-fluent-java', files)
        compiler.assertCompiles(sources)
        def loader = compiler.load(sources)
        def country = loader.loadClass('com.example.model.Country')
        country.isInterface()
        country.isAnnotationPresent(Introspected)
        country.getAnnotation(AccessorsStyle).readPrefixes() == [''] as String[]
        country.declaredMethods*.name as Set == ['id', 'name', 'alpha2', 'active', 'nickname', 'tags'] as Set
        country.isAssignableFrom(loader.loadClass('com.example.app.CountryRecord'))
        // an SDL interface and the models keep following the model style
        loader.loadClass('com.example.model.Node').declaredMethods*.name == ['getId']
        !loader.loadClass('com.example.model.Item').isInterface()
        loader.loadClass('com.example.model.Item').declaredMethods.any { it.name == 'getLabel' }
    }

    def "BEAN under the RECORD model style writes getX() with no accessor style, keeps the models records and matches the golden snapshot"() {
        given:
        def files = generate(SCHEMA, base(ModelStyle.RECORD, InterfaceAccessors.BEAN))
        def compiler = new JavaInMemoryCompiler()
        def sources = files + new GeneratedFile('com/example/app/CountryBean.java', BEAN_CLASS)

        expect:
        new GoldenFiles().assertMatches('interface-accessors-bean-java', files)
        compiler.assertCompiles(sources)
        def loader = compiler.load(sources)
        def country = loader.loadClass('com.example.model.Country')
        country.isInterface()
        country.isAnnotationPresent(Introspected)
        !country.isAnnotationPresent(AccessorsStyle)
        // a boolean is getActive(), the name that the BEAN model style writes
        country.declaredMethods*.name as Set == ['getId', 'getName', 'getAlpha2', 'getActive', 'getNickname', 'getTags'] as Set
        country.isAssignableFrom(loader.loadClass('com.example.app.CountryBean'))
        loader.loadClass('com.example.model.Node').declaredMethods*.name == ['id']
        loader.loadClass('com.example.model.Item').isRecord()
    }

    def "FOLLOW_MODEL_STYLE is the default, and the other two values differ from it only by the style that they name"() {
        given:
        def generated = { Options options -> generate(SCHEMA, options) }

        expect:
        generated(base(model, InterfaceAccessors.FOLLOW_MODEL_STYLE)) == generated(Options.builder().packageName('com.example')
                .interfaceTypes(['@open']).modelStyle(model).build())
        generated(base(model, same)) == generated(base(model, InterfaceAccessors.FOLLOW_MODEL_STYLE))
        generated(base(model, other)) != generated(base(model, InterfaceAccessors.FOLLOW_MODEL_STYLE))

        where:
        model             | same                       | other
        ModelStyle.BEAN   | InterfaceAccessors.BEAN    | InterfaceAccessors.FLUENT
        ModelStyle.RECORD | InterfaceAccessors.FLUENT  | InterfaceAccessors.BEAN
    }

    def "an object type that is not selected, and a sealed interface of the schema, are not affected"() {
        given:
        def options = base(ModelStyle.BEAN, InterfaceAccessors.FLUENT).toBuilder().interfaceTypes([]).build()
        def loader = new JavaInMemoryCompiler().load(generate(SCHEMA, options))

        expect:
        !loader.loadClass('com.example.model.Country').isInterface()
        loader.loadClass('com.example.model.Country').declaredMethods.any { it.name == 'getName' }
        loader.loadClass('com.example.model.Node').isSealed()
        loader.loadClass('com.example.model.Node').declaredMethods*.name == ['getId']
    }

    def "a selected type that implements an SDL interface with another style is an error that names both"() {
        given:
        def schema = SCHEMA.replace('type Country @open', 'type Country implements Node @open')

        when:
        def result = run(schema, base(model, accessors))

        then:
        result.files().empty
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            severity() == Diagnostic.Severity.ERROR
            code() == Diagnostic.INVALID_OPTION_COMBINATION
            optionName() == 'interfaceAccessors'
            message().contains("'Country'")
            message().contains("'Node'")
            message().contains(accessors.name())
        }

        where:
        model             | accessors
        ModelStyle.BEAN   | InterfaceAccessors.FLUENT
        ModelStyle.RECORD | InterfaceAccessors.BEAN
    }

    def "a selected type that implements an SDL interface of the same style generates and compiles"() {
        given:
        def schema = SCHEMA.replace('type Country @open', 'type Country implements Node @open')
        def files = generate(schema, base(model, accessors))

        expect:
        new JavaInMemoryCompiler().assertCompiles(files)

        where:
        model             | accessors
        ModelStyle.BEAN   | InterfaceAccessors.BEAN
        ModelStyle.RECORD | InterfaceAccessors.FLUENT
    }

    def "BEAN on an interface checks the getters like a bean model, and FLUENT does not"() {
        given:
        def schema = 'directive @open on OBJECT\ntype Country @open { name: String Name: String }\ntype Query { country: Country }\n'

        when:
        def bean = run(schema, base(ModelStyle.RECORD, InterfaceAccessors.BEAN).toBuilder().nameConstants(NameConstants.NONE).build())
        def fluent = run(schema, base(ModelStyle.BEAN, InterfaceAccessors.FLUENT).toBuilder().nameConstants(NameConstants.NONE).build())

        then:
        bean.files().empty
        bean.diagnostics()*.code() == [Diagnostic.NAME_COLLISION]
        bean.diagnostics()[0].message().contains('getName')
        fluent.diagnostics().empty
    }

    def "a Groovy interface keeps the getters unless FLUENT asks for id(), and a Groovy record implements the fluent one"() {
        given:
        def record = new GeneratedFile('com/example/app/CountryRecord.groovy', '''package com.example.app

import com.example.model.Country

record CountryRecord(String id, String name, String alpha2, boolean active, String nickname, List<String> tags) implements Country {
}
''')
        def compiler = new GroovyInMemoryCompiler()
        def followed = generate(SCHEMA, base(ModelStyle.BEAN, InterfaceAccessors.FOLLOW_MODEL_STYLE, Language.GROOVY))
        def fluent = generate(SCHEMA, base(ModelStyle.BEAN, InterfaceAccessors.FLUENT, Language.GROOVY))
        def bean = generate(SCHEMA, base(ModelStyle.RECORD, InterfaceAccessors.BEAN, Language.GROOVY))
        def country = { List<GeneratedFile> files -> files.find { it.path() == 'com/example/model/Country.groovy' }.content() }
        def loaded = compiler.load(fluent + record)

        expect:
        // Groovy has always declared the getters of a property, so the default is not touched
        country(followed).contains('String getId()')
        !country(followed).contains('AccessorsStyle')
        country(bean) == country(followed)
        country(fluent).contains('String id()')
        country(fluent).contains('readPrefixes')
        !country(fluent).contains('getId')
        loaded.loadClass('com.example.model.Country').isAssignableFrom(loaded.loadClass('com.example.app.CountryRecord'))
    }

    def "Kotlin interfaces declare properties whatever the option says"() {
        given:
        def kotlin = { InterfaceAccessors value -> generate(SCHEMA, base(ModelStyle.BEAN, value, Language.KOTLIN)) }

        expect:
        kotlin(InterfaceAccessors.FLUENT) == kotlin(InterfaceAccessors.FOLLOW_MODEL_STYLE)
        kotlin(InterfaceAccessors.BEAN) == kotlin(InterfaceAccessors.FOLLOW_MODEL_STYLE)
        kotlin(InterfaceAccessors.FLUENT).find { it.path() == 'com/example/model/Country.kt' }.content().contains('val id: String')
    }

    def "the generated binding index reads an interface with the accessor of its style"() {
        given:
        def options = { InterfaceAccessors value -> base(ModelStyle.BEAN, value).toBuilder().generateBindingIndex(true).build() }
        def index = { InterfaceAccessors value ->
            generate(SCHEMA, options(value)).find { it.path().endsWith('GraphQLGeneratedBindingsIndex.java') }.content()
        }

        expect:
        index(InterfaceAccessors.FLUENT).contains('value -> value.name()')
        index(InterfaceAccessors.FLUENT).contains('value -> value.getLabel()')
        index(InterfaceAccessors.FOLLOW_MODEL_STYLE).contains('value -> value.getName()')
    }

    def "the option is rejected in client mode, and accepted in server mode with every language"() {
        expect:
        Options.builder().packageName('com.example').mode(Mode.CLIENT).interfaceAccessors(InterfaceAccessors.FLUENT).build().validate()*.optionName() == ['interfaceAccessors']
        Options.builder().packageName('com.example').mode(Mode.CLIENT).build().validate().empty
        Language.values().every {
            Options.builder().packageName('com.example').language(it).interfaceAccessors(InterfaceAccessors.FLUENT).build().validate().empty
        }
    }

    private List<GeneratedFile> generate(String schema, Options options) {
        def result = run(schema, options)
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }

    private GenerationResult run(String schema, Options options) {
        Path file = Files.writeString(dir.resolve('schema.graphqls'), schema)
        GraphQLCodeGenerator.builder().withSchemaFiles(file).withOutputDirectory(dir.resolve('out')).withOptions(options).build().generate()
    }

    private static Options base(ModelStyle model, InterfaceAccessors accessors, Language language = Language.JAVA) {
        Options.builder().packageName('com.example').language(language).modelStyle(model).interfaceTypes(['@open']).interfaceAccessors(accessors).build()
    }
}

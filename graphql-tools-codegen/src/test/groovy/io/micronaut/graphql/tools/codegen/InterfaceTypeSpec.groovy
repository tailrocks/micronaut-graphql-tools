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
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir

import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.Path

class InterfaceTypeSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''directive @open on OBJECT

interface Node {
  id: ID!
}

"A record that a hand-written class wraps."
type Entity implements Node @open {
  id: ID!
  "The display name."
  name: String!
  nickname: String
  tags: [String!]!
  oldName: String @deprecated(reason: "Use name.")
  "Has an argument, so a type contract resolves it."
  related(first: Int): [Entity!]!
}

type Item implements Node {
  id: ID!
  label: String!
}

"A type that no interface or union lists."
type Document @open {
  title: String!
  pages: Int!
}

type Query {
  entities: [Entity!]!
  documents: [Document!]!
}
'''

    static final String HAND_WRITTEN = '''package com.example.app;

import com.example.model.Document;
import com.example.model.Entity;

import java.util.List;

public final class Wrapper implements Entity {

    private final String id;

    public Wrapper(String id) {
        this.id = id;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String name() {
        return "wrapped " + id;
    }

    @Override
    public String nickname() {
        return null;
    }

    @Override
    public List<String> tags() {
        return List.of();
    }

    @Override
    public String oldName() {
        return null;
    }

    public record Plain(String title, int pages) implements Document {
    }
}
'''

    static final String RECORD = '''package com.example.app;

import com.example.model.Entity;

import java.util.List;

public record Snapshot(String id, String name, String nickname, List<String> tags, String oldName) implements Entity {
}
'''

    static final String SEALED_RULE = '''package com.example.app;

import com.example.model.Node;

public final class Stranger implements Node {

    @Override
    public String id() {
        return "x";
    }
}
'''

    def "a selected object type is a non-sealed introspected interface, in both selector forms, and matches the golden snapshot"() {
        given:
        def byName = generate(SCHEMA, base().interfaceTypes(['Entity', 'Document']).build())
        def byDirective = generate(SCHEMA)

        expect:
        new GoldenFiles().assertMatches('interface-types-java', byDirective)
        new JavaInMemoryCompiler().assertCompiles(byDirective)
        byName == byDirective
        generate(SCHEMA, base().interfaceTypes(['Entity', '@open']).build()) == byDirective
    }

    def "the compiled interface keeps the sealed interface that it implements, and a type that nothing lists is a plain interface"() {
        given:
        def loader = load(generate(SCHEMA))
        def entity = loader.loadClass('com.example.model.Entity')
        def document = loader.loadClass('com.example.model.Document')
        def node = loader.loadClass('com.example.model.Node')

        expect:
        entity.isInterface()
        !entity.isSealed()
        !Modifier.isFinal(entity.modifiers)
        entity.interfaces*.simpleName == ['Node']
        node.isSealed()
        node.permittedSubclasses*.simpleName == ['Entity', 'Item']
        entity.isAnnotationPresent(Introspected)
        entity.getAnnotation(AccessorsStyle).readPrefixes() == [''] as String[]
        document.isInterface()
        !document.isSealed()
        document.interfaces.length == 0
        document.getAnnotation(AccessorsStyle).readPrefixes() == [''] as String[]
        !loader.loadClass('com.example.model.Item').isInterface()
    }

    def "a field with arguments is not an accessor, and the accessors keep the schema order, the boxed types and the deprecation"() {
        given:
        def entity = load(generate(SCHEMA)).loadClass('com.example.model.Entity')
        def methods = entity.declaredMethods.collectEntries { [(it.name): it] }

        expect:
        methods.keySet() == ['id', 'name', 'nickname', 'tags', 'oldName'] as Set
        methods.values().every { Modifier.isAbstract(it.modifiers) && it.parameterCount == 0 }
        methods.oldName.isAnnotationPresent(Deprecated)
        generate(SCHEMA).find { it.path() == 'com/example/model/Entity.java' }.content().contains('public non-sealed interface Entity extends Node {')
    }

    def "a hand-written class and a record implement the interface, and a class cannot implement the sealed interface"() {
        given:
        def files = generate(SCHEMA)
        def compiler = new JavaInMemoryCompiler()
        def sources = files + [new GeneratedFile('com/example/app/Wrapper.java', HAND_WRITTEN),
                               new GeneratedFile('com/example/app/Snapshot.java', RECORD)]

        expect:
        compiler.assertCompiles(sources)
        def loader = compiler.load(sources)
        def entity = loader.loadClass('com.example.model.Entity')
        entity.isAssignableFrom(loader.loadClass('com.example.app.Wrapper'))
        entity.isAssignableFrom(loader.loadClass('com.example.app.Snapshot'))
        loader.loadClass('com.example.model.Document').isAssignableFrom(loader.loadClass('com.example.app.Wrapper$Plain'))
        loader.loadClass('com.example.model.Node').isAssignableFrom(loader.loadClass('com.example.app.Wrapper'))

        when:
        def errors = compiler.compile(files + new GeneratedFile('com/example/app/Stranger.java', SEALED_RULE))

        then:
        errors.size() == 1
        errors[0].contains('Stranger.java')
        errors[0].contains('sealed')
    }

    static final String BEAN_CLASS = '''package com.example.app;

import com.example.model.Entity;

import java.util.List;

public final class BeanEntity implements Entity {

    private String id;

    public void setId(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public String getName() {
        return "bean " + id;
    }

    @Override
    public String getNickname() {
        return null;
    }

    @Override
    public List<String> getTags() {
        return List.of();
    }

    @Override
    public String getOldName() {
        return null;
    }
}
'''

    def "with the BEAN style the open interface has getX accessors, no accessor style, matches the golden snapshot and a hand-written class implements it"() {
        given:
        def files = generate(SCHEMA, base().interfaceTypes(['@open']).modelStyle(ModelStyle.BEAN).build())
        def compiler = new JavaInMemoryCompiler()
        def sources = files + new GeneratedFile('com/example/app/BeanEntity.java', BEAN_CLASS)

        expect:
        new GoldenFiles().assertMatches('interface-types-bean-java', files)
        compiler.assertCompiles(sources)
        def loader = compiler.load(sources)
        def entity = loader.loadClass('com.example.model.Entity')
        entity.isInterface()
        !entity.isSealed()
        entity.isAnnotationPresent(Introspected)
        !entity.isAnnotationPresent(AccessorsStyle)
        entity.declaredMethods*.name as Set == ['getId', 'getName', 'getNickname', 'getTags', 'getOldName'] as Set
        entity.isAssignableFrom(loader.loadClass('com.example.app.BeanEntity'))
        !loader.loadClass('com.example.model.Item').isInterface()
        loader.loadClass('com.example.model.Item').declaredMethods.any { it.name == 'getLabel' }
    }

    def "a directive that no object type applies is a warning that names the entry, and a type entry that is not an object type is one too"() {
        when:
        def result = run(SCHEMA, base().interfaceTypes(['@gone', '@open', 'Node']).build())

        then:
        result.diagnostics().collect { [it.severity(), it.code(), it.optionName()] } == [
                [Diagnostic.Severity.WARNING, Diagnostic.UNUSED_INTERFACE_TYPE, 'interfaceTypes.0'],
                [Diagnostic.Severity.WARNING, Diagnostic.UNUSED_INTERFACE_TYPE, 'interfaceTypes.2']]
        result.diagnostics()[0].message().contains("'@gone'")
    }

    def "a directive on an interface type or a union selects nothing"() {
        given:
        def schema = 'directive @open on OBJECT | INTERFACE | UNION\ninterface Node @open { id: ID! }\nunion Any @open = Item\n' +
                'type Item implements Node { id: ID! }\n'
        def result = run(schema, base().interfaceTypes(['@open']).build())

        expect:
        result.diagnostics().collect { it.code() } == [Diagnostic.UNUSED_INTERFACE_TYPE]
        !load(result.files()).loadClass('com.example.model.Item').isInterface()
    }

    def "a type-name suffix names an open interface by its schema name, and an SDL interface keeps no annotation"() {
        given:
        def files = generate(SCHEMA, base().interfaceTypes(['@open']).typeNameSuffix('Dto').build())
        def entity = files.find { it.path() == 'com/example/model/EntityDto.java' }.content()
        def node = files.find { it.path() == 'com/example/model/NodeDto.java' }.content()

        expect:
        entity =~ /@GraphQLType\(\s*name = "Entity"\s*\)/
        entity.contains('interface EntityDto')
        !node.contains('@GraphQLType')
    }

    private ClassLoader load(List<GeneratedFile> files) {
        new JavaInMemoryCompiler().load(files)
    }

    private List<GeneratedFile> generate(String schema, Options options = base().interfaceTypes(['@open']).build()) {
        def result = run(schema, options)
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }

    private GenerationResult run(String schema, Options options) {
        Path file = Files.writeString(dir.resolve('schema.graphqls'), schema)
        GraphQLCodeGenerator.builder().withSchemaFiles(file).withOutputDirectory(dir.resolve('out')).withOptions(options).build().generate()
    }

    private static Options.Builder base() {
        Options.builder().packageName('com.example')
    }
}

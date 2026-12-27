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
package io.micronaut.graphql.tools.binding

import graphql.schema.idl.SchemaParser
import io.micronaut.graphql.tools.binding.internal.model.AnnotationNames
import io.micronaut.graphql.tools.binding.internal.model.AnnotationView
import io.micronaut.graphql.tools.binding.internal.model.JClass
import io.micronaut.graphql.tools.binding.internal.model.JProperty
import io.micronaut.graphql.tools.binding.internal.model.TypeModel
import io.micronaut.graphql.tools.binding.internal.model.TypeRef
import io.micronaut.graphql.tools.binding.internal.rules.ResolverClassFindings
import io.micronaut.graphql.tools.binding.internal.schema.SchemaModel
import spock.lang.Shared
import spock.lang.Specification

import static io.micronaut.graphql.tools.binding.FakeMethods.method
import static io.micronaut.graphql.tools.binding.FakeMethods.ref

/** The input and enum rules of one resolver class, without a compiler and without a bean context. */
class InputBindingFindingsSpec extends Specification {

    static final String SDL = '''\
type Query {
  search(filter: Filter!, other: Filter): String
  count(n: Int, m: Int!, ids: [ID!]): String
  paint(color: Color): String
  tint: Color
  shade(inner: Wrapper): String
  omitted(a: String, b: String!): String
}
input Filter { text: String! }
input Wrapper { filter: Filter  size: Int }
enum Color { RED GREEN }
'''

    static final String ROOT = AnnotationNames.ROOT_RESOLVER
    static final STRING = ref('java.lang.String')

    @Shared
    SchemaModel schema = SchemaModel.load(new SchemaParser().parse(SDL)).get()

    private static AnnotationView view(List<String> names) {
        [has: { String it -> names.contains(it) }, stringValue: { String a, String m -> Optional.empty() },
         classValues: { String a, String m -> [] }] as AnnotationView
    }

    private static JProperty property(String name, TypeRef type = STRING) {
        [name: { name }, type: { type }, annotations: { view([]) }, accessorText: { 'get()' }] as JProperty
    }

    /** an input class: {@code settable} properties can be set, {@code readOnly} ones cannot */
    private static JClass input(String name, List<JProperty> settable, List<JProperty> readOnly = [], boolean introspected = true) {
        [name: { name }, kind: { JClass.Kind.CLASS }, introspected: { introspected }, annotations: { view([]) },
         writableProperties: { settable }, readableProperties: { settable + readOnly },
         isAssignableTo: { String it -> it == name }] as JClass
    }

    private static JClass anInterface(String name) {
        [name: { name }, kind: { JClass.Kind.INTERFACE }, isAssignableTo: { String it -> it == name }] as JClass
    }

    private static TypeModel modelOf(JClass... classes) {
        Map<String, JClass> byName = classes.collectEntries { [(it.name()): it] }
        [resolve: { TypeRef type ->
            byName.get(type.rawName()) ?: [name: { type.rawName() }, kind: { JClass.Kind.CLASS },
                                          isAssignableTo: { String it -> it == type.rawName() }] as JClass
        }] as TypeModel
    }

    private static JClass resolver(List methods) {
        [name: { 'a.R' }, annotations: { view([ROOT]) }, bindableMethods: { methods },
         supertypesAnnotatedWith: { String it -> [] }] as JClass
    }

    private List<String> check(List methods, JClass... classes) {
        ResolverClassFindings.check(schema, modelOf(classes), resolver(methods)).collect { it.code() + ' ' + it.coordinate() }
    }

    void "the class that a field returns for the query type is not read, so it needs no introspection: #sdl"() {
        given: 'the root resolvers serve the fields of the query type wherever it appears'
        def root = SchemaModel.load(new SchemaParser().parse(sdl)).get()
        def self = method('self', [:], [], ref('a.QueryRef'), 'a.R#self()')

        expect:
        ResolverClassFindings.check(root, modelOf(input('a.QueryRef', [], [], false)), resolver([self]))
                .collect { it.code() + ' ' + it.coordinate() } == []

        where:
        sdl << ['type Query { self: Query }', 'schema { query: Root }\ntype Root { self: Root }']
    }

    void "input-use snapshots retain the resolver field when a missing input property stops binding"() {
        given:
        def shared = SchemaModel.load(new SchemaParser().parse('''\
schema { query: Query }
type Query { rename(input: RenameInput!): String }
input RenameInput { id: Int! name: String! mutatedExtra: String! }
''')).get()
        def rename = method('rename', [:], [FakeModel.parameter('input', 'a.Dto')], STRING, 'a.R#rename(a.Dto)')

        when:
        def checked = ResolverClassFindings.checkClass(shared,
                modelOf(input('a.Dto', [property('id', ref('java.lang.Integer')), property('name')])), resolver([rename]), false)

        then:
        checked.inputUses().collect { [it.inputClass(), it.inputType(), it.resolverField(), it.member(), it.fields(), it.bindComplete()] } == [
                ['a.Dto', 'RenameInput', 'Query.rename', 'a.R#rename(a.Dto)', ['id', 'name', 'mutatedExtra'], false]
        ]
    }

    void "an unobserved external input use remains eligible for the conservative schema-shape inference"() {
        given:
        def shared = SchemaModel.load(new SchemaParser().parse('''\
schema { query: Query }
type Query { create(input: CreateInput!): String }
input CreateInput { name: String! }
input RenameInput { id: Int! name: String! }
''')).get()
        def create = method('create', [:], [FakeModel.parameter('input', 'a.Dto')], STRING, 'a.R#create(a.Dto)')

        when:
        def checked = ResolverClassFindings.checkClass(shared,
                modelOf(input('a.Dto', [property('id', ref('java.lang.Integer')), property('name')])), resolver([create]), false)

        then:
        checked.inputUses().collect { [it.inputType(), it.resolverField(), it.bindComplete()] } == [['CreateInput', 'Query.create', true]]
        checked.findings([]).findAll { it.code() == 'unmapped-input-property' }.empty
    }

    void "a CompletionStage argument is judged by what it wraps, and a Future argument is a wrong class that only the startup reports"() {
        given:
        def async = { String name, String wrapper -> [name: { name }, nameIsSynthetic: { false }, type: { ref(wrapper, ref('a.Filter')) },
                                                      annotations: { view([]) }] as io.micronaut.graphql.tools.binding.internal.model.JParameter }
        def search = { String wrapper -> method('search', [:], [async('filter', wrapper), FakeModel.parameter('other', 'a.Filter')],
                STRING, 'a.R#search(async,a.Filter)') }
        def notIntrospected = input('a.Filter', [property('text')], [], false)

        expect:
        check([search('java.util.concurrent.CompletionStage')], notIntrospected) == ['class-not-introspected Query.search']
        check([search('java.util.concurrent.CompletionStage')], input('a.Filter', [property('text'), property('extra')])) ==
                ['unmapped-input-property Filter.extra']

        and: 'the startup does not unwrap a Future, so Filter is never judged: incorrect-class-mapping on the argument'
        def future = anInterface('java.util.concurrent.Future')
        check([search('java.util.concurrent.Future')], notIntrospected, future) == []
        check([search('java.util.concurrent.Future')], input('a.Filter', [property('text'), property('extra')]), future) == []
    }
}

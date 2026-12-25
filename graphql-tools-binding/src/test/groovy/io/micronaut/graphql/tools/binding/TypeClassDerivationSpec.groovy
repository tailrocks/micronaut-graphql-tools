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
import io.micronaut.graphql.tools.binding.internal.model.JEnumConstant
import io.micronaut.graphql.tools.binding.internal.model.JMethod
import io.micronaut.graphql.tools.binding.internal.model.JParameter
import io.micronaut.graphql.tools.binding.internal.model.JProperty
import io.micronaut.graphql.tools.binding.internal.model.TypeModel
import io.micronaut.graphql.tools.binding.internal.model.TypeRef
import io.micronaut.graphql.tools.binding.internal.rules.TypeClassDerivation
import io.micronaut.graphql.tools.binding.internal.schema.SchemaModel
import spock.lang.Shared
import spock.lang.Specification

import static io.micronaut.graphql.tools.binding.FakeMethods.method
import static io.micronaut.graphql.tools.binding.FakeMethods.ref

/** The findings of a type class: its properties and the arguments of its {@code @GraphQLField} methods, without a compiler. */
class TypeClassDerivationSpec extends Specification {

    static final String SDL = '''\
schema { query: Query }
type Query { test: Test }
type Test {
  hello(n: Int): String
  both(n: Int): String
  writeOnly(n: Int): String
  arity(a: Int): String
  title(n: Int): String
  paint(color: Color): String
  search(filter: Filter): String
}
input Filter { text: String }
enum Color { RED GREEN }
'''

    static final String FIELD = AnnotationNames.FIELD
    static final TypeRef VOID = ref('void')

    @Shared
    SchemaModel schema = SchemaModel.load(new SchemaParser().parse(SDL)).get()

    private static AnnotationView view(Map<String, Map<String, String>> values = [:]) {
        [has: { String it -> values.containsKey(it) }, stringValue: { String a, String m -> Optional.ofNullable(values.get(a)?.get(m)) },
         stringValues: { String a, String m -> [] }, classValues: { String a, String m -> [] }] as AnnotationView
    }

    private static JProperty property(String name) {
        [name: { name }, fieldName: { name }, type: { ref('java.lang.String') }, annotations: { view() },
         accessorText: { 'get' + name.capitalize() + '()' }] as JProperty
    }

    private static JClass typeClass(List<JProperty> readable, List<JProperty> writable, List<JMethod> methods) {
        [name: { 'a.Test' }, kind: { JClass.Kind.CLASS }, annotations: { view() }, readableProperties: { readable },
         writableProperties: { writable }, bindableMethods: { methods }] as JClass
    }

    private static JClass inputClass(String name, List<String> settable) {
        def properties = settable.collect { property(it) }
        [name: { name }, kind: { JClass.Kind.CLASS }, introspected: { true }, annotations: { view() },
         writableProperties: { properties }, readableProperties: { properties },
         isAssignableTo: { String it -> it == name }] as JClass
    }

    private static JClass enumClass(String name, List<String> constants) {
        [name: { name }, kind: { JClass.Kind.ENUM }, introspected: { true }, annotations: { view() },
         enumConstants: { constants.collect { new JEnumConstant(it, view()) } },
         isAssignableTo: { String it -> it == name }] as JClass
    }

    private static TypeModel modelOf(JClass... classes) {
        Map<String, JClass> byName = classes.collectEntries { [(it.name()): it] }
        [resolve: { TypeRef type ->
            byName.get(type.rawName()) ?: [name: { type.rawName() }, kind: { JClass.Kind.CLASS },
                                          isAssignableTo: { String it -> it == type.rawName() }] as JClass
        }] as TypeModel
    }

    private static JParameter intParameter(String name) {
        [name: { name }, nameIsSynthetic: { false }, type: { FakeMethods.primitive('int') }, annotations: { view() }] as JParameter
    }

    /** a {@code @GraphQLField} method whose parameters are all primitive {@code int}s */
    private static JMethod fieldMethod(String name, String... parameterNames) {
        method(name, [(FIELD): [:]], parameterNames.collect { intParameter(it) }, ref('java.lang.String'),
                "a.Test#${name}()".toString())
    }

    private List<String> findings(JClass type, JClass... classes) {
        TypeClassDerivation.propertyFindings(schema, modelOf(classes), type, '', null).findings()
                .collect { it.finding().code() + ' ' + it.finding().coordinate() + ' @' + it.field() }
    }

    void "the argument of a method is bound: a primitive at a nullable argument is a finding"() {
        expect:
        findings(typeClass([], [], [fieldMethod('hello', 'n')])) == ['nullable-primitive Test.hello(n:) @Test.hello']
    }

    void "a method that a readable property of its name makes ambiguous is not walked"() {
        expect:
        findings(typeClass([property('both')], [property('both')], [fieldMethod('both', 'n')])) == []
    }

    void "a method that a write-only property of its name makes ambiguous is not walked, as the startup indexes write-only properties"() {
        expect:
        findings(typeClass([], [property('writeOnly')], [fieldMethod('writeOnly', 'n')])) == []
    }

    void "a method with more parameters than the field has arguments is not walked"() {
        expect:
        findings(typeClass([], [], [fieldMethod('arity', 'a', 'b')])) == []
    }

    void "a setter that renames its property binds no field of its own and is not walked"() {
        given:
        def rename = method('setName', [(FIELD): [value: 'title']], [intParameter('n')], VOID, 'a.Test#setName(int)')

        expect:
        findings(typeClass([property('name')], [property('name')], [rename])) == []
    }

    void "an input property that the input type lacks and an enum constant that the schema lacks are findings of the method"() {
        given:
        def paint = method('paint', [(FIELD): [:]], [FakeModel.parameter('color', 'a.Color')], ref('java.lang.String'), 'a.Test#paint(a.Color)')
        def search = method('search', [(FIELD): [:]], [FakeModel.parameter('filter', 'a.Filter')], ref('java.lang.String'), 'a.Test#search(a.Filter)')

        when:
        def result = TypeClassDerivation.propertyFindings(schema,
                modelOf(enumClass('a.Color', ['RED', 'GREEN', 'BLUE']), inputClass('a.Filter', ['text', 'extra'])),
                typeClass([], [], [paint, search]), '', null)

        then:
        result.findings().collect { [it.finding().code(), it.finding().coordinate(), it.field(), it.inputClass()] } == [
                ['unbound-enum-constant', 'a.Color#BLUE', 'Test.paint', null],
                ['unmapped-input-property', 'Filter.extra', 'Test.search', 'a.Filter']]
        result.inputUses().collect { [it.inputClass(), it.resolverField(), it.bindComplete()] } == [['a.Filter', 'Test.search', true]]
    }

    void "a binding failure of any member of the class hides the strict checks, as the startup throws it first"() {
        given:
        def search = method('search', [(FIELD): [:]], [FakeModel.parameter('filter', 'a.Filter')], ref('java.lang.String'), 'a.Test#search(a.Filter)')

        expect:
        findings(typeClass([], [], [search, fieldMethod('hello', 'n')]), inputClass('a.Filter', ['text', 'extra'])) ==
                ['nullable-primitive Test.hello(n:) @Test.hello']
    }

    void "a method with the wrong number of arguments is a failure of the class that the startup throws, so the strict checks are held back"() {
        given:
        def search = method('search', [(FIELD): [:]], [FakeModel.parameter('filter', 'a.Filter')], ref('java.lang.String'), 'a.Test#search(a.Filter)')

        expect:
        findings(typeClass([], [], [search, fieldMethod('arity', 'a', 'b')]), inputClass('a.Filter', ['text', 'extra'])) == []
    }

    void "a field that a property and a method both bind is a failure of the class that the startup throws, so the strict checks are held back"() {
        given:
        def search = method('search', [(FIELD): [:]], [FakeModel.parameter('filter', 'a.Filter')], ref('java.lang.String'), 'a.Test#search(a.Filter)')

        expect:
        findings(typeClass([property('both')], [property('both')], [search, fieldMethod('both', 'n')]), inputClass('a.Filter', ['text', 'extra'])) == []
    }

    void "a method that is skipped for a field that the schema lacks does not hold back the strict checks"() {
        given:
        def search = method('search', [(FIELD): [:]], [FakeModel.parameter('filter', 'a.Filter')], ref('java.lang.String'), 'a.Test#search(a.Filter)')

        expect:
        findings(typeClass([], [], [search, fieldMethod('absent', 'a', 'b')]), inputClass('a.Filter', ['text', 'extra'])) ==
                ['unmapped-input-property Filter.extra @Test.search']
    }
}

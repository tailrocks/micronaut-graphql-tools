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

import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path

class InterfaceAccessorCompatibilitySpec extends Specification {

    @TempDir Path dir

    @Unroll
    def "extra optional argument #argument is rejected for a generated interface accessor"() {
        given:
        def schema = """
interface Node { id: ID! name: String! }
type Product implements Node { id: ID! name(locale: $argument): String! }
"""
        def result = generate(schema)

        expect:
        result.files().empty
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            severity() == Diagnostic.Severity.ERROR
            code() == Diagnostic.INTERFACE_FIELD_CONFLICT
            origin().path() == 'schema.graphqls'
            message().contains("field 'Product.name'")
            message().contains("interface field 'Node.name'")
            message().contains('arguments [locale]')
        }

        where:
        argument << ['String', 'String! = "en"']
    }

    def "an incompatible field mapping names the option and interface field"() {
        given:
        def schema = '''
interface Node { id: ID! }
type Product implements Node { id: ID! }
'''

        when:
        def result = generate(schema, Options.builder().packageName('com.example')
                .typeMappings(['Product.id': 'java.util.UUID']).build())

        then:
        result.files().empty
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            severity() == Diagnostic.Severity.ERROR
            code() == Diagnostic.INTERFACE_FIELD_CONFLICT
            message().contains("field 'Product.id'")
            message().contains("interface field 'Node.id'")
            message().contains("The option 'typeMappings.Product.id'")
        }
    }

    def "a resolver contract field on an interface is not an accessor obligation"() {
        given:
        def result = generate('''
interface Node { name: String! }
type Product implements Node { name(locale: String): String! }
''', Options.builder().packageName('com.example').resolverFields(['Node.name'])
                .interfaceContracts(true).build())

        when:
        def loader = new JavaInMemoryCompiler().load(result.files())
        def node = loader.loadClass('com.example.model.Node')
        def product = loader.loadClass('com.example.model.Product')

        then:
        result.diagnostics().empty
        node.isAssignableFrom(product)
        node.declaredMethods*.name.empty
        product.getRecordComponents().length == 0
    }

    def "a resolver contract field that an interface also declares compiles when interface contracts are off"() {
        given:
        def result = generate('''
interface Node { name: String! }
type Product implements Node { name: String! }
''', Options.builder().packageName('com.example').resolverFields(['Product.name'])
                .interfaceContracts(false).build())

        when:
        def loader = new JavaInMemoryCompiler().load(result.files())
        def product = loader.loadClass('com.example.model.Product')

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        product.getRecordComponents()*.name.contains('name')
    }

    def "an object type selected by interfaceTypes keeps its introspection annotations when every field moves to a contract"() {
        given:
        def result = generate('''
type Product { name: String! }
''', Options.builder().packageName('com.example').interfaceTypes(['Product']).resolverFields(['Product.name']).build())

        when:
        def source = result.files().find { it.path() == 'com/example/model/Product.java' }.content()

        then:
        source.contains('@Introspected')
        source.contains('@AccessorsStyle')
        new JavaInMemoryCompiler().assertCompiles(result.files())
    }

    def "a matching no-argument interface field still generates and compiles its accessor"() {
        given:
        def result = generate('''
interface Node { id: ID! name: String! }
type Product implements Node { id: ID! name: String! }
''')

        when:
        def loader = new JavaInMemoryCompiler().load(result.files())
        def node = loader.loadClass('com.example.model.Node')
        def product = loader.loadClass('com.example.model.Product')

        then:
        result.diagnostics().empty
        node.isAssignableFrom(product)
        node.getMethod('name').returnType == String
        product.getRecordComponents()*.name == ['id', 'name']
    }

    def "an interface mapped through typeMappings is no accessor obligation, so the resolver contract is still generated"() {
        given:
        def result = generate('''
interface Node { name: String! }
type Product implements Node { name: String! }
''', Options.builder().packageName('com.example').resolverFields(['Product.name'])
                .typeMappings([Node: 'com.example.ExternalNode']).build())

        expect:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        !result.files().find { it.path() == 'com/example/model/Product.java' }.content().contains('String name')
        result.files().any { it.path().contains('Product') && it.path() != 'com/example/model/Product.java' && it.content().contains('name(') }
    }

    private GenerationResult generate(String schema,
                                      Options options = Options.builder().packageName('com.example').build()) {
        def schemaFile = dir.resolve('schema.graphqls')
        Files.writeString(schemaFile, schema)
        GraphQLCodeGenerator.builder()
                .withSchemaFiles(schemaFile)
                .withOutputDirectory(dir.resolve('out'))
                .withOptions(options)
                .build().generate()
    }
}

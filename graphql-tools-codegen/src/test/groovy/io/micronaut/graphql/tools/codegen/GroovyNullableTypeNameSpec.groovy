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
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

/**
 * A nullable annotation of a type that Groovy output names with its outer class or its package has to stand in front of that name:
 * Groovy does not parse an annotation inside a qualified name.
 */
class GroovyNullableTypeNameSpec extends Specification {

    static final GeneratedFile NESTED = new GeneratedFile('own/Kinds.groovy',
            'package own\n\nclass Kinds {\n    static class Cash {}\n    static class Deep {\n        static class Er {}\n    }\n}\n')

    @TempDir Path dir

    def "nullable positions of the nested class #mapped compile"() {
        given:
        def schema = 'scalar Cash\ninput Order { paid: Cash, all: [Cash] }\n' +
                'type Item { p: Cash, l: [Cash], q: Cash! }\ntype Query { item(cash: Cash, order: Order): Item }\n'

        expect:
        new GroovyInMemoryCompiler().assertCompiles(generate(schema, ['Cash': mapped]) + NESTED)

        where:
        mapped << ['own.Kinds.Cash', 'own.Kinds.Deep.Er']
    }

    def "nullable lists compile in a schema with a type named List"() {
        given:
        def schema = 'input Filter { names: [String], lists: [Int] }\n' +
                'type List { p: [Int], q: [List] }\ntype Query { a(filter: Filter): List, b: [List] }\n'

        expect:
        new GroovyInMemoryCompiler().assertCompiles(generate(schema, [:]))
    }

    private java.util.List<GeneratedFile> generate(String schema, Map<String, String> typeMappings) {
        def file = Files.writeString(dir.resolve('schema.graphqls'), schema)
        def options = Options.builder().packageName('com.example').language(Language.GROOVY).typeMappings(typeMappings)
                .generateBindingIndex(true).build()
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(dir.resolve('unused')).withOptions(options)
                .withSchemaFiles([file]).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }
}

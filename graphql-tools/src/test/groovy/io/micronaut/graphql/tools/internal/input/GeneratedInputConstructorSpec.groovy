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
package io.micronaut.graphql.tools.internal.input

import graphql.schema.idl.SchemaParser
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.binding.internal.manifest.SchemaHash
import io.micronaut.graphql.tools.binding.internal.schema.SchemaSources
import io.micronaut.graphql.tools.generated.GraphQLGeneratedBindings
import io.micronaut.graphql.tools.internal.wiring.GraphQLSpecifiedDirectives
import io.micronaut.graphql.tools.manifest.BindingManifest
import jakarta.inject.Singleton

import java.util.function.Predicate

/**
 * A BEAN input whose creator parameter has another name than its field (Title is title, aB is AB) takes the generated
 * constructor, as the plain camelCase field xAxis does. The values and the nulls that the client sent reach the bean as before.
 */
class GeneratedInputConstructorSpec extends AbstractSpec {

    static final String SPEC_NAME = 'GeneratedInputConstructorSpec'

    static final String SCHEMA = '''
input Odd {
  Title: String
  aB: String
  xAxis: String
}

input Plain {
  xAxis: String
}

type Query {
  odd(input: Odd): String
  plain(input: Plain): String
}
'''

    def "a BEAN input whose creator parameters differ from its field names is selected for the generated constructor, as xAxis is"() {
        given:
        startContext(SCHEMA, SPEC_NAME, indexConfig())

        when:
        def result = executeQuery('{ plain(input: {xAxis: "x"}) }')
        def selected = applicationContext.getBean(BindingManifest).selectedGeneratedBindingsProjection

        then:
        result.errors.isEmpty()
        selected.any { it.startsWith('Plain -> input ;') }
        selected.any { it.startsWith('Odd -> input ;') }
    }

    def "the values reach the bean under their schema names"() {
        given:
        startContext(SCHEMA, SPEC_NAME, indexConfig())

        when:
        def result = executeQuery('{ odd(input: {Title: "t", aB: "b", xAxis: "x"}) }')

        then:
        result.errors.isEmpty()
        result.data == [odd: 't|b|x']
    }

    def "an explicit null and an absent field reach the bean as null"() {
        given:
        startContext(SCHEMA, SPEC_NAME, indexConfig())

        when:
        def explicit = executeQuery('{ odd(input: {Title: null, aB: "b", xAxis: "x"}) }')
        def absent = executeQuery('{ odd(input: {aB: "b", xAxis: "x"}) }')

        then:
        explicit.errors.isEmpty()
        explicit.data == [odd: 'null|b|x']
        absent.data == [odd: 'null|b|x']
    }

    // the runtime hashes the registry after SchemaBinder gives a schema without a schema block its implicit roots
    static String schemaHash(String schema) {
        def registry = new SchemaParser().parse(schema)
        SchemaSources.addImplicitRoots(registry)
        SchemaHash.sha256(registry, { String directive -> GraphQLSpecifiedDirectives.isProvided(directive) } as Predicate<String>)
    }

    private static Map indexConfig() {
        ['test.generated-bindings.index': 'odd', 'micronaut.graphql.tools.strict': true]
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String odd(GeneratedInputFixtures.Odd input) {
            "${input.getTitle()}|${input.getAB()}|${input.getXAxis()}"
        }

        String plain(GeneratedInputFixtures.Plain input) {
            "${input.getXAxis()}"
        }
    }

    // the candidates the generator writes: the creator parameter names, in schema order, as BindingIndexEmitter lists them
    @Requires(property = 'test.generated-bindings.index', value = 'odd')
    @Singleton
    static class OddGeneratedBindings implements GraphQLGeneratedBindings {
        @Override
        String getSchemaSha256() {
            GeneratedInputConstructorSpec.schemaHash(SCHEMA)
        }

        @Override
        void register(GraphQLGeneratedBindings.Registrar registrar) {
            registrar.input('Odd', GeneratedInputFixtures.Odd, ['title', 'AB', 'xAxis'], SPEC_NAME,
                    { Object[] values -> new GeneratedInputFixtures.Odd((String) values[0], (String) values[1], (String) values[2]) })
            registrar.input('Plain', GeneratedInputFixtures.Plain, ['xAxis'], SPEC_NAME,
                    { Object[] values -> new GeneratedInputFixtures.Plain((String) values[0]) })
        }
    }
}

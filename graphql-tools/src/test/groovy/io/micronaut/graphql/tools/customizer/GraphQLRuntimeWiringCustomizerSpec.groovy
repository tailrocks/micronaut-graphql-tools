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
package io.micronaut.graphql.tools.customizer

import graphql.schema.DataFetcher
import graphql.schema.StaticDataFetcher
import graphql.schema.idl.RuntimeWiring
import graphql.schema.visibility.BlockedFields
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.core.annotation.Order
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language

class GraphQLRuntimeWiringCustomizerSpec extends AbstractSpec {

    static final String SPEC_NAME = "GraphQLRuntimeWiringCustomizerSpec"
    static final String SPEC_NAME_SHADOW_UNBOUND_TWICE = "GraphQLRuntimeWiringCustomizerSpec.shadowUnboundTwice"

    // Some graphql-java lines make RuntimeWiring.Builder reject a replaced data fetcher itself, at the first one; others
    // accept it silently. Whether a class exists says nothing about that (StrictModeWiringException exists on 22.4,
    // whose builder still accepts replacements), so the spec asks the builder.
    static final boolean BUILDER_REJECTS_REPLACEMENTS = builderRejectsReplacedDataFetcher()

    static final List<String> CALLS = Collections.synchronizedList([])

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  hello: String
  secret: String
  item: Item
  amount: Long
  payload: Payload
}

type Item {
  name: String
}

union Payload = Item | Other

type Other {
  code: Int
}

scalar Long
"""

    static boolean builderRejectsReplacedDataFetcher() {
        DataFetcher first = new StaticDataFetcher('first')
        DataFetcher second = new StaticDataFetcher('second')
        try {
            RuntimeWiring.newRuntimeWiring()
                    .type('Query', { it.dataFetcher('hello', first) })
                    .type('Query', { it.dataFetcher('hello', second) })
            return false
        } catch (RuntimeException ignored) {
            return true
        }
    }

    void setup() {
        CALLS.clear()
    }

    void "customizers add to the runtime wiring, lowest order first"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        def result = executeQuery('{ hello item { name } amount payload { ... on Item { name } } }')

        then:
        result.errors.isEmpty()
        result.data == [hello: 'world', item: [name: 'item'], amount: 42L, payload: [name: 'item']]
        CALLS == ['BlockSecret', 'RecordCall']

        when: 'the field blocked by the first customizer'
        result = executeQuery('{ secret }')

        then:
        result.errors.size() == 1
        result.errors[0].message.contains('FieldUndefined')
        result.errors[0].message.contains("'secret'")
    }

    void "a customizer registering a field the library does not bind twice is not reported as a replacement of library wiring"() {
        given:
        startContext(SCHEMA + '\ntype Orphan {\n  id: ID\n}\n',
                SPEC_NAME_SHADOW_UNBOUND_TWICE, ['micronaut.graphql.tools.allow.unreachable': ['Orphan']])

        when:
        Throwable failure = null
        try {
            getGraphQLBean()
        } catch (BeanInstantiationException e) {
            failure = e.cause
        }

        then:
        BUILDER_REJECTS_REPLACEMENTS ? failure.class.name == 'graphql.schema.idl.errors.StrictModeWiringException' : failure == null
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Factory
    static class RecordCallFactory {
        @Bean
        @Singleton
        @Order(20)
        GraphQLRuntimeWiringCustomizer recordCall() {
            return { RuntimeWiring.Builder builder -> CALLS << 'RecordCall' } as GraphQLRuntimeWiringCustomizer
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @Order(10)
    static class BlockSecret implements GraphQLRuntimeWiringCustomizer {
        @Override
        void customize(RuntimeWiring.Builder builder) {
            CALLS << 'BlockSecret'
            builder.fieldVisibility(BlockedFields.newBlock().addPattern('Query.secret').build())
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME_SHADOW_UNBOUND_TWICE)
    @Singleton
    static class RegisterUnboundTwice implements GraphQLRuntimeWiringCustomizer {
        @Override
        void customize(RuntimeWiring.Builder builder) {
            builder.type('Orphan') { it.dataFetcher('id', new StaticDataFetcher('one')) }
            builder.type('Orphan') { it.dataFetcher('id', new StaticDataFetcher('two')) }
        }
    }

    @Requires(property = 'spec.name', pattern = 'GraphQLRuntimeWiringCustomizerSpec.*')
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String hello() {
            return 'world'
        }

        String secret() {
            return 'secret'
        }

        Item item() {
            return new Item()
        }

        Long amount() {
            return 42L
        }

        Payload payload() {
            return new Item()
        }
    }

    static interface Payload {
    }

    @GraphQLType
    static class Item implements Payload {
        String name = 'item'
    }

    @GraphQLType
    static class Other implements Payload {
        Integer code = 1
    }

    @Requires(property = 'spec.name', pattern = 'GraphQLRuntimeWiringCustomizerSpec.*')
    @Factory
    static class DictionaryFactory {
        @Bean
        @Singleton
        GraphQLSchemaMappingDictionaryCustomizer schemaMappingDictionaryCustomizer() {
            return (dictionary) -> dictionary
                    .registerType('Item', Item.class)
                    .registerType('Other', Other.class)
        }
    }

}

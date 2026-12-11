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
package io.micronaut.graphql.tools

import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer
import io.micronaut.graphql.tools.manifest.BindingManifest
import io.micronaut.graphql.tools.mapping.SchemaMappingDictionary
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language

/**
 * The strict-mode verdicts are corpus cases under strict/; what stays is the manifest bean (its absence message and
 * its file) and the fixtures that CheckSeveritySpec shares.
 */
class StrictModeSpec extends AbstractSpec {

    static final String SPEC_NAME = "StrictModeSpec"

    static final Map NOT_STRICT = ['micronaut.graphql.tools.strict': false]

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  item: Item
}

type Item {
  name: String!
  color: Color!
}

enum Color {
  RED
  GREEN
}
"""

    void "with strict false and the manifest not recorded the schema binds, and the manifest bean says how to get it"() {
        given:
        startContext(SCHEMA, SPEC_NAME, NOT_STRICT + ['micronaut.graphql.tools.manifest.enabled': false])

        when:
        def result = executeQuery('{ item { name color } }')

        then:
        result.errors.isEmpty()
        result.data == [item: [name: 'pen', color: 'GREEN']]

        when:
        applicationContext.getBean(BindingManifest)

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof NoSuchElementException
        e.cause.message.contains('micronaut.graphql.tools.manifest.enabled')
    }

    void "the manifest is recorded and written by manifest.enabled"() {
        given:
        startContext(SCHEMA, SPEC_NAME, NOT_STRICT + ['micronaut.graphql.tools.manifest.enabled': true,
                'micronaut.graphql.tools.manifest.path': File.createTempFile('manifest', '.txt').absolutePath])

        expect:
        !applicationContext.getBean(BindingManifest).lines.isEmpty()
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        Item item() {
            return new Item(name: 'pen', color: Color.GREEN)
        }

        String helper(String value) {
            return value
        }
    }

    @GraphQLType
    static class Item {
        String name
        Color color
    }

    @Introspected
    static enum Color {
        RED, GREEN, BLUE
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLTypeResolver(Item.class)
    static class ItemResolver {
        String legacyName(Item item) {
            return item.name
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Factory
    static class DictionaryFactory {
        @Bean
        @Singleton
        GraphQLSchemaMappingDictionaryCustomizer schemaMappingDictionaryCustomizer() {
            return (schemaMappingDictionary) -> schemaMappingDictionary.registerType("Ghost", Item.class)
        }
    }

    void "a coordinate method of an allowed unreachable type fails the startup"() {
        given:
        startContext("""
schema {
  query: Query
}

type Query {
  label: String
}

type Draft {
  note: String
}
""", SPEC_NAME + ".unreachable", ['micronaut.graphql.tools.allow.unreachable': ['Draft']])

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.STRICT_FINDINGS
        e.cause.problems == ["The resolver method ${DraftResolver.name}#note(${Draft.name}) binds no schema field. Remove it, make it private, or annotate the methods of the bean that bind fields with @GraphQLSchemaCoordinate.".toString()]
    }

    @Requires(property = 'spec.name', value = SPEC_NAME + ".unreachable")
    @Singleton
    @GraphQLRootResolver
    static class DraftQuery {
        String label() {
            return 'label'
        }
    }

    @GraphQLType
    static class Draft {
        String text
    }

    @Requires(property = 'spec.name', value = SPEC_NAME + ".unreachable")
    @Singleton
    @GraphQLTypeResolver(Draft.class)
    static class DraftResolver {
        @GraphQLSchemaCoordinate("Draft.note")
        String note(Draft draft) {
            return draft.text
        }
    }

}

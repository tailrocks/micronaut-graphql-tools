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

import graphql.GraphQL
import graphql.schema.GraphQLSchema
import graphql.schema.StaticDataFetcher
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language

class GraphQLSchemaBeanSpec extends AbstractSpec {

    static final String SPEC_NAME = "GraphQLSchemaBeanSpec"
    static final String SPEC_NAME_OWN_GRAPHQL = "GraphQLSchemaBeanSpec.ownGraphQL"
    static final String SPEC_NAME_OWN_GRAPHQL_FROM_LIBRARY_SCHEMA = "GraphQLSchemaBeanSpec.ownGraphQLFromLibrarySchema"
    static final String SPEC_NAME_OWN_SCHEMA = "GraphQLSchemaBeanSpec.ownSchema"

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  hello: String
}
"""

    void "the schema is a bean, and the library's GraphQL bean runs it"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        def schema = applicationContext.getBean(GraphQLSchema)

        then:
        schema.queryType.getFieldDefinition('hello') != null
        sameSchema(getGraphQLBean().graphQLSchema, schema)
        executeQuery('{ hello }').data == [hello: 'world']
    }

    void "an application that provides its own GraphQL bean gets no second one"() {
        given:
        startContext(SCHEMA, SPEC_NAME_OWN_GRAPHQL)

        when:
        def graphQLs = applicationContext.getBeansOfType(GraphQL)

        then:
        graphQLs.size() == 1
        sameEngine(getGraphQLBean(), OwnGraphQLFactory.CREATED)
        executeQuery('{ hello }').data == [hello: 'own']
    }

    void "an application that builds its own GraphQL bean from the library's schema"() {
        given:
        startContext(SCHEMA, SPEC_NAME_OWN_GRAPHQL_FROM_LIBRARY_SCHEMA)

        when:
        def graphQLs = applicationContext.getBeansOfType(GraphQL)

        then:
        graphQLs.size() == 1
        sameEngine(getGraphQLBean(), OwnGraphQLFromLibrarySchemaFactory.CREATED)
        sameSchema(getGraphQLBean().graphQLSchema, applicationContext.getBean(GraphQLSchema))
        executeQuery('{ hello }').data == [hello: 'world']
    }

    void "an application that provides its own GraphQLSchema bean: the library builds none and runs that one"() {
        given: 'no TypeDefinitionRegistry and no resolvers: the library does not bind anything'
        startContext(null, SPEC_NAME_OWN_SCHEMA)

        when:
        def schemas = applicationContext.getBeansOfType(GraphQLSchema)

        then:
        schemas.size() == 1
        schemas.first().is(OwnSchemaFactory.CREATED)
        sameSchema(getGraphQLBean().graphQLSchema, OwnSchemaFactory.CREATED)
        executeQuery('{ hello }').data == [hello: 'own']
    }

    static GraphQLSchema ownSchema() {
        return new SchemaGenerator().makeExecutableSchema(
                new SchemaParser().parse(SCHEMA),
                RuntimeWiring.newRuntimeWiring()
                        .type('Query') { it.dataFetcher('hello', new StaticDataFetcher('own')) }
                        .build()
        )
    }

    @Requires(property = 'spec.name', pattern = 'GraphQLSchemaBeanSpec(|\\.ownGraphQL|\\.ownGraphQLFromLibrarySchema)')
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String hello() {
            return 'world'
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME_OWN_GRAPHQL)
    @Factory
    static class OwnGraphQLFactory {
        static GraphQL CREATED

        @Bean
        @Singleton
        GraphQL graphQL() {
            CREATED = GraphQL.newGraphQL(ownSchema()).build()
            return CREATED
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME_OWN_GRAPHQL_FROM_LIBRARY_SCHEMA)
    @Factory
    static class OwnGraphQLFromLibrarySchemaFactory {
        static GraphQL CREATED

        @Bean
        @Singleton
        GraphQL graphQL(GraphQLSchema schema) {
            CREATED = GraphQL.newGraphQL(schema).build()
            return CREATED
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME_OWN_SCHEMA)
    @Factory
    static class OwnSchemaFactory {
        static GraphQLSchema CREATED

        @Bean
        @Singleton
        GraphQLSchema graphQLSchema() {
            CREATED = ownSchema()
            return CREATED
        }
    }

}

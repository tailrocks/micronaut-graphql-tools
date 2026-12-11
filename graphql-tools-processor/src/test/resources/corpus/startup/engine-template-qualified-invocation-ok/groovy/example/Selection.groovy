package example

import graphql.GraphQL
import graphql.Scalars
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLSchema
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.EachBean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Primary
import io.micronaut.context.annotation.Replaces
import jakarta.inject.Named
import jakarta.inject.Singleton

@Factory
class Selection {

    static GraphQLSchema schema(String label) {
        GraphQLSchema.newSchema().query(GraphQLObjectType.newObject().name(label)
                .field { it.name('x').type(Scalars.GraphQLString) }.build()).build()
    }

    static GraphQL engine(String label) {
        GraphQL.newGraphQL(schema(label)).build()
    }

    @Bean
    @Singleton
    @Named("custom")
    GraphQLInvocation custom() {
        new Invocation()
    }

    @Bean
    @Singleton
    @Primary
    GraphQL graphQL(@Named("custom") GraphQLInvocation invocation) {
        engine('primary')
    }

    @Bean
    @EachBean(GraphQLInvocation)
    GraphQL template(GraphQLInvocation invocation) {
        engine('template')
    }

}

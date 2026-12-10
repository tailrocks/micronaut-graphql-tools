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
open class Selection {

    fun schema(label: String): GraphQLSchema = GraphQLSchema.newSchema().query(
        GraphQLObjectType.newObject().name(label).field { it.name("x").type(Scalars.GraphQLString) }.build()
    ).build()

    fun engine(label: String): GraphQL = GraphQL.newGraphQL(schema(label)).build()

    @Bean
    @EachBean(GraphQLInvocation::class)
    @Replaces(value = GraphQLSchema::class, factory = io.micronaut.graphql.tools.internal.GraphQLFactory::class)
    open fun template(invocation: GraphQLInvocation): GraphQLSchema = schema("template")

    @Bean
    @Singleton
    @Replaces(value = GraphQLSchema::class, factory = Selection::class)
    open fun replacing(): GraphQLSchema = schema("replacing")

}

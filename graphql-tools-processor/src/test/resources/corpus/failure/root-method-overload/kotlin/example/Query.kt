package example

import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {
    fun hello(): String = "plain"

    fun hello(environment: DataFetchingEnvironment): String = environment.fieldDefinition.name
}

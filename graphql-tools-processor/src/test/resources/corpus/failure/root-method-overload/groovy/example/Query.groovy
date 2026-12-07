package example

import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {
    String hello() { 'plain' }

    String hello(DataFetchingEnvironment environment) { environment.fieldDefinition.name }
}

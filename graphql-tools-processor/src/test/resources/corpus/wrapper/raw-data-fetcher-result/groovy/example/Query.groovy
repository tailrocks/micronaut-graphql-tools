package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

import graphql.execution.DataFetcherResult

@Singleton
@GraphQLRootResolver
class Query {

    DataFetcherResult greeting() {
        return null
    }

}

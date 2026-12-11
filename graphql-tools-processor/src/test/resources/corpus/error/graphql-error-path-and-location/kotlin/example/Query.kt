package example

import graphql.GraphqlErrorException
import graphql.language.SourceLocation
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {

    fun ok(): String = "fine"

    fun emptyPath(): String {
        throw GraphqlErrorException.newErrorException().message("Empty").path(listOf<Any>()).build()
    }

    fun withPath(): String {
        throw GraphqlErrorException.newErrorException().message("Custom").path(listOf<Any>("custom", 0))
            .sourceLocation(SourceLocation(7, 8)).build()
    }

}

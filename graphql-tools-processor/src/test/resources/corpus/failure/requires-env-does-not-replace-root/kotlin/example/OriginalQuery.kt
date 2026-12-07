package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
open class OriginalQuery {
    fun book(id: String): Book = Book(id)
}

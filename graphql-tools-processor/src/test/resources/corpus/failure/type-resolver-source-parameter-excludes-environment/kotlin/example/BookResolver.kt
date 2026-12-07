package example

import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(Book::class)
class BookResolver {
    fun author(book: String, environment: DataFetchingEnvironment): String? = null
}

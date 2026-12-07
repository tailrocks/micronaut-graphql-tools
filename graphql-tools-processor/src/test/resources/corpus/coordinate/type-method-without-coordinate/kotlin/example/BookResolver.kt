package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(Book::class)
class BookResolver {
    @GraphQLSchemaCoordinate("Book.summary")
    fun summary(book: Book): String = book.title + " summary"

    fun blurb(book: Book): String = "unbound"
}

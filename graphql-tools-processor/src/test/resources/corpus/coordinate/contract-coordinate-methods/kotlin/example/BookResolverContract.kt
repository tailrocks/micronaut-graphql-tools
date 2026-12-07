package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

@GraphQLTypeResolver(Book::class)
interface BookResolverContract {
    @GraphQLSchemaCoordinate("Book.summary")
    fun summary(book: Book): String
}

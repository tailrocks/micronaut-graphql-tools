package example

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton
import java.util.Optional

@Singleton
@GraphQLTypeResolver(Book::class)
class BookResolver {
    fun author(book: String): Optional<String> = Optional.empty()
}

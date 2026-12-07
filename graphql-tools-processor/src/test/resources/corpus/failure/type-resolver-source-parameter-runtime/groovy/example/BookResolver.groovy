package example

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

import java.util.Optional

@Singleton
@GraphQLTypeResolver(Book)
class BookResolver {
    Optional<String> author(String book) {
        Optional.empty()
    }
}

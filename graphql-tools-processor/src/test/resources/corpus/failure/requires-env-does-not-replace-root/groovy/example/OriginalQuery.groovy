package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class OriginalQuery {
    Book book(String id) {
        new Book(id: id)
    }
}

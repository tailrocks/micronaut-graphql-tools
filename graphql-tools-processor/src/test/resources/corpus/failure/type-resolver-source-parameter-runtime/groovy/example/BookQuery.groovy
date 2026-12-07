package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class BookQuery {
    Book book(String id) {
        new Book(id)
    }

    List<Book> books(Integer limit) {
        []
    }
}

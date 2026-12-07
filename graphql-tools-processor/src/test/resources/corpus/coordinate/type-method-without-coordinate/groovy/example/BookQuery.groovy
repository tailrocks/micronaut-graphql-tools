package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class BookQuery {
    Book book() {
        new Book(title: 'Dune')
    }
}

package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class BookQuery {
    @GraphQLSchemaCoordinate('Book.title')
    String title() {
        'Title'
    }
}

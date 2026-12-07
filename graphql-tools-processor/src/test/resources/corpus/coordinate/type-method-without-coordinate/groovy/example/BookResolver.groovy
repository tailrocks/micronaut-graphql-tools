package example

import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(Book)
class BookResolver {
    @GraphQLSchemaCoordinate('Book.summary')
    String summary(Book book) {
        book.title + ' summary'
    }

    String blurb(Book book) {
        'unbound'
    }
}

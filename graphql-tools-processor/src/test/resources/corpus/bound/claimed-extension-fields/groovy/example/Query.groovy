package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {

    String hello() {
        return 'world'
    }

    Book book() {
        return new Book()
    }
}

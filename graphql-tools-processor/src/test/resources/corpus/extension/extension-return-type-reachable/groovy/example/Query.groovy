package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {
    String title() {
        return 'title'
    }

    Note note() {
        return new Note()
    }
}

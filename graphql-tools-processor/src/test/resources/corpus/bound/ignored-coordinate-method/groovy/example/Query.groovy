package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate

@Singleton
@GraphQLRootResolver
class Query {

    String hello() {
        return 'hi'
    }

    @GraphQLIgnore
    @GraphQLSchemaCoordinate("Query.other")
    String other() {
        return 'other'
    }

}

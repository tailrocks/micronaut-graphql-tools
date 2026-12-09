package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

@Singleton
@GraphQLRootResolver
class Query {

    String hello() {
        return 'world'
    }

    @GraphQLIgnore
    String helper(String value) {
        return value
    }

    String stray(String value) {
        return value
    }

}

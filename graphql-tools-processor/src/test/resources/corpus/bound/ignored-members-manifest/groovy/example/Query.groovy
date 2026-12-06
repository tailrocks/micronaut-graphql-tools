package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

@Singleton
@GraphQLRootResolver
class Query {

    Item item() {
        return new Item()
    }

    Level level() {
        return Level.HIGH
    }

    String describe(Filter filter) {
        return filter.text
    }

    @GraphQLIgnore
    String helper(String value) {
        return value
    }

}

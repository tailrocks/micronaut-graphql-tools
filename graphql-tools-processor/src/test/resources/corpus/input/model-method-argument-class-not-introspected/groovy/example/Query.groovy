package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {

    Test test() {
        return new Test()
    }

    String describe(HelloInput input) {
        return input.text
    }

}

package example

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver
class UserResolver {
    String gravatar(User user) {
        null
    }
}

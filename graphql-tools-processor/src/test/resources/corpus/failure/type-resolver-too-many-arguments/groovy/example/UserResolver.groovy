package example

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(User)
class UserResolver {
    String username(User user, String uid) {
        null
    }
}

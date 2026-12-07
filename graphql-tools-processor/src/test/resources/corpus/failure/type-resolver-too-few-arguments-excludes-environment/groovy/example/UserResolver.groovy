package example

import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(User)
class UserResolver {
    String username(User user, DataFetchingEnvironment environment) {
        null
    }
}

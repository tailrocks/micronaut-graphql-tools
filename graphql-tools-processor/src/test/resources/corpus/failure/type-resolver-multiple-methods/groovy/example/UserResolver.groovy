package example

import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(User)
class UserResolver {
    List<String> roles(User user) {
        []
    }

    List<String> roles(User user, DataFetchingEnvironment env) {
        []
    }
}

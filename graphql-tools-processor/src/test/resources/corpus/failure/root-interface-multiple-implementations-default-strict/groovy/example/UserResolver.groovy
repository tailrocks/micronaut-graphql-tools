package example

import groovy.transform.CompileStatic
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@CompileStatic
@Singleton
@GraphQLTypeResolver(User)
class UserResolver {
    String username(User user) { null }
}

package example

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(User::class)
class UserResolver {
    fun username(user: User, uid: String): String? = null
}

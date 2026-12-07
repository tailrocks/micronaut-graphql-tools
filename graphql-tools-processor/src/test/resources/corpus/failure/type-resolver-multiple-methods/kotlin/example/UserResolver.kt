package example

import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(User::class)
class UserResolver {
    fun roles(user: User): List<String> = emptyList()

    fun roles(user: User, env: DataFetchingEnvironment): List<String> = emptyList()
}

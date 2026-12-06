package example

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

@GraphQLTypeResolver
interface UserContract {

    fun gravatar(user: User): String?

}

package example

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver

@GraphQLTypeResolver
interface UserContract {

    String gravatar(User user)

}

package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class User {
    val username: Int? = 0
}

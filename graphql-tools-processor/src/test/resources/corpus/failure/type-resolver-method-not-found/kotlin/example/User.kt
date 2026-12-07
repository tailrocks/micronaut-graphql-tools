package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class User {
    val firstName: String = "Riley"
}

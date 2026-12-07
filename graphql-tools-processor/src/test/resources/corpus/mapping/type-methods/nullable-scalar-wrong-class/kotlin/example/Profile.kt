package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Profile {

    val displayName: Int? = 1

}

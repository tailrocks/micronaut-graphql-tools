package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Profile {

    Integer displayName = 1

}

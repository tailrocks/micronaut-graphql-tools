package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class User {
    final String firstName = 'Riley'
}

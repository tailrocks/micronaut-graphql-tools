package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(User::class)
class UserImpl : User

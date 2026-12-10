package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(name = "User")
class User(override val id: String = "7", val name: String = "ann") : Node

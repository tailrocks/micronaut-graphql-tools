package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType(Node::class, name = "User")
class User(override val id: String = "7") : Node

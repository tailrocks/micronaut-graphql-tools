package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Item {
    val name: String = "item"
}

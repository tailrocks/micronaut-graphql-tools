package example

import io.micronaut.graphql.tools.annotation.GraphQLIgnore
import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class Item {

    @GraphQLIgnore
    val name: String = "getter"

    val label: String = "label"

}

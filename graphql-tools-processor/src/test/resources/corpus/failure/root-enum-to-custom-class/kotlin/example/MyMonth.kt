package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class MyMonth {
    val january: String
        get() = "JAN"
}

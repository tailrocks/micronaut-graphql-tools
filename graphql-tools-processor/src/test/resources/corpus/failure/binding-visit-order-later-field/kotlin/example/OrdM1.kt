package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class OrdM1 : OrdUnionMarker {
    val other: String? = null
}

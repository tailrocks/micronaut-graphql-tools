package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class OrdM3 : OrdUnionMarker {
    val other: String? = null
}

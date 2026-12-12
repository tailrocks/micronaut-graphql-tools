package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class OrdN1 : OrdNodeMarker {
    override val id: String? = null
}

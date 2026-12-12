package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class OrdN3 : OrdNodeMarker {
    override val id: String? = null
}

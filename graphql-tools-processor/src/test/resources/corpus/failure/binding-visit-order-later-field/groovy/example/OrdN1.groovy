package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class OrdN1 implements OrdNodeMarker {
    String id
}

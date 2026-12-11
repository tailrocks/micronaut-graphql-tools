package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class OrdN3 implements OrdNodeMarker {
    String id
}

package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class OrdM1 implements OrdUnionMarker {
    String other
}

package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class OrdM3 implements OrdUnionMarker {
    String other
}

package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class RefundModel implements PayGraph {
    String reason
}

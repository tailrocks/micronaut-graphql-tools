package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
class RefundModel(val reason: String) : PayGraph

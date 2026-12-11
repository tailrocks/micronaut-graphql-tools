package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
interface ReceiptGraph {
    String getCode()
}

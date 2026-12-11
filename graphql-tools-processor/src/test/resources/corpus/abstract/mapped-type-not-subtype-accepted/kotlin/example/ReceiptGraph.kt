package example

import io.micronaut.graphql.tools.annotation.GraphQLType

@GraphQLType
interface ReceiptGraph {
    val code: String
}

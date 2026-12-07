package example

import io.micronaut.graphql.tools.annotation.GraphQLInput

@GraphQLInput
interface PriceInput {
    val from: String
    val to: String
}

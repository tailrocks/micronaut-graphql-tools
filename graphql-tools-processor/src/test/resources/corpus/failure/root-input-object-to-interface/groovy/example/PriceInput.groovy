package example

import io.micronaut.graphql.tools.annotation.GraphQLInput

@GraphQLInput
interface PriceInput {
    String getFrom()
    String getTo()
}

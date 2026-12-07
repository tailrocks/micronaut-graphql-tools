package example

import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLInput

@GraphQLInput
@Introspected
enum PriceInput {
    TEST
}

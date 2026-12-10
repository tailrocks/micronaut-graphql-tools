package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {
    fun pay(kind: String): PayGraph =
        if (kind == "paid") PaidReceiptModel("P-1") else RefundModel("duplicate")
}

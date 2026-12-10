package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLRootResolver
class Query {
    PayGraph pay(String kind) {
        return kind == 'paid' ? new PaidReceiptModel(code: 'P-1') : new RefundModel(reason: 'duplicate')
    }
}

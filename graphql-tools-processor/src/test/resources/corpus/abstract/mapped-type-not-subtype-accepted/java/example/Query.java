package example;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {
    public PayGraph pay(String kind) {
        if ("paid".equals(kind)) {
            PaidReceiptModel receipt = new PaidReceiptModel();
            receipt.setCode("P-1");
            return receipt;
        }
        RefundModel refund = new RefundModel();
        refund.setReason("duplicate");
        return refund;
    }
}

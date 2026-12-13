package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {


    public String basket(ExtraBasket basket) {
        ExtraItem item = basket.getItems().get(0);
        return basket.getOwner() + ": " + item.getSku() + " x " + item.getQuantity()
                + " (legacyCode=" + item.getLegacyCode() + ", giftWrap=" + basket.isGiftWrap() + ")";
    }

    public String order(List<ExtraItem> items) {
        return null;
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;
import java.util.List;

@GraphQLInput
public class ExtraBasket {

    private String owner;
    private List<ExtraItem> items;
    private boolean giftWrap;

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public List<ExtraItem> getItems() {
        return items;
    }

    public void setItems(List<ExtraItem> items) {
        this.items = items;
    }

    public boolean isGiftWrap() {
        return giftWrap;
    }

    public void setGiftWrap(boolean giftWrap) {
        this.giftWrap = giftWrap;
    }

}

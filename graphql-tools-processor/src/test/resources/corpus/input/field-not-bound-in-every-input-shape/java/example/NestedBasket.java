package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;
import java.util.List;

@GraphQLInput
public class NestedBasket {

    private String owner;
    private List<NestedItem> items;

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public List<NestedItem> getItems() {
        return items;
    }

    public void setItems(List<NestedItem> items) {
        this.items = items;
    }

}

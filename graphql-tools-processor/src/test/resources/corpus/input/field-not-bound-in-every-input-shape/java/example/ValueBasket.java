package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;
import java.util.List;

@GraphQLInput
public class ValueBasket {

    private String owner;
    private List<ValueItem> items;

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public List<ValueItem> getItems() {
        return items;
    }

    public void setItems(List<ValueItem> items) {
        this.items = items;
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;
import java.util.List;

@GraphQLInput
public class ExactBasket {

    private String owner;
    private List<ExactItem> items;

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public List<ExactItem> getItems() {
        return items;
    }

    public void setItems(List<ExactItem> items) {
        this.items = items;
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class ListItem {

    private String sku;

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

}

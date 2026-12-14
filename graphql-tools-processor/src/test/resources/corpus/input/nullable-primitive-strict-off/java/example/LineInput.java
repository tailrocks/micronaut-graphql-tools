package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class LineInput {

    private String sku;
    private int quantity;

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

    public int getQuantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }

}

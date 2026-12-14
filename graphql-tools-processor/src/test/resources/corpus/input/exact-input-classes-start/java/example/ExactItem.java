package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class ExactItem {

    private String sku;
    private Integer quantity;

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public int getTotal() {
        return quantity;
    }

}

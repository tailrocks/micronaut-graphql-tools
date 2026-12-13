package example;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class IgnoredItem {

    private String sku;
    @JsonIgnore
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

}

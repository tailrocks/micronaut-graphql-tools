package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(LineItemGraph.class)
public class DetailedLineItemModel implements LineItemGraph {

    private final String name;
    private final int amount;
    private final String description;

    public DetailedLineItemModel(String name, int amount, String description) {
        this.name = name;
        this.amount = amount;
        this.description = description;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public int getAmount() {
        return amount;
    }

    public String getDescription() {
        return description;
    }

}

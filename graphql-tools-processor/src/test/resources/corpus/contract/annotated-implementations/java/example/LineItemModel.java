package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(LineItemGraph.class)
public class LineItemModel implements LineItemGraph {

    private final String name;
    private final int amount;

    public LineItemModel(String name, int amount) {
        this.name = name;
        this.amount = amount;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public int getAmount() {
        return amount;
    }

}

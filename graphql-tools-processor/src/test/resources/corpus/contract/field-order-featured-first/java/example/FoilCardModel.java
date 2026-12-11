package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(CardGraph.class)
public class FoilCardModel implements CardGraph {

    private final String label;

    public FoilCardModel(String label) {
        this.label = label;
    }

    @Override
    public String getLabel() {
        return label;
    }

}

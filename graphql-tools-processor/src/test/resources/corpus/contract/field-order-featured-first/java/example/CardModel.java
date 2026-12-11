package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(CardGraph.class)
public class CardModel implements CardGraph {

    private final String label;

    public CardModel(String label) {
        this.label = label;
    }

    @Override
    public String getLabel() {
        return label;
    }

}

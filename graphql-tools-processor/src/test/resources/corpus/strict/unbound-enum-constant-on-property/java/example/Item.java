package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Item {

    public Color getColor() {
        return Color.RED;
    }

}

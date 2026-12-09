package example;

import io.micronaut.graphql.tools.annotation.GraphQLIgnore;
import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Item {

    @GraphQLIgnore
    public String getName() {
        return "getter";
    }

    public String getLabel() {
        return "label";
    }

}

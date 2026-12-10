package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Pen implements Node {

    @Override
    public String getId() {
        return "p1";
    }

}

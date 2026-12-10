package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Cup implements Node {

    @Override
    public String getId() {
        return "c1";
    }

}

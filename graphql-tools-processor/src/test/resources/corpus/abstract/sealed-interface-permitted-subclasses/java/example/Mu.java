package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public final class Mu implements SealedNode {

    public String getTitle() {
        return "mu";
    }

}

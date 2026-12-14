package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public final class Nu implements SealedNode {

    public String getTitle() {
        return "nu";
    }

}

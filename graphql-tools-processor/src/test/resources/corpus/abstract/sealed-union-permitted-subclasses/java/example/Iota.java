package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public final class Iota implements SealedResult {

    public String getTitle() {
        return "iota";
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public final class Kappa implements SealedResult {

    public String getTitle() {
        return "kappa";
    }

}

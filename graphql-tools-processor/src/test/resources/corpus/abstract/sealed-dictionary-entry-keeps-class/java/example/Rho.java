package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public final class Rho implements SealedOverrideResult {

    public String getTitle() {
        return "rho";
    }

}

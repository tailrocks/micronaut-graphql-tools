package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public final class Pi implements SealedOverrideResult {

    public String getTitle() {
        return "pi";
    }

}

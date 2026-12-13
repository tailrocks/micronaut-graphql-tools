package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public final class PiExplicit implements SealedOverrideResult {

    public String getTitle() {
        return "explicit";
    }

}

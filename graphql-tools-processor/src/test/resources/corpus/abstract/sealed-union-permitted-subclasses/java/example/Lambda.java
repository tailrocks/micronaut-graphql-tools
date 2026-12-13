package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public final class Lambda implements SealedResult {

    public String getTitle() {
        return "lambda";
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class BetaGraph implements ConventionResult {

    public String getTitle() {
        return "beta";
    }

}

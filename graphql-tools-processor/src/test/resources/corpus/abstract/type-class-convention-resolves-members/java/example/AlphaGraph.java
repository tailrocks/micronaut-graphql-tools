package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class AlphaGraph implements ConventionResult {

    public String getTitle() {
        return "alpha";
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class ThetaGraph implements OverrideResult {

    public String getTitle() {
        return "theta";
    }

}

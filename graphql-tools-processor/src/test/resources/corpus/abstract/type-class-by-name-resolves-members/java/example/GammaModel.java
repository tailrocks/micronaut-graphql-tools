package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(name = "Gamma")
public class GammaModel implements NamedResult {

    public String getTitle() {
        return "gamma";
    }

}

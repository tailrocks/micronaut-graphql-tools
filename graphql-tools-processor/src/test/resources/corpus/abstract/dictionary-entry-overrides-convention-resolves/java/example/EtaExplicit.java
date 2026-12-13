package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class EtaExplicit implements OverrideResult {

    public String getTitle() {
        return "explicit";
    }

}

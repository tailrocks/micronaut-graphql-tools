package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class EtaGraph implements OverrideResult {

    public String getTitle() {
        return "eta";
    }

}

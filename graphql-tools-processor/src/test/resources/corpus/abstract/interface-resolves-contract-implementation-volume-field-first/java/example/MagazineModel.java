package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class MagazineModel implements ShelvedGraph {

    @Override
    public String getTitle() {
        return "Monthly";
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public final class Sigma implements OpenLayerEntity {

    public String getTitle() {
        return "sigma";
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class AlbumModel implements ResultGraph {

    private String name;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

}

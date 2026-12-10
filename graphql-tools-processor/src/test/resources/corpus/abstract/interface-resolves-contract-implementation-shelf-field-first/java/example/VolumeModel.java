package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType(VolumeGraph.class)
public class VolumeModel implements VolumeGraph {

    private String title;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class NoteModel implements TextGraph {

    private String body;

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

}

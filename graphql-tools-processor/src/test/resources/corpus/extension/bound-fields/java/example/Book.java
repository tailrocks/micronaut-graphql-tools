package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;

@GraphQLType
public class Book {

    public String getTitle() {
        return "title";
    }

    public Integer getPages() {
        return 120;
    }

}

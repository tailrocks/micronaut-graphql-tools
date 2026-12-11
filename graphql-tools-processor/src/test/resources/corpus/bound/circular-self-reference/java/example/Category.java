package example;

import io.micronaut.graphql.tools.annotation.GraphQLType;
import java.util.List;

@GraphQLType
public class Category {

    public String getName() {
        return null;
    }

    public List<Category> getChildren() {
        return null;
    }

    public Category getParent() {
        return null;
    }

}

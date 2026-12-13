package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.input.ArgumentValue;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {


    public String order(List<ListItem> items) {
        return null;
    }

    public String basket(NestedBasket basket) {
        return null;
    }

    public String tagged(ArgumentValue<ValueBasket> basket) {
        return null;
    }

    public Shop shop() {
        return null;
    }

}

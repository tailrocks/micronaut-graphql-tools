package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.stream.Collectors;

@Singleton
@GraphQLRootResolver
public class Query {


    public String order(List<IgnoredItem> items) {
        return items.stream().map(item -> item.getSku() + " x " + item.getQuantity()).collect(Collectors.joining(", "));
    }

}

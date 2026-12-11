package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {

    public LineItemModel item() {
        return new LineItemModel("Paper", 3);
    }

    public List<LineItemGraph> items() {
        return List.of(
                new LineItemModel("Paper", 3),
                new DetailedLineItemModel("Ink", 7, "black"));
    }

}

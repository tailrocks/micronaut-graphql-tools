package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {

    public List<ReviewGraph> reviews() {
        return List.of(
                new ReviewModel("Solid", 4),
                new FeaturedReviewModel("A classic", 5, "editor"));
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(ReviewGraph.class)
public class ReviewResolver {

    public String summary(ReviewGraph review) {
        return review.getText() + " (" + review.getRating() + ")";
    }

}

package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public ChapterGraph chapter() {
        return new ChapterModel("Openings", 1200);
    }

}

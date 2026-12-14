package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {


    public List<OpenResult> results() {
        return List.of(new Xi(), new Omicron());
    }

}

package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLIgnore;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;

@Singleton
@GraphQLRootResolver
public class Query {

    @GraphQLIgnore
    public String helper() {
        return "helper";
    }

}

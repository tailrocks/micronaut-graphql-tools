package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.input.ArgumentValue;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {


    public String rename(ArgumentValue<String> name) {
        return null;
    }

}

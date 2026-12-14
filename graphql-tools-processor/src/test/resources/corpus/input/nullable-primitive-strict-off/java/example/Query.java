package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {


    public String order(LineInput line) {
        return line.getSku() + " x " + line.getQuantity();
    }

}

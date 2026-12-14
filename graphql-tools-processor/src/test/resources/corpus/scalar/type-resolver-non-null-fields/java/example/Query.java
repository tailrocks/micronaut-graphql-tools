package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public StandardFields standard() {
        return new StandardFields();
    }

    public ExtendedFields extended() {
        return new ExtendedFields();
    }

    public StandardAsyncFields standardAsync() {
        return new StandardAsyncFields();
    }

    public ExtendedAsyncFields extendedAsync() {
        return new ExtendedAsyncFields();
    }

}

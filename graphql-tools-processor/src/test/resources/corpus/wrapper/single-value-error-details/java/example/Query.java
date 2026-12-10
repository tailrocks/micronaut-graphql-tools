package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public io.reactivex.rxjava3.core.Single<String> rx3Failing() {
        return io.reactivex.rxjava3.core.Single.error(new IllegalStateException("boom"));
    }

}

package example;

import graphql.GraphqlErrorBuilder;
import graphql.execution.DataFetcherResult;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public DataFetcherResult<String> greeting() {
        return DataFetcherResult.<String>newResult()
                .data("hello")
                .error(GraphqlErrorBuilder.newError().message("partial failure").build())
                .build();
    }

}

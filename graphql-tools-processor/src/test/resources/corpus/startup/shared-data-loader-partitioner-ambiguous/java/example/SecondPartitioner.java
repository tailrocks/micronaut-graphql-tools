package example;

import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import io.micronaut.graphql.tools.execution.GraphQLSharedCachePartitioner;
import jakarta.inject.Singleton;

@Singleton
public class SecondPartitioner implements GraphQLSharedCachePartitioner {

    @Override
    public Object partition(GraphQLExecutionRequest request) {
        return "Second";
    }

}

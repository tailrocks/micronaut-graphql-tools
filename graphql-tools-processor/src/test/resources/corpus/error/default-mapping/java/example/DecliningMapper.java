package example;

import graphql.GraphQLError;
import io.micronaut.core.annotation.Order;
import io.micronaut.graphql.tools.error.GraphQLExceptionContext;
import io.micronaut.graphql.tools.error.GraphQLExceptionMapper;
import jakarta.inject.Singleton;

@Singleton
@Order(-5)
public class DecliningMapper implements GraphQLExceptionMapper<RuntimeException> {

    @Override
    public GraphQLError map(RuntimeException exception, GraphQLExceptionContext context) {
        return null;
    }

}

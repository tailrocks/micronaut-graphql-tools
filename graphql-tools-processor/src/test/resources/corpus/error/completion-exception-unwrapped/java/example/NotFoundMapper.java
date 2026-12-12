package example;

import graphql.GraphQLError;
import io.micronaut.core.annotation.Order;
import io.micronaut.graphql.tools.error.GraphQLExceptionContext;
import io.micronaut.graphql.tools.error.GraphQLExceptionMapper;
import jakarta.inject.Singleton;
import java.util.Map;

@Singleton
@Order(10)
public class NotFoundMapper implements GraphQLExceptionMapper<NotFoundException> {

    @Override
    public GraphQLError map(NotFoundException exception, GraphQLExceptionContext context) {
        return context.newError().message(exception.getMessage()).extensions(Map.of("code", "NOT_FOUND", "id", exception.id)).build();
    }

}

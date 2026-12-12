package example;

import graphql.GraphQLError;
import io.micronaut.core.annotation.Order;
import io.micronaut.graphql.tools.error.GraphQLExceptionContext;
import io.micronaut.graphql.tools.error.GraphQLExceptionMapper;
import jakarta.inject.Singleton;
import java.util.Map;

@Singleton
@Order(0)
public class TeapotMapper implements GraphQLExceptionMapper<TeapotException> {

    @Override
    public GraphQLError map(TeapotException exception, GraphQLExceptionContext context) {
        return context.newError().message("teapot").extensions(Map.of("code", "TEAPOT")).build();
    }

}

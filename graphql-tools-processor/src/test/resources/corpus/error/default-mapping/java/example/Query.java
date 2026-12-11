package example;

import graphql.GraphqlErrorException;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.Map;

@Singleton
@GraphQLRootResolver
public class Query {

    public String ok() {
        return "fine";
    }

    public String boom() {
        throw new IllegalStateException("secret detail");
    }

    public String notFound(int id) {
        throw new NotFoundException(id);
    }

    public String teapot() {
        throw new TeapotException();
    }

    public String rejected() {
        throw GraphqlErrorException.newErrorException().message("Not allowed").extensions(Map.of("reason", "policy")).build();
    }

}

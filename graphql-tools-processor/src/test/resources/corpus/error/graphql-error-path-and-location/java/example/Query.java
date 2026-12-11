package example;

import graphql.GraphqlErrorException;
import graphql.language.SourceLocation;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {

    public String ok() {
        return "fine";
    }

    public String emptyPath() {
        throw GraphqlErrorException.newErrorException().message("Empty").path(List.of()).build();
    }

    public String withPath() {
        throw GraphqlErrorException.newErrorException().message("Custom").path(List.of("custom", 0))
                .sourceLocation(new SourceLocation(7, 8)).build();
    }

}

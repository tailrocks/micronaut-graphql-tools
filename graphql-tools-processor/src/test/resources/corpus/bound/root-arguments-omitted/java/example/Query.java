package example;

import java.util.List;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public String hello(HelloInput input, List<HelloInput> inputList, String inputString, List<String> inputStringList) {
        if (input != null || inputList != null || inputString != null || inputStringList != null) {
            throw new IllegalStateException("an argument is not null");
        }
        return null;
    }

}

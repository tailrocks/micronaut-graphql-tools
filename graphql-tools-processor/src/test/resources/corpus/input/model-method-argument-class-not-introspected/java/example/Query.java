package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {

    public Test test() {
        return new Test();
    }

    public String describe(HelloInput input) {
        return input.getText();
    }

}

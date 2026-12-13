package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {


    public String count(CountInput input) {
        return "total=" + input.getTotal() + " flag=" + input.isFlag() + " label=" + input.getLabel();
    }

}

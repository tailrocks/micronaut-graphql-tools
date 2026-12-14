package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.input.ArgumentValue;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {


    public String create(SharedW input) {
        return "name=" + show(input.getName()) + " email=" + show(input.getEmail());
    }

    public String rename(SharedW input) {
        return "name=" + show(input.getName()) + " email=" + show(input.getEmail());
    }

    private static String show(ArgumentValue<String> value) {
        if (value.isOmitted()) {
            return "omitted";
        }
        if (value.isNull()) {
            return "null";
        }
        return "value(" + value.getRequired() + ")";
    }

}

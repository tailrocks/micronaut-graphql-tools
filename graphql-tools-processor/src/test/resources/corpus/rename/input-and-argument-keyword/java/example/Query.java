package example;

import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLArgument;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;

@Singleton
@GraphQLRootResolver
public class Query {

    public String describe(Rule rule, @GraphQLArgument("default") int defaultValue) {
        return rule.getCaseValue() + ":" + rule.getTitle() + ":" + defaultValue;
    }

}

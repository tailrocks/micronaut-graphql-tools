package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLRootResolver
public class Query {
    public String a() {
        return "a";
    }

    public String b() {
        return "b";
    }

    public String c() {
        return "c";
    }

    public String d() {
        return "d";
    }

}

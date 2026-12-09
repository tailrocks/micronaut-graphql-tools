package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Cup.class)
public class CupResolver {

    public String label(Cup cup) {
        return "own label";
    }

}

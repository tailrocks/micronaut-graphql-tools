package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Label.class)
public class LabelResolver {

    public String text(Label label, Boolean upper) {
        return "resolved";
    }

}

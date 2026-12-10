package example;

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import jakarta.inject.Singleton;

@Singleton
@GraphQLTypeResolver(Section.class)
public class SectionResolver {
    public String summary(Section section) {
        return "Summary of " + section.getTitle();
    }
}
